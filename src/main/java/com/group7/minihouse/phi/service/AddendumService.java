package com.group7.minihouse.phi.service;

import com.group7.minihouse.phi.dto.ContractAddendumDtos.AddendumResponse;
import com.group7.minihouse.phi.dto.ContractAddendumDtos.CreateAddendumRequest;
import com.group7.minihouse.phi.repository.BillingPeriodRepository;
import com.group7.minihouse.phi.repository.ContractAddendumRepository;
import com.group7.minihouse.phi.repository.ContractSignatureRepository;
import com.group7.minihouse.phi.repository.ContractVersionRepository;
import com.group7.minihouse.phi.repository.RentalContractRepository;
import com.group7.minihouse.shared.entity.ContractAddendum;
import com.group7.minihouse.shared.entity.ContractSignature;
import com.group7.minihouse.shared.entity.ContractVersion;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.User;
import com.group7.minihouse.shared.exception.BusinessException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class AddendumService {

    private static final String EXTENSION = "EXTENSION";
    private static final String PRICE = "PRICE";
    private static final String PENDING_TENANT = "PENDING_TENANT_SIGN";
    private static final String PENDING_LANDLORD = "PENDING_LANDLORD_SIGN";
    private static final String SIGNED = "SIGNED";
    private static final String CANCELLED = "CANCELLED";
    private static final String TENANT = "TENANT";
    private static final String LANDLORD = "LANDLORD";
    private static final Set<String> TYPES = Set.of(EXTENSION, PRICE, "OTHER");
    private static final Set<String> PENDING = Set.of(PENDING_TENANT, PENDING_LANDLORD);
    private static final Set<String> ELIGIBLE = Set.of("ACTIVE", "EXPIRING_SOON", "EXPIRED");
    private static final BigDecimal MAX_RENT = new BigDecimal("9999999999999999.99");

    private final ContractService contracts;
    private final ContractAddendumRepository addenda;
    private final ContractVersionRepository versions;
    private final ContractSignatureRepository signatures;
    private final RentalContractRepository rentalContracts;
    private final BillingPeriodRepository periods;
    private final ContractPricing pricing;
    private final TenantAccountService tenantAccounts;
    private final EntityManager em;

    public AddendumService(ContractService contracts, ContractAddendumRepository addenda,
                           ContractVersionRepository versions, ContractSignatureRepository signatures,
                           RentalContractRepository rentalContracts, BillingPeriodRepository periods,
                           ContractPricing pricing, TenantAccountService tenantAccounts, EntityManager em) {
        this.contracts = contracts;
        this.addenda = addenda;
        this.versions = versions;
        this.signatures = signatures;
        this.rentalContracts = rentalContracts;
        this.periods = periods;
        this.pricing = pricing;
        this.tenantAccounts = tenantAccounts;
        this.em = em;
    }

    public AddendumResponse create(Integer contractId, CreateAddendumRequest req, Integer actorId, String ip) {
        RentalContract c = contracts.lock(contractId);
        requireEligible(c);
        if (req == null || req.type() == null || !TYPES.contains(req.type())) {
            throw bad("Loại phụ lục phải là gia hạn, đổi giá hoặc ghi chú");
        }
        if (addenda.existsByContractContractIdAndTypeAndStatusIn(contractId, req.type(), PENDING)) {
            throw conflict("Hợp đồng đã có phụ lục cùng loại đang chờ ký");
        }
        String note = req.note() == null ? null : req.note().trim();
        if (note != null && note.length() > 500) {
            throw bad("Ghi chú phụ lục tối đa 500 ký tự");
        }

        var addendum = new ContractAddendum();
        if (EXTENSION.equals(req.type())) {
            requireLaterEnd(c, req.newEndDate());
            addendum.setNewEndDate(req.newEndDate());
        } else if (PRICE.equals(req.type())) {
            validatePrice(c, req);
            addendum.setNewMonthlyRent(req.newMonthlyRent());
            addendum.setNewElectricPrice(ContractService.checkedUnitPrice(req.newElectricPrice(), "điện", "kWh"));
            addendum.setNewWaterPrice(ContractService.checkedUnitPrice(req.newWaterPrice(), "nước", "m³"));
            addendum.setEffectiveFrom(req.effectiveFrom());
        }
        addendum.setContract(c);
        addendum.setAddendumNo(addenda.maxAddendumNo(contractId) + 1);
        addendum.setType(req.type());
        addendum.setNote(note);
        addendum.setStatus(PENDING_TENANT);
        addendum.setCreatedBy(user(actorId));
        addendum.setCreatedAt(now());
        addendum = addenda.save(addendum);
        audit(addendum, actorId, "CREATE_CONTRACT_ADDENDUM", "Tạo", ip);
        return response(addendum, List.of());
    }

    @Transactional(readOnly = true)
    public List<AddendumResponse> list(Integer contractId) {
        return listOf(contracts.load(contractId));
    }

    @Transactional(readOnly = true)
    public List<AddendumResponse> listOfTenant(Integer contractId, Integer tenantId) {
        return listOf(contracts.loadOfTenant(contractId, tenantId));
    }

    public AddendumResponse signAsTenant(Integer contractId, Integer no, Integer tenantId, byte[] image,
                                         Integer actorId, String ip) {
        RentalContract c = contracts.lockOfTenant(contractId, tenantId);
        ContractAddendum addendum = forSigning(c, no, PENDING_TENANT);
        return signTenant(addendum, image, actorId, null, "REMOTE", ip);
    }

    public AddendumResponse signInPerson(Integer contractId, Integer no, byte[] image, Integer staffId, String ip) {
        RentalContract c = contracts.lock(contractId);
        ContractAddendum addendum = forSigning(c, no, PENDING_TENANT);
        Integer signerId = tenantAccounts.accountInfo(c.getTenant().getTenantId()).userId();
        return signTenant(addendum, image, signerId, staffId, "IN_PERSON", ip);
    }

    public AddendumResponse signAsLandlord(Integer contractId, Integer no, byte[] image, Integer actorId, String ip) {
        RentalContract c = contracts.lock(contractId);
        ContractAddendum addendum = forSigning(c, no, PENDING_LANDLORD);
        int version = latestVersion(c);
        List<ContractSignature> existing = addendumSignatures(addendum);
        ContractSignature tenantSignature = existing.stream()
                .filter(s -> TENANT.equals(s.getParty()) && s.getVersionNo() == version)
                .findFirst().orElseThrow(() -> conflict("Khách thuê chưa ký phụ lục này"));
        if (EXTENSION.equals(addendum.getType())) {
            requireLaterEnd(c, addendum.getNewEndDate());
            if ("EXPIRED".equals(c.getStatus())) {
                requireRoomAvailable(c);
            }
        } else if (PRICE.equals(addendum.getType())) {
            requireEffectiveMonth(c, addendum.getEffectiveFrom(), HttpStatus.CONFLICT);
        }

        ContractSignature signed = saveSignature(addendum, version, LANDLORD, "REMOTE", image, actorId, null, ip);
        apply(addendum, actorId);
        addendum.setStatus(SIGNED);
        addendum.setSignedAt(signed.getSignedAt());
        audit(addendum, actorId, "LANDLORD_SIGN_CONTRACT_ADDENDUM", "Ký bên cho thuê", ip);
        return response(addendum, List.of(tenantSignature, signed));
    }

    public AddendumResponse cancel(Integer contractId, Integer no, String reason, Integer actorId, String ip) {
        ContractAddendum addendum = load(contracts.lock(contractId), no);
        if (SIGNED.equals(addendum.getStatus()) || CANCELLED.equals(addendum.getStatus())) {
            throw conflict("Phụ lục đã ký đủ hoặc đã hủy, không thể hủy");
        }
        String why = reason == null ? "" : reason.trim();
        if (why.length() < 10) {
            throw bad("Cần lý do hủy phụ lục ít nhất 10 ký tự");
        }
        addendum.setStatus(CANCELLED);
        contracts.audit(actorId, "CANCEL_CONTRACT_ADDENDUM", "Hủy " + name(addendum) + " vì " + why, ip);
        return response(addendum, addendumSignatures(addendum));
    }

    private AddendumResponse signTenant(ContractAddendum addendum, byte[] image, Integer signerId, Integer witnessId,
                                        String method, String ip) {
        ContractSignature signed = saveSignature(addendum, latestVersion(addendum.getContract()), TENANT, method,
                image, signerId, witnessId, ip);
        addendum.setStatus(PENDING_LANDLORD);
        audit(addendum, witnessId == null ? signerId : witnessId, "TENANT_SIGN_CONTRACT_ADDENDUM", "Ký bên thuê", ip);
        return response(addendum, List.of(signed));
    }

    private ContractSignature saveSignature(ContractAddendum addendum, int version, String party, String method,
                                            byte[] image, Integer signerId, Integer witnessId, String ip) {
        var s = new ContractSignature();
        s.setContract(addendum.getContract());
        s.setVersionNo(version);
        s.setAddendumId(addendum.getAddendumId());
        s.setParty(party);
        s.setSignedAt(now());
        s.setMethod(method);
        s.setSignatureUrl(contracts.saveSignature(image));
        s.setSignerUser(user(signerId));
        s.setWitnessUser(user(witnessId));
        s.setIp(ip);
        return signatures.save(s);
    }

    private void apply(ContractAddendum a, Integer actorId) {
        RentalContract c = a.getContract();
        if (EXTENSION.equals(a.getType())) {
            contracts.record(c, EXTENSION, c.getEndDate().toString(), a.getNewEndDate().toString(), actorId);
            c.setEndDate(a.getNewEndDate());
            if ("EXPIRED".equals(c.getStatus())) {
                c.getRoom().setStatus("RENTED");
            }
            ContractLifecycle.move(c, "ACTIVE");
        } else if (PRICE.equals(a.getType())) {
            BigDecimal previous = pricing.rentOn(c, a.getEffectiveFrom());
            contracts.record(c, "PRICE_CHANGE", previous.toPlainString(), a.getNewMonthlyRent().toPlainString(), actorId);
        }
    }

    private void requireRoomAvailable(RentalContract c) {
        Room room = c.getRoom();
        em.refresh(room, LockModeType.PESSIMISTIC_WRITE);
        if (rentalContracts.countLiveByRoom(room.getRoomId(), c.getContractId()) != 0
                || !("VACANT".equals(room.getStatus()) || "RENTED".equals(room.getStatus()))) {
            throw conflict("Phòng đã có hợp đồng khác hoặc không thể cho thuê, không gia hạn được");
        }
    }

    private static void requireEligible(RentalContract c) {
        if (!ELIGIBLE.contains(c.getStatus())) {
            throw conflict("Chỉ dùng phụ lục cho hợp đồng đang hiệu lực, sắp hết hạn hoặc đã hết hạn");
        }
    }

    private static void requireLaterEnd(RentalContract c, LocalDate newEndDate) {
        if (newEndDate == null || !newEndDate.isAfter(c.getEndDate())) {
            throw bad("Ngày hết hạn mới phải sau ngày hết hạn hiện tại (" + c.getEndDate() + ")");
        }
    }

    private void validatePrice(RentalContract c, CreateAddendumRequest req) {
        BigDecimal rent = req.newMonthlyRent();
        if (rent == null || rent.signum() <= 0 || rent.stripTrailingZeros().scale() > 2 || rent.compareTo(MAX_RENT) > 0) {
            throw bad("Giá thuê mới phải lớn hơn 0, tối đa 16 chữ số phần nguyên và 2 chữ số thập phân");
        }
        if (req.effectiveFrom() == null || req.effectiveFrom().getDayOfMonth() != 1) {
            throw bad("Ngày hiệu lực đổi giá phải là ngày 1 của một tháng");
        }
        requireEffectiveMonth(c, req.effectiveFrom(), HttpStatus.BAD_REQUEST);
    }

    private void requireEffectiveMonth(RentalContract c, LocalDate effectiveFrom, HttpStatus failureStatus) {
        String latest = periods.latestNonDraftMonth(c.getRoom().getProperty().getPropertyId());
        LocalDate firstAllowed = latest == null ? c.getStartDate().withDayOfMonth(1)
                : YearMonth.parse(latest).plusMonths(1).atDay(1);
        if (effectiveFrom.isBefore(firstAllowed)) {
            throw new BusinessException(failureStatus, "Ngày hiệu lực đổi giá phải từ ngày " + firstAllowed + " trở đi");
        }
    }

    private int latestVersion(RentalContract c) {
        return versions.findFirstByContractContractIdOrderByVersionNoDesc(c.getContractId())
                .map(ContractVersion::getVersionNo)
                .orElseThrow(() -> conflict("Hợp đồng chưa có phiên bản để ký phụ lục"));
    }

    private ContractAddendum forSigning(RentalContract c, Integer no, String expectedStatus) {
        ContractAddendum addendum = load(c, no);
        requireEligible(c);
        if (!expectedStatus.equals(addendum.getStatus())) {
            if (PENDING_LANDLORD.equals(expectedStatus) && PENDING_TENANT.equals(addendum.getStatus())) {
                throw conflict("Khách thuê chưa ký phụ lục này");
            }
            throw conflict("Phụ lục không ở trạng thái chờ bên này ký");
        }
        return addendum;
    }

    private ContractAddendum load(RentalContract c, Integer no) {
        return addenda.findByContractContractIdAndAddendumNo(c.getContractId(), no)
                .orElseThrow(() -> BusinessException.notFound("Phụ lục số " + no));
    }

    private List<ContractSignature> addendumSignatures(ContractAddendum a) {
        return signatures.findByContractContractIdAndAddendumId(a.getContract().getContractId(), a.getAddendumId());
    }

    private List<AddendumResponse> listOf(RentalContract c) {
        Integer contractId = c.getContractId();
        var byAddendum = signatures.findByContractContractIdAndAddendumIdIsNotNull(contractId).stream()
                .collect(Collectors.groupingBy(ContractSignature::getAddendumId));
        return addenda.findByContractContractIdOrderByAddendumNoDesc(contractId).stream()
                .map(a -> response(a, byAddendum.getOrDefault(a.getAddendumId(), List.of())))
                .toList();
    }

    private static AddendumResponse response(ContractAddendum a, List<ContractSignature> signatures) {
        LocalDateTime tenant = signedAt(signatures, TENANT);
        LocalDateTime landlord = signedAt(signatures, LANDLORD);
        return new AddendumResponse(a.getAddendumId(), a.getContract().getContractId(), a.getAddendumNo(), a.getType(),
                a.getNewEndDate(), a.getNewMonthlyRent(), a.getEffectiveFrom(), a.getNote(), a.getStatus(),
                a.getCreatedAt(), a.getSignedAt(), tenant != null, tenant, landlord != null, landlord,
                a.getNewElectricPrice(), a.getNewWaterPrice());
    }

    private static LocalDateTime signedAt(List<ContractSignature> signatures, String party) {
        return signatures.stream().filter(s -> party.equals(s.getParty())).map(ContractSignature::getSignedAt)
                .max(LocalDateTime::compareTo).orElse(null);
    }

    private User user(Integer id) {
        return id == null ? null : em.getReference(User.class, id);
    }

    private void audit(ContractAddendum a, Integer actorId, String action, String verb, String ip) {
        contracts.audit(actorId, action, verb + " " + name(a), ip);
    }

    private static String name(ContractAddendum a) {
        return "phụ lục số " + a.getAddendumNo() + " của hợp đồng " + a.getContract().getContractCode();
    }

    private static LocalDateTime now() {
        // Đồng nhất thời điểm trả sau thao tác và thời điểm đọc lại từ DATETIME2.
        return LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }

    private static BusinessException bad(String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, message);
    }

    private static BusinessException conflict(String message) {
        return new BusinessException(HttpStatus.CONFLICT, message);
    }
}
