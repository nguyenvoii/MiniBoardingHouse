package com.group7.minihouse.phi.service;

import com.group7.minihouse.phi.repository.ContractChargeRepository;
import com.group7.minihouse.shared.entity.ContractAdjustment;
import com.group7.minihouse.shared.entity.ContractCharge;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.security.AuthUser;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContractChargeService {
    private static final String CHARGE_SETTLED = "CHARGE_SETTLED";
    private static final Set<String> TYPES = Set.of("DAMAGE", "LOST_ITEM", "CLEANING", "OTHER", "DISCOUNT");
    private static final Set<String> CHARGEABLE = Set.of("ACTIVE", "EXPIRING_SOON", "EXPIRED", "TERMINATED");
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("100000000");

    private final ContractChargeRepository charges;
    private final EntityManager em;
    private final BillingService billing;
    private final ActivityLogService audit;
    private final Clock clock;

    public ContractChargeService(ContractChargeRepository charges, EntityManager em, BillingService billing,
                                 ActivityLogService audit, Clock clock) {
        this.charges = charges;
        this.em = em;
        this.billing = billing;
        this.audit = audit;
        this.clock = clock;
    }

    public record CreateRequest(String type, String description, BigDecimal amount, String note) {}
    public record CancelRequest(String reason) {}

    public record ChargeResponse(Integer chargeId, String type, String description, BigDecimal amount, String note,
                                 String status, Integer createdBy, LocalDateTime createdAt, Integer cancelledBy,
                                 LocalDateTime cancelledAt, String cancelReason, boolean settled) {
        static ChargeResponse from(ContractCharge charge, boolean settled) {
            return new ChargeResponse(charge.getChargeId(), charge.getType(), charge.getDescription(),
                    charge.getAmount(), charge.getNote(), charge.getStatus(), charge.getCreatedBy(),
                    charge.getCreatedAt(), charge.getCancelledBy(), charge.getCancelledAt(),
                    charge.getCancelReason(), settled);
        }
    }

    @Transactional
    public ChargeResponse create(Integer contractId, CreateRequest request, AuthUser user, String ip) {
        Integer actor = requireManager(user);
        if (request == null || request.type() == null || !TYPES.contains(request.type())) {
            throw bad("Chọn loại khoản phát sinh hợp lệ");
        }
        String description = trimmed(request.description());
        if (description == null || description.length() < 3 || description.length() > 200) {
            throw bad("Mô tả phải từ 3 đến 200 ký tự");
        }
        BigDecimal amount = request.amount();
        if (amount == null || amount.signum() <= 0 || amount.compareTo(MAX_AMOUNT) > 0
                || amount.stripTrailingZeros().scale() > 2) {
            throw bad("Số tiền phải lớn hơn 0, tối đa 100.000.000 đồng và có tối đa hai chữ số thập phân");
        }
        String note = trimmed(request.note());
        if (note != null && note.length() > 255) {
            throw bad("Ghi chú tối đa 255 ký tự");
        }
        RentalContract contract = lockContract(contractId);
        if (!CHARGEABLE.contains(contract.getStatus()) || isSettled(contract)) {
            throw new BusinessException(HttpStatus.CONFLICT, "Chỉ ghi khoản phát sinh cho hợp đồng đang chiếm phòng "
                    + "hoặc đã chấm dứt nhưng chưa quyết toán");
        }
        ContractCharge charge = new ContractCharge();
        charge.setContract(contract);
        charge.setType(request.type());
        charge.setDescription(description);
        charge.setAmount(amount);
        charge.setNote(note);
        charge.setCreatedBy(actor);
        charge.setCreatedAt(LocalDateTime.now(clock));
        charge = charges.save(charge);
        audit.log(actor, "CREATE_CONTRACT_CHARGE", "Ghi khoản #" + charge.getChargeId() + " cho hợp đồng #" + contractId, ip);
        billing.addContractCharge(charge, actor, ip);
        return ChargeResponse.from(charge, false);
    }

    @Transactional(readOnly = true)
    public List<ChargeResponse> list(Integer contractId, AuthUser user) {
        requireManager(user);
        contract(contractId);
        Set<String> settledIds = new HashSet<>(em.createQuery("""
                select a.oldValue from ContractAdjustment a
                where a.contract.contractId = :contract and a.adjustmentType = :type
                """, String.class).setParameter("contract", contractId).setParameter("type", CHARGE_SETTLED)
                .getResultList());
        return charges.findByContractContractIdOrderByChargeIdDesc(contractId).stream()
                .map(c -> ChargeResponse.from(c, settledIds.contains(c.getChargeId().toString()))).toList();
    }

    @Transactional
    public ChargeResponse cancel(Integer contractId, Integer chargeId, CancelRequest request, AuthUser user, String ip) {
        Integer actor = requireManager(user);
        String reason = request == null ? null : trimmed(request.reason());
        if (reason == null || reason.length() < 10 || reason.length() > 255) {
            throw bad("Lý do hủy phải từ 10 đến 255 ký tự");
        }
        lockContract(contractId);
        ContractCharge charge = charges.findByChargeIdAndContractContractId(chargeId, contractId)
                .orElseThrow(() -> BusinessException.notFound("Khoản phát sinh " + chargeId));
        if (!ContractCharge.PENDING.equals(charge.getStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Chỉ hủy được khoản phát sinh đang chờ tính tiền");
        }
        charge.setStatus(ContractCharge.CANCELLED);
        charge.setCancelledBy(actor);
        charge.setCancelledAt(LocalDateTime.now(clock));
        charge.setCancelReason(reason);
        audit.log(actor, "CANCEL_CONTRACT_CHARGE", "Hủy khoản #" + chargeId + " của hợp đồng #" + contractId, ip);
        return ChargeResponse.from(charge, false);
    }

    @Transactional(readOnly = true)
    public BigDecimal unbilledTotal(Integer contractId) {
        return pending(contractId).stream().map(ContractCharge::signedAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Gọi trong giao dịch hoàn cọc đã khóa khu trọ, cùng lúc ghi nhận phiếu hoàn. */
    @Transactional
    public void settleUnbilledCharges(Integer contractId) {
        for (ContractCharge charge : pending(contractId)) {
            ContractAdjustment adjustment = new ContractAdjustment();
            adjustment.setContract(charge.getContract());
            adjustment.setAdjustmentType(CHARGE_SETTLED);
            adjustment.setOldValue(charge.getChargeId().toString());
            adjustment.setNewValue(charge.signedAmount().toPlainString());
            adjustment.setAdjustedAt(LocalDateTime.now(clock));
            em.persist(adjustment);
            charge.setStatus(ContractCharge.BILLED);
        }
    }

    @Transactional(readOnly = true)
    public BigDecimal settledTotal(Integer contractId) {
        return em.createQuery("""
                select a.newValue from ContractAdjustment a
                where a.contract.contractId = :contract and a.adjustmentType = :type
                """, String.class).setParameter("contract", contractId).setParameter("type", CHARGE_SETTLED)
                .getResultList().stream().map(BigDecimal::new).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private List<ContractCharge> pending(Integer contractId) {
        return charges.findByContractContractIdInAndStatusOrderByChargeId(List.of(contractId), ContractCharge.PENDING);
    }

    private RentalContract contract(Integer id) {
        RentalContract contract = em.find(RentalContract.class, id);
        if (contract == null) {
            throw BusinessException.notFound("Hợp đồng " + id);
        }
        return contract;
    }

    private RentalContract lockContract(Integer id) {
        RentalContract contract = contract(id);
        Property property = contract.getRoom().getProperty();
        em.lock(property, LockModeType.PESSIMISTIC_WRITE);
        em.refresh(contract, LockModeType.PESSIMISTIC_WRITE);
        if (!Objects.equals(property.getPropertyId(), contract.getRoom().getProperty().getPropertyId())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Hợp đồng vừa chuyển sang khu trọ khác. Vui lòng thử lại");
        }
        return contract;
    }

    private boolean isSettled(RentalContract contract) {
        return em.createQuery("""
                select count(x) from CheckoutRequest x
                where x.contract = :contract and (x.status = 'FINALIZED' or exists
                    (select v.refundId from DepositRefundVoucher v where v.checkout = x and v.status = 'REFUNDED'))
                """, Long.class).setParameter("contract", contract).getSingleResult() > 0;
    }

    private static Integer requireManager(AuthUser user) {
        if (user == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "Chưa đăng nhập hoặc phiên đã hết hạn");
        }
        if (!user.hasRole("LANDLORD") && !user.hasRole("MANAGER")) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "Chỉ chủ trọ hoặc quản lý được thao tác khoản phát sinh");
        }
        return user.userId();
    }

    private static String trimmed(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static BusinessException bad(String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, message);
    }
}
