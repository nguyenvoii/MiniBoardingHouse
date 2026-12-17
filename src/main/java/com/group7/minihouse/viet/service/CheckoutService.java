package com.group7.minihouse.viet.service;

import static com.group7.minihouse.viet.service.VietSupport.nz;

import com.group7.minihouse.phi.service.BillingService;
import com.group7.minihouse.phi.service.ContractChargeService;
import com.group7.minihouse.shared.dto.PageResponse;
import com.group7.minihouse.shared.entity.CheckoutInspection;
import com.group7.minihouse.shared.entity.CheckoutRequest;
import com.group7.minihouse.shared.entity.DepositRefundVoucher;
import com.group7.minihouse.phi.service.ContractEndService;
import com.group7.minihouse.shared.entity.ContractAdjustment;
import com.group7.minihouse.shared.entity.User;
import com.group7.minihouse.shared.util.DepositLedger;
import com.group7.minihouse.toan.service.MeterReadingService;
import com.group7.minihouse.viet.dto.CheckoutDtos.CheckinRecord;
import com.group7.minihouse.shared.entity.Invoice;
import com.group7.minihouse.shared.entity.MeterReading;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.RentBillingMode;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.viet.dto.CheckoutDtos.CheckoutResponse;
import com.group7.minihouse.viet.dto.CheckoutDtos.ConfirmScheduleRequest;
import com.group7.minihouse.viet.dto.CheckoutDtos.CreateCheckoutRequest;
import com.group7.minihouse.viet.dto.CheckoutDtos.DamageItem;
import com.group7.minihouse.viet.dto.CheckoutDtos.HandoverReport;
import com.group7.minihouse.viet.dto.CheckoutDtos.InspectionRequest;
import com.group7.minihouse.viet.dto.CheckoutDtos.InspectionResponse;
import com.group7.minihouse.viet.dto.CheckoutDtos.RefundVoucherResponse;
import com.group7.minihouse.viet.dto.CheckoutDtos.SettlementItem;
import com.group7.minihouse.viet.dto.CheckoutDtos.SettlementResponse;
import com.group7.minihouse.viet.dto.CheckoutDtos.UnpaidInvoiceItem;
import com.group7.minihouse.viet.repository.CheckoutInspectionRepository;
import com.group7.minihouse.viet.repository.CheckoutRequestRepository;
import com.group7.minihouse.viet.repository.DepositRefundVoucherRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * UC101-107: tra phong. Luong: PENDING (tiep nhan) -> INSPECTING (xac nhan lich kiem tra)
 * -> ghi hien trang phong -> quyet toan -> lap phieu hoan coc -> hoan tien -> FINALIZED (thanh ly hop dong).
 * UC105: khi ghi nhan hoan tien (payRefund), phan coc da khau tru vao cong no duoc gach vao cac hoa don chua tra
 * (cu nhat truoc) bang cach tang paid_amount va doi payment_status; cong no (tenant_debts) duoc tinh lai ngay.
 */
@Service
public class CheckoutService {
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("dd/MM");

    static final Set<String> STATUSES = Set.of("PENDING", "INSPECTING", "FINALIZED", "CANCELLED");
    private static final Set<String> OPEN = Set.of("PENDING", "INSPECTING");

    @PersistenceContext
    private EntityManager em;

    private final CheckoutRequestRepository checkoutRepository;
    private final CheckoutInspectionRepository inspectionRepository;
    private final DepositRefundVoucherRepository voucherRepository;
    private final TenantRoomResolver tenantRoomResolver;
    private final ActorResolver actorResolver;
    private final DebtService debtService;
    private final ContractEndService endService;
    private final MeterReadingService meterService;
    private final BillingService billingService;
    private final ContractChargeService chargeService;
    private final com.group7.minihouse.phi.service.ContractPricing contractPricing;

    public CheckoutService(CheckoutRequestRepository checkoutRepository,
                           CheckoutInspectionRepository inspectionRepository,
                           DepositRefundVoucherRepository voucherRepository, TenantRoomResolver tenantRoomResolver,
                           ActorResolver actorResolver, DebtService debtService,
                           ContractEndService endService, MeterReadingService meterService,
                           BillingService billingService, ContractChargeService chargeService,
                           com.group7.minihouse.phi.service.ContractPricing contractPricing) {
        this.meterService = meterService;
        this.checkoutRepository = checkoutRepository;
        this.inspectionRepository = inspectionRepository;
        this.voucherRepository = voucherRepository;
        this.tenantRoomResolver = tenantRoomResolver;
        this.actorResolver = actorResolver;
        this.debtService = debtService;
        this.endService = endService;
        this.billingService = billingService;
        this.chargeService = chargeService;
        this.contractPricing = contractPricing;
    }

    // ---------- UC101: tiep nhan yeu cau ----------

    /** tenantId != null: nguoi thue tu gui (chi duoc chon hop dong cua minh); null: nhan vien tao ho. */
    @Transactional
    public CheckoutResponse create(CreateCheckoutRequest req, Integer tenantId) {
        if (req == null || req.expectedCheckoutDate() == null) {
            throw new BusinessException("Thiếu ngày trả phòng dự kiến");
        }
        RentalContract contract = resolveContract(req.contractId(), tenantId);
        // Người thuê tự báo thì phải là hôm nay trở đi. Nhân viên được ghi lùi ngày (khách đã đi mà chưa làm thủ tục),
        // nhưng không trước ngày bắt đầu hợp đồng; nhờ đó tiền phòng, điện nước chỉ tính đến ngày khách thực sự rời đi.
        if (tenantId != null && req.expectedCheckoutDate().isBefore(LocalDate.now())) {
            throw new BusinessException("Ngày trả phòng dự kiến không được ở quá khứ");
        }
        if (req.expectedCheckoutDate().isBefore(contract.getStartDate())) {
            throw new BusinessException("Ngày trả phòng không được trước ngày bắt đầu hợp đồng");
        }
        // EXPIRED (het han nhung khach con o, chua thanh ly) van phai tra phong duoc
        if (!Set.of("ACTIVE", "EXPIRING_SOON", "EXPIRED").contains(contract.getStatus())) {
            throw new BusinessException("Hợp đồng không còn hiệu lực, không thể yêu cầu trả phòng");
        }
        if (checkoutRepository.existsByContract_ContractIdAndStatusIn(contract.getContractId(), OPEN)) {
            throw new BusinessException("Hợp đồng này đang có yêu cầu trả phòng chưa xử lý");
        }
        CheckoutRequest c = new CheckoutRequest();
        c.setContract(contract);
        c.setExpectedCheckoutDate(req.expectedCheckoutDate());
        c.setStatus("PENDING");
        c.setCreatedAt(LocalDateTime.now());
        return CheckoutResponse.from(checkoutRepository.save(c));
    }

    /** Ngày khách rời đi để chốt tiền: ngày hẹn nếu đã qua (ghi lùi), còn không thì hôm nay. */
    private static LocalDate handoverDate(CheckoutRequest c) {
        LocalDate today = LocalDate.now();
        LocalDate expected = c.getExpectedCheckoutDate();
        return expected != null && expected.isBefore(today) ? expected : today;
    }

    // Phải có hóa đơn tháng cuối trước khi lập/chi phiếu hoàn cọc: nếu không, cọc có thể trả hết rồi khoản tháng cuối mới ra, không còn gì để trừ.
    // Thu sau: tháng cuối chưa có hóa đơn thì tính ngay trong quyết toán (tiền phòng theo ngày ở, điện nước tới chỉ số
    // cuối, dịch vụ) và trừ vào cọc, không phải chờ kỳ tính tiền của cả khu.
    private void requireFinalMonthBilled(CheckoutRequest c) {
        var mode = checkoutMode(c);
        if (mode == RentBillingMode.ADVANCE && !finalMonthBilled(c, mode)) {
            throw new BusinessException("Chưa có hóa đơn tháng trả phòng. Hãy phát hành hóa đơn tiền phòng của tháng này trước khi hoàn cọc");
        }
    }

    private RentalContract resolveContract(Integer contractId, Integer tenantId) {
        if (contractId == null) {
            if (tenantId == null) {
                throw new BusinessException("Thiếu contractId");
            }
            List<RentalContract> list = tenantRoomResolver.activeContracts(tenantId);
            if (list.size() != 1) {
                throw new BusinessException(list.isEmpty() ? "Khách thuê chưa có hợp đồng đang hiệu lực"
                        : "Khách thuê có nhiều hợp đồng, cần chọn contractId");
            }
            return list.get(0);
        }
        RentalContract contract = em.find(RentalContract.class, contractId);
        if (contract == null) {
            throw BusinessException.notFound("Hợp đồng");
        }
        if (tenantId != null && !contract.getTenant().getTenantId().equals(tenantId)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "Hợp đồng không thuộc về bạn");
        }
        return contract;
    }

    @Transactional(readOnly = true)
    public PageResponse<CheckoutResponse> search(String status, Integer contractId, int page, int size) {
        String st = VietSupport.enumOrNull(status, STATUSES, "status");
        return new PageResponse<>(checkoutRepository
                .search(st, contractId, VietSupport.page(page, size, Sort.by(Sort.Direction.DESC, "createdAt")))
                .map(CheckoutResponse::from));
    }

    @Transactional(readOnly = true)
    public List<CheckoutResponse> mine(Integer tenantId) {
        return checkoutRepository.findByContract_Tenant_TenantIdOrderByCreatedAtDesc(tenantId)
                .stream().map(CheckoutResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public CheckoutResponse get(Integer id) {
        return CheckoutResponse.from(find(id));
    }

    /** UC101: xac nhan lich kiem tra phong -> INSPECTING. */
    @Transactional
    public CheckoutResponse confirmSchedule(Integer id, ConfirmScheduleRequest req) {
        CheckoutRequest c = find(id);
        requireStatus(c, "PENDING");
        if (req != null && req.expectedCheckoutDate() != null) {
            if (req.expectedCheckoutDate().isBefore(c.getContract().getStartDate())) {
                throw new BusinessException("Ngày trả phòng không được trước ngày bắt đầu hợp đồng");
            }
            c.setExpectedCheckoutDate(req.expectedCheckoutDate());
        }
        c.setStatus("INSPECTING");
        return CheckoutResponse.from(checkoutRepository.save(c));
    }

    @Transactional
    public CheckoutResponse cancel(Integer id) {
        CheckoutRequest c = find(id);
        if (!OPEN.contains(c.getStatus())) {
            throw new BusinessException("Chỉ hủy được yêu cầu đang PENDING hoặc INSPECTING");
        }
        if (voucherRepository.findByCheckout_CheckoutId(id).isPresent()) {
            throw new BusinessException("Đã lập phiếu hoàn cọc, không thể hủy yêu cầu");
        }
        c.setStatus("CANCELLED");
        return CheckoutResponse.from(checkoutRepository.save(c));
    }

    // ---------- UC102, UC103: hien trang phong, boi thuong ----------

    @Transactional
    public InspectionResponse recordInspection(Integer id, InspectionRequest req, Integer actorId) {
        CheckoutRequest c = find(id);
        em.refresh(c.getContract().getRoom().getProperty(), LockModeType.PESSIMISTIC_WRITE);
        em.refresh(c, LockModeType.PESSIMISTIC_WRITE);
        requireStatus(c, "INSPECTING");
        if (voucherRepository.findByCheckout_CheckoutId(id).isPresent()) {
            throw new BusinessException("Đã lập phiếu hoàn cọc, không thể sửa hiện trạng phòng");
        }
        RentalContract contract = c.getContract();
        // Chỉ loại công tơ hợp đồng dùng (BY_METER) mới bắt buộc chỉ số cuối; cố định/công tơ tổng đã nằm trong hóa đơn tháng.
        boolean needElectric = isMetered(contract.getElectricMode());
        boolean needWater = isMetered(contract.getWaterMode());
        if (req == null || (needElectric && req.finalElectricMeter() == null)
                || (needWater && req.finalWaterMeter() == null)) {
            throw new BusinessException("Thiếu chỉ số điện/nước cuối");
        }
        if ((req.finalElectricMeter() != null && req.finalElectricMeter() < 0)
                || (req.finalWaterMeter() != null && req.finalWaterMeter() < 0)) {
            throw new BusinessException("Chỉ số điện/nước không được âm");
        }
        // F1: so cuoi phai >= so ky truoc, bao loi ngay luc nhap (khong de den luc thanh ly moi hong)
        boolean advance = checkoutMode(c) == RentBillingMode.ADVANCE;
        if (advance && c.getActualCheckoutDate() == null) {
            LocalDate date = handoverDate(c);
            if (date.isBefore(c.getContract().getStartDate())) {
                throw new BusinessException("Ngày trả phòng phải từ ngày bắt đầu hợp đồng trở đi");
            }
            c.setActualCheckoutDate(date);
        }
        // Loại không dùng công tơ: điền mốc gần nhất (kỳ trả sau) hoặc 0 (tất toán trả trước, không so mốc) để không sinh tiêu thụ.
        int[] unmetered = (needElectric && needWater) ? null : advance ? new int[] {0, 0}
                : meterService.finalReadingBase(contract.getRoom().getRoomId(), handoverDate(c));
        int finalElectric = req.finalElectricMeter() != null ? req.finalElectricMeter() : unmetered[0];
        int finalWater = req.finalWaterMeter() != null ? req.finalWaterMeter() : unmetered[1];
        if (!advance) {
            meterService.validateFinalReading(contract.getRoom().getRoomId(), handoverDate(c), finalElectric, finalWater);
        }
        BigDecimal damageTotal = BigDecimal.ZERO;
        StringBuilder description = new StringBuilder();
        if (req.damages() != null) {
            for (DamageItem item : req.damages()) {
                String name = VietSupport.requireText(item == null ? null : item.name(), "ten thiet bi hu hong");
                if (item.cost() == null || item.cost().signum() < 0) {
                    throw new BusinessException("Chi phí bồi thường của \"" + name + "\" không hợp lệ");
                }
                VietSupport.validateMoneyPrecision(item.cost(), "Chi phí bồi thường");
                damageTotal = damageTotal.add(item.cost());
                if (description.length() > 0) {
                    description.append("\n");
                }
                description.append(name).append(": ").append(item.cost().toPlainString());
            }
        }
        VietSupport.validateMoneyPrecision(damageTotal, "Tổng chi phí bồi thường");
        CheckoutInspection ins = inspectionRepository.findByCheckout_CheckoutId(id).orElseGet(CheckoutInspection::new);
        ins.setCheckout(c);
        ins.setFinalElectricMeter(finalElectric);
        ins.setFinalWaterMeter(finalWater);
        ins.setDamagedEquipmentsDescription(description.length() == 0 ? null : description.toString());
        ins.setDamageCompensationAmount(damageTotal);
        ins.setUnpaidUtilitiesAmount(debtTotal(c.getContract().getContractId()));
        ins.setInspectionPhotoUrl(VietSupport.blankToNull(req.inspectionPhotoUrl()));
        ins.setInspectedBy(actorResolver.require(actorId));
        ins.setInspectedAt(LocalDateTime.now());
        CheckoutInspection saved = inspectionRepository.save(ins);
        // F6: ghi ngay so cuoi thanh so doc cua ky dang mo de vao hoa don thang cuoi (truoc khi quyet toan, hoan coc)
        boolean recorded = !advance && meterService.recordFinalReading(c.getContract().getRoom().getRoomId(), handoverDate(c),
                finalElectric, finalWater, saved.getInspectedBy().getUserId());
        return toResponse(saved, recorded);
    }

    @Transactional(readOnly = true)
    public InspectionResponse getInspection(Integer id) {
        find(id);
        return toResponse(inspectionRepository.findByCheckout_CheckoutId(id)
                .orElseThrow(() -> BusinessException.notFound("Biên bản kiểm tra phòng")));
    }

    private static InspectionResponse toResponse(CheckoutInspection i) {
        return toResponse(i, false);
    }

    /** meterRecorded: so cuoi da duoc ghi thanh so doc cua ky ghi so dang mo (false khi khong co ky mo). */
    private static InspectionResponse toResponse(CheckoutInspection i, boolean meterRecorded) {
        return new InspectionResponse(i.getInspectionId(), i.getCheckout().getCheckoutId(),
                i.getFinalElectricMeter(), i.getFinalWaterMeter(), i.getDamagedEquipmentsDescription(),
                i.getDamageCompensationAmount(), i.getUnpaidUtilitiesAmount(), i.getInspectionPhotoUrl(),
                i.getInspectedBy().getUserId(), i.getInspectedAt(), meterRecorded);
    }

    // ---------- UC104, UC105: quyet toan, khau tru coc ----------

    @Transactional(readOnly = true)
    public SettlementResponse settlement(Integer id) {
        return settlement(find(id), true);
    }

    private SettlementResponse settlement(CheckoutRequest c, boolean strict) {
        Integer id = c.getCheckoutId();
        Integer contractId = c.getContract().getContractId();
        List<Invoice> unpaid = unpaidInvoices(contractId);
        BigDecimal debt = unpaid.stream().map(i -> nz(i.getRemainingAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
        DepositRefundVoucher refunded = voucherRepository.findByCheckout_CheckoutId(id)
                .filter(v -> "REFUNDED".equals(v.getStatus())).orElse(null);
        // Phiếu đã chi: trả trước lưu số hoàn tiền phòng (>= 0); tất toán tại chỗ của thu sau lưu số âm (khoản phải thu).
        boolean inPlaceRefunded = refunded != null && refunded.getUtilityToDate() != null
                && refunded.getUnusedRentCredit() != null && refunded.getUnusedRentCredit().signum() < 0;
        RentBillingMode mode = refunded == null ? checkoutMode(c)
                : refunded.getUtilityToDate() != null && !inPlaceRefunded ? RentBillingMode.ADVANCE : RentBillingMode.ARREARS;
        boolean billed = finalMonthBilled(c, mode);
        BigDecimal repair = refunded == null ? billingService.unbilledRepairTotal(contractId)
                : billingService.settledRepairTotal(contractId);
        BigDecimal charges = refunded == null ? chargeService.unbilledTotal(contractId)
                : chargeService.settledTotal(contractId);
        if (mode == RentBillingMode.ADVANCE && refunded == null) {
            for (var item : billingService.chargesWithoutInvoice(contractId)) {
                if (item.getSourceRequestId() != null) repair = repair.add(item.getSubtotal());
                else charges = charges.add(item.getSubtotal());
            }
        }
        CheckoutInspection inspection = inspectionRepository.findByCheckout_CheckoutId(id).orElse(null);
        BigDecimal damage = (inspection == null ? BigDecimal.ZERO : nz(inspection.getDamageCompensationAmount()))
                .add(repair).add(charges);
        AdvanceSettlement advance = null;
        String issue = null;
        boolean inPlace = inPlaceRefunded
                || (refunded == null && mode == RentBillingMode.ARREARS && !billed && inspection != null);
        if (inPlace) {
            try {
                advance = inPlaceRefunded ? AdvanceSettlement.from(refunded) : arrearsFinalMonth(c, inspection);
            } catch (BusinessException ex) {
                if (strict) throw ex;
                issue = ex.getMessage();
            }
        } else if (mode == RentBillingMode.ADVANCE && (billed || refunded != null)) {
            try {
                if (refunded != null) {
                    advance = AdvanceSettlement.from(refunded);
                } else if (inspection != null) {
                    advance = advanceSettlement(c, inspection);
                } else if ("INSPECTING".equals(c.getStatus())) {
                    throw new BusinessException("Thiếu chỉ số điện/nước cuối. Hãy ghi nhận hiện trạng phòng.");
                }
            } catch (BusinessException ex) {
                if (strict) throw ex;
                issue = ex.getMessage();
            }
        }
        BigDecimal owedFinalMonth = advance == null ? BigDecimal.ZERO : advance.rentCredit().negate().max(BigDecimal.ZERO);
        BigDecimal costs = advance == null ? damage : damage.add(advance.electric()).add(advance.water()).add(owedFinalMonth);
        // Chỉ hoàn phần cọc ĐÃ THU (phiếu thu cọc của hợp đồng), không phải số ghi trên hợp đồng
        BigDecimal contractDeposit = nz(c.getContract().getDepositAmount());
        BigDecimal depositCollected = DepositLedger.collected(em, contractId);
        BigDecimal deposit = depositCollected.min(contractDeposit);
        BigDecimal available = advance == null ? deposit : deposit.add(advance.rentCredit().max(BigDecimal.ZERO));
        // Khoản DISCOUNT chưa lên hóa đơn (costs âm) chỉ bù tối đa vào công nợ khách đang có; phần vượt công nợ bị bỏ,
        // không bao giờ thành tiền hoàn vượt số cọc đã thu. Phần bù ghi như khoản trừ cọc âm đúng bằng số nợ được bù.
        BigDecimal discountApplied = costs.signum() < 0 ? costs.negate().min(debt) : BigDecimal.ZERO;
        BigDecimal deductedDebt = debt.min(available.add(discountApplied));
        BigDecimal deductedDamage = costs.signum() < 0 ? discountApplied.negate()
                : costs.min(available.subtract(deductedDebt));
        BigDecimal refundable = available.subtract(deductedDebt).subtract(deductedDamage);
        // Da hoan tien: hoa don da duoc gach no bang coc (UC105), nen so lieu chot lay tu phieu hoan coc,
        // phan no con lai (neu coc khong du) van la cac hoa don chua tra.
        if (refunded != null) {
            deposit = nz(refunded.getOriginalDepositAmount());
            deductedDebt = nz(refunded.getDeductedDebtAmount());
            deductedDamage = nz(refunded.getDeductedDamageAmount());
            refundable = nz(refunded.getActualRefundAmount());
            debt = deductedDebt.add(debt);
        }
        BigDecimal mustPay = debt.subtract(deductedDebt).add(costs.subtract(deductedDamage).max(BigDecimal.ZERO));
        List<UnpaidInvoiceItem> invoices = unpaid.stream().map(i -> new UnpaidInvoiceItem(i.getInvoiceId(),
                i.getInvoiceCode(), i.getDueDate(), i.getRemainingAmount())).toList();
        List<SettlementItem> items = new ArrayList<>();
        invoices.forEach(i -> items.add(new SettlementItem(i.invoiceCode(), i.remainingAmount())));
        if (repair.signum() > 0) {
            items.add(new SettlementItem("Sửa chữa chưa lên hóa đơn", repair));
        }
        if (charges.signum() != 0) {
            items.add(new SettlementItem("Khoản phát sinh chưa lên hóa đơn", charges));
        }
        if (advance != null) {
            if (advance.rentCredit().signum() > 0) {
                items.add(new SettlementItem("Hoàn tiền phòng " + advance.unusedDays() + " ngày chưa ở",
                        advance.rentCredit().negate()));
            } else if (owedFinalMonth.signum() > 0) {
                items.add(new SettlementItem("Tiền phòng, dịch vụ tháng cuối (" + advance.unusedDays() + " ngày ở)",
                        owedFinalMonth));
            }
            String range = " (từ " + advance.from().format(SHORT_DAY) + " đến " + advance.to().format(SHORT_DAY) + ")";
            items.add(new SettlementItem("Điện" + range, advance.electric()));
            items.add(new SettlementItem("Nước" + range, advance.water()));
        }
        return new SettlementResponse(id, deposit, debt, damage, deductedDebt, deductedDamage, refundable, mustPay,
                invoices, contractDeposit, depositCollected, billed, List.copyOf(items), mode, issue,
                advance == null ? null : advance.rentCredit(), advance == null ? null : advance.electric(),
                advance == null ? null : advance.water(), advance == null ? null : advance.unusedDays(),
                advance == null ? null : advance.from(), advance == null ? null : advance.to(), inPlace);
    }

    private RentBillingMode checkoutMode(CheckoutRequest c) {
        var property = c.getContract().getRoom().getProperty();
        if (property == null) return RentBillingMode.ARREARS;
        return em.createQuery("""
                select p.rentBillingMode from MonthlyBillingPeriod p where p.property = :property
                  and p.monthYear = :month and (p.status <> 'DRAFT' or exists (
                    select i.invoiceId from Invoice i where i.calculatedFee.billingPeriod = p
                      and i.paymentStatus <> 'CANCELLED'))
                """, RentBillingMode.class).setParameter("property", property)
                .setParameter("month", YearMonth.from(advanceCheckoutDate(c)).toString())
                .setMaxResults(1).getResultList().stream().findFirst().orElse(property.getRentBillingMode());
    }

    private static LocalDate advanceCheckoutDate(CheckoutRequest c) {
        return c.getActualCheckoutDate() == null ? handoverDate(c) : c.getActualCheckoutDate();
    }

    /**
     * Thu sau, tháng cuối chưa có hóa đơn: tính ngay khi trả phòng. Khoản không theo công tơ (tiền phòng theo ngày ở,
     * nước cố định, dịch vụ...) lấy đúng cách kỳ tính tiền tính, lưu dưới dạng số âm ở rentCredit (khoản phải thu);
     * điện nước theo công tơ từ mốc đã tính tiền gần nhất (hoặc mốc nhận phòng) tới chỉ số cuối.
     */
    private AdvanceSettlement arrearsFinalMonth(CheckoutRequest c, CheckoutInspection inspection) {
        RentalContract contract = c.getContract();
        LocalDate day = advanceCheckoutDate(c);
        YearMonth month = YearMonth.from(day);
        if (day.isBefore(contract.getStartDate())) {
            throw new BusinessException("Ngày trả phòng phải từ ngày bắt đầu hợp đồng trở đi");
        }
        if (billingService.hasLaterInvoice(contract, month)) {
            throw new BusinessException("Hợp đồng đã có hóa đơn sau tháng trả phòng. Hãy xử lý hóa đơn đó trước khi tất toán");
        }
        BigDecimal fixed = billingService.finalMonthFixedCharges(contract, month, day).stream()
                .map(BillingService.FinalMonthLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add).max(BigDecimal.ZERO);
        LocalDate first = contract.getStartDate().isAfter(month.atDay(1)) ? contract.getStartDate() : month.atDay(1);
        int days = (int) java.time.temporal.ChronoUnit.DAYS.between(first, day) + 1;
        UtilityAmounts u = utilityAmounts(contract, month, day, inspection);
        return new AdvanceSettlement(fixed.negate(), days, u.electric(), u.water(), u.from(), day);
    }

    private record UtilityAmounts(BigDecimal electric, BigDecimal water, LocalDate from) {}

    /** Điện nước theo công tơ từ mốc đã tính tiền (hoặc mốc nhận phòng) tới chỉ số cuối của biên bản trả phòng. */
    private UtilityAmounts utilityAmounts(RentalContract contract, YearMonth month, LocalDate day,
                                          CheckoutInspection inspection) {
        boolean meteredElectric = isMetered(contract.getElectricMode());
        boolean meteredWater = isMetered(contract.getWaterMode());
        if (!meteredElectric && !meteredWater) {
            return new UtilityAmounts(BigDecimal.ZERO, BigDecimal.ZERO, day);
        }
        if ((meteredElectric && inspection.getFinalElectricMeter() == null)
                || (meteredWater && inspection.getFinalWaterMeter() == null)) {
            throw new BusinessException("Thiếu chỉ số điện/nước cuối trong biên bản trả phòng");
        }
        UtilityBaseline baseline = utilityBaseline(contract, month, day);
        if (baseline.day().isAfter(day)) {
            throw new BusinessException("Ngày của mốc chỉ số đã tính tiền sau ngày trả phòng. Hãy đối chiếu lại kỳ ghi chỉ số");
        }
        if (meterService.hasMeterReplacement(contract.getRoom().getRoomId(), baseline.day().plusDays(1), day)) {
            throw new BusinessException("Công tơ đã được thay trong khoảng tất toán. Cần đối chiếu các đoạn chỉ số trước khi hoàn cọc");
        }
        int usedElectric = meteredElectric ? inspection.getFinalElectricMeter() - baseline.electric() : 0;
        int usedWater = meteredWater ? inspection.getFinalWaterMeter() - baseline.water() : 0;
        if (usedElectric < 0 || usedWater < 0) {
            throw new BusinessException("Chỉ số điện/nước cuối nhỏ hơn mốc đã tính tiền hoặc mốc nhận phòng");
        }
        var plan = billingService.ratePlan(month);
        BigDecimal electricPrice = !meteredElectric ? BigDecimal.ZERO : contractPricing.electricOn(contract,
                month.atDay(1), plan == null ? null : plan.getElectricUnitPrice());
        BigDecimal waterPrice = !meteredWater ? BigDecimal.ZERO : contractPricing.waterOn(contract,
                month.atDay(1), plan == null ? null : plan.getWaterUnitPrice());
        if (electricPrice == null || waterPrice == null) {
            throw new BusinessException("Chưa có đơn giá điện nước hiệu lực trong tháng trả phòng " + month
                    + ". Vào Cài đặt, mục Đơn giá điện nước, thêm bảng giá hiệu lực cho tháng này (hoặc ghi giá trong hợp đồng) rồi thử lại");
        }
        return new UtilityAmounts(electricPrice.multiply(BigDecimal.valueOf(usedElectric)),
                waterPrice.multiply(BigDecimal.valueOf(usedWater)), baseline.day());
    }

    private AdvanceSettlement advanceSettlement(CheckoutRequest c, CheckoutInspection inspection) {
        if (inspection.getFinalElectricMeter() == null || inspection.getFinalWaterMeter() == null) {
            throw new BusinessException("Thiếu chỉ số điện/nước cuối trong biên bản trả phòng");
        }
        RentalContract contract = c.getContract();
        LocalDate day = advanceCheckoutDate(c);
        YearMonth month = YearMonth.from(day);
        if (day.isBefore(contract.getStartDate())) {
            throw new BusinessException("Ngày trả phòng phải từ ngày bắt đầu hợp đồng trở đi");
        }
        if (billingService.hasLaterInvoice(contract, month)) {
            throw new BusinessException("Hợp đồng đã có hóa đơn sau tháng trả phòng. Hãy xử lý hóa đơn đó trước khi tất toán");
        }
        BigDecimal credit = BigDecimal.ZERO;
        int unusedDays = month.lengthOfMonth() - day.getDayOfMonth();
        if (unusedDays > 0 && contract.getRoom().getProperty().isRefundUnusedRent()) {
            BigDecimal rentBilled = em.createQuery("""
                    select sum(d.subtotal) from FeeItemDetail d, Invoice i
                    where i.calculatedFee = d.calculatedFee and d.calculatedFee.contract = :contract
                      and d.calculatedFee.billingPeriod.monthYear = :month and i.paymentStatus <> 'CANCELLED'
                      and d.itemName = :rent
                    """, BigDecimal.class).setParameter("contract", contract).setParameter("month", month.toString())
                    .setParameter("rent", BillingService.ITEM_RENT).getSingleResult();
            credit = nz(rentBilled).subtract(billingService.rentThrough(contract, month, day))
                    .max(BigDecimal.ZERO).setScale(0, RoundingMode.HALF_UP);
        }

        boolean meteredElectric = isMetered(contract.getElectricMode());
        boolean meteredWater = isMetered(contract.getWaterMode());
        if (!meteredElectric && !meteredWater) { // không công tơ nào: tiền điện nước tháng cuối đã nằm trong hóa đơn tháng
            return new AdvanceSettlement(credit, unusedDays, BigDecimal.ZERO, BigDecimal.ZERO, day, day);
        }
        UtilityBaseline baseline = utilityBaseline(contract, month, day);
        if (baseline.day().isAfter(day)) {
            throw new BusinessException("Ngày của mốc chỉ số đã tính tiền sau ngày trả phòng. Hãy đối chiếu lại kỳ ghi chỉ số");
        }
        if (meterService.hasMeterReplacement(contract.getRoom().getRoomId(), baseline.day().plusDays(1), day)) {
            throw new BusinessException("Công tơ đã được thay trong khoảng tất toán. Cần đối chiếu các đoạn chỉ số trước khi hoàn cọc");
        }
        int usedElectric = meteredElectric ? inspection.getFinalElectricMeter() - baseline.electric() : 0;
        int usedWater = meteredWater ? inspection.getFinalWaterMeter() - baseline.water() : 0;
        if (usedElectric < 0 || usedWater < 0) {
            throw new BusinessException("Chỉ số điện/nước cuối nhỏ hơn mốc đã tính tiền hoặc mốc nhận phòng");
        }
        var plan = billingService.ratePlan(month);
        // Giá ghi trong hợp đồng (hoặc phụ lục đã ký) được ưu tiên, không có thì dùng bảng giá của khu.
        BigDecimal electricPrice = !meteredElectric ? BigDecimal.ZERO : contractPricing.electricOn(contract,
                month.atDay(1), plan == null ? null : plan.getElectricUnitPrice());
        BigDecimal waterPrice = !meteredWater ? BigDecimal.ZERO : contractPricing.waterOn(contract,
                month.atDay(1), plan == null ? null : plan.getWaterUnitPrice());
        if (electricPrice == null || waterPrice == null) {
            throw new BusinessException("Chưa có đơn giá điện nước hiệu lực trong tháng trả phòng " + month
                    + ". Vào Cài đặt, mục Đơn giá điện nước, thêm bảng giá hiệu lực cho tháng này (hoặc ghi giá trong hợp đồng) rồi thử lại");
        }
        return new AdvanceSettlement(credit, unusedDays, electricPrice.multiply(BigDecimal.valueOf(usedElectric)),
                waterPrice.multiply(BigDecimal.valueOf(usedWater)), baseline.day(), day);
    }

    private UtilityBaseline utilityBaseline(RentalContract contract, YearMonth month, LocalDate checkoutDay) {
        if (!contract.getStartDate().isBefore(month.atDay(1))) {
            CheckinRecord checkin = checkinRecord(contract.getContractId());
            if (checkin != null && checkin.initialElectricMeter() != null && checkin.initialWaterMeter() != null
                    && checkin.checkinDate() != null && !checkin.checkinDate().isAfter(checkoutDay)) {
                return new UtilityBaseline(checkin.initialElectricMeter(), checkin.initialWaterMeter(), checkin.checkinDate());
            }
            throw new BusinessException("Thiếu chỉ số điện/nước nhận phòng của hợp đồng này");
        }
        YearMonth previous = month.minusMonths(1);
        MeterReading meter = billingService.billedRoomMeter(contract, previous);
        if (meter == null || meter.getNewElectric() == null || meter.getNewWater() == null) {
            throw new BusinessException("Thiếu mốc chỉ số điện/nước tháng " + previous + " đã tính vào hóa đơn của phòng này");
        }
        return new UtilityBaseline(meter.getNewElectric(), meter.getNewWater(), meter.getPeriod().getEndDate());
    }

    private static boolean isMetered(String mode) {
        return mode == null || "BY_METER".equals(mode);
    }

    private record UtilityBaseline(int electric, int water, LocalDate day) {}

    private record AdvanceSettlement(BigDecimal rentCredit, int unusedDays, BigDecimal electric, BigDecimal water,
                                     LocalDate from, LocalDate to) {
        static AdvanceSettlement from(DepositRefundVoucher voucher) {
            return new AdvanceSettlement(voucher.getUnusedRentCredit(), voucher.getUnusedRentDays(),
                    voucher.getFinalElectricAmount(), voucher.getFinalWaterAmount(), voucher.getUtilityFromDate(),
                    voucher.getUtilityToDate());
        }
    }

    /** Đã có hóa đơn cho tháng trả phòng chưa (tiền phòng theo ngày và điện nước phần tháng cuối). */
    private boolean finalMonthBilled(CheckoutRequest c, RentBillingMode mode) {
        LocalDate d = mode == RentBillingMode.ADVANCE ? advanceCheckoutDate(c)
                : c.getActualCheckoutDate() != null ? c.getActualCheckoutDate() : c.getExpectedCheckoutDate();
        String ym = YearMonth.from(d).toString();
        Long n = (Long) em.createQuery("select count(i) from Invoice i where i.calculatedFee.contract.contractId = :c "
                        + "and i.calculatedFee.billingPeriod.monthYear = :ym and i.paymentStatus <> 'CANCELLED'")
                .setParameter("c", c.getContract().getContractId()).setParameter("ym", ym).getSingleResult();
        return n > 0;
    }

    private List<Invoice> unpaidInvoices(Integer contractId) {
        return em.createQuery("select i from Invoice i join fetch i.calculatedFee f where f.contract.contractId = :c"
                + " and i.paymentStatus in ('UNPAID','PARTIALLY_PAID','OVERDUE') and i.remainingAmount > 0"
                + " order by i.dueDate, i.invoiceId", Invoice.class).setParameter("c", contractId).getResultList();
    }

    private BigDecimal debtTotal(Integer contractId) {
        return unpaidInvoices(contractId).stream().map(i -> nz(i.getRemainingAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    // ---------- UC106: phieu hoan coc ----------

    @Transactional
    public RefundVoucherResponse createRefundVoucher(Integer id) {
        CheckoutRequest c = find(id);
        em.refresh(c.getContract().getRoom().getProperty(), LockModeType.PESSIMISTIC_WRITE);
        em.refresh(c, LockModeType.PESSIMISTIC_WRITE);
        requireStatus(c, "INSPECTING");
        if (inspectionRepository.findByCheckout_CheckoutId(id).isEmpty()) {
            throw new BusinessException("Cần ghi nhận hiện trạng phòng trước khi lập phiếu hoàn cọc");
        }
        if (voucherRepository.findByCheckout_CheckoutId(id).isPresent()) {
            throw new BusinessException("Yêu cầu trả phòng này đã có phiếu hoàn cọc");
        }
        requireFinalMonthBilled(c);
        SettlementResponse s = settlement(id);
        DepositRefundVoucher v = new DepositRefundVoucher();
        v.setCheckout(c);
        v.setOriginalDepositAmount(s.originalDeposit());
        v.setDeductedDebtAmount(s.deductedDebt());
        v.setDeductedDamageAmount(s.deductedDamage());
        v.setActualRefundAmount(s.refundable());
        v.setStatus("PENDING");
        return RefundVoucherResponse.from(voucherRepository.save(v));
    }

    @Transactional(readOnly = true)
    public RefundVoucherResponse getRefundVoucher(Integer checkoutId) {
        find(checkoutId);
        return RefundVoucherResponse.from(voucherRepository.findByCheckout_CheckoutId(checkoutId)
                .orElseThrow(() -> BusinessException.notFound("Phiếu hoàn cọc")));
    }

    /** M3: huy phieu hoan coc con PENDING de lap lai (hoac sua hien trang phong, huy yeu cau). Da hoan tien thi khong huy duoc. */
    @Transactional
    public void cancelRefundVoucher(Integer checkoutId) {
        find(checkoutId);
        DepositRefundVoucher v = voucherRepository.findByCheckout_CheckoutId(checkoutId)
                .orElseThrow(() -> BusinessException.notFound("Phiếu hoàn cọc"));
        if (!"PENDING".equals(v.getStatus())) {
            throw new BusinessException("Phiếu hoàn cọc đã được hoàn tiền, không hủy được");
        }
        voucherRepository.delete(v);
    }

    /** Ghi nhan da chi tra tien hoan coc. Phieu duoc tinh lai theo so lieu hien tai (M3). */
    @Transactional
    public RefundVoucherResponse payRefund(Integer refundId) {
        DepositRefundVoucher v = voucherRepository.findById(refundId)
                .orElseThrow(() -> BusinessException.notFound("Phiếu hoàn cọc"));
        RentalContract contract = v.getCheckout().getContract();
        em.refresh(contract.getRoom().getProperty(), LockModeType.PESSIMISTIC_WRITE);
        em.refresh(v, LockModeType.PESSIMISTIC_WRITE);
        if (!"PENDING".equals(v.getStatus())) {
            throw new BusinessException("Phiếu hoàn cọc này đã được hoàn tiền");
        }
        // M3: phieu la anh chup luc lap; khach co the da tra no / co hoa don moi phat hanh tu do. Tinh lai theo so
        // lieu hien tai ngay luc hoan (truoc khi doi trang thai) de khong tru coc cho khoan da tra hai lan.
        requireFinalMonthBilled(v.getCheckout());
        if (checkoutMode(v.getCheckout()) == RentBillingMode.ADVANCE) {
            // Chờ các giao dịch đang trả hóa đơn hoàn tất rồi mới chốt công nợ và tiền hoàn.
            em.createQuery("select i from Invoice i where i.calculatedFee.contract = :contract order by i.invoiceId", Invoice.class)
                    .setParameter("contract", contract).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        }
        SettlementResponse fresh = settlement(v.getCheckout().getCheckoutId());
        v.setOriginalDepositAmount(fresh.originalDeposit());
        v.setDeductedDebtAmount(fresh.deductedDebt());
        v.setDeductedDamageAmount(fresh.deductedDamage());
        v.setActualRefundAmount(fresh.refundable());
        v.setUnusedRentCredit(fresh.unusedRentCredit());
        v.setUnusedRentDays(fresh.unusedRentDays());
        v.setFinalElectricAmount(fresh.finalElectricAmount());
        v.setFinalWaterAmount(fresh.finalWaterAmount());
        v.setUtilityFromDate(fresh.utilityFromDate());
        v.setUtilityToDate(fresh.utilityToDate());
        billingService.settleUnbilledRepairs(contract.getContractId());
        chargeService.settleUnbilledCharges(contract.getContractId());
        if (fresh.finalMonthInPlace()) {
            CheckoutInspection ins = inspectionRepository.findByCheckout_CheckoutId(v.getCheckout().getCheckoutId())
                    .orElseThrow(() -> new BusinessException("Cần ghi nhận hiện trạng phòng trước khi hoàn cọc"));
            if (ins.getFinalElectricMeter() != null && ins.getFinalWaterMeter() != null) {
                meterService.recordClosingReading(contract.getRoom().getRoomId(), fresh.utilityToDate(),
                        ins.getFinalElectricMeter(), ins.getFinalWaterMeter(),
                        ins.getInspectedBy() == null ? null : ins.getInspectedBy().getUserId(), contract);
            }
        }
        if (fresh.rentBillingMode() == RentBillingMode.ADVANCE) {
            billingService.settleChargesWithoutInvoice(contract.getContractId());
        }
        v.setStatus("REFUNDED");
        v.setRefundDate(LocalDateTime.now());
        DepositRefundVoucher saved = voucherRepository.save(v);
        applyDepositToInvoices(saved.getCheckout().getContract().getContractId(), nz(saved.getDeductedDebtAmount()));
        em.flush();
        debtService.recalculate();
        return RefundVoucherResponse.from(saved);
    }

    /**
     * UC105: gach no hoa don bang tien coc da khau tru. Di tu hoa don cu nhat, moi hoa don gach toi da
     * so con no cua no; het tien thi dung. Hoa don duoc gach du -> PAID, gach mot phan -> PARTIALLY_PAID.
     */
    private void applyDepositToInvoices(Integer contractId, BigDecimal amount) {
        BigDecimal left = amount;
        for (Invoice i : unpaidInvoices(contractId)) {
            if (left.signum() <= 0) {
                break;
            }
            em.refresh(i, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE); // khoa + doc lai so da tra moi nhat
            BigDecimal remaining = nz(i.getTotalAmount()).subtract(nz(i.getPaidAmount()));
            if ("CANCELLED".equals(i.getPaymentStatus()) || remaining.signum() <= 0) {
                continue;
            }
            BigDecimal pay = remaining.min(left);
            // dung chung quy tac trang thai cua InvoiceBalanceCalculator (PAID / OVERDUE / PARTIALLY_PAID)
            new com.group7.minihouse.toan.service.InvoiceBalanceCalculator()
                    .setPaid(i, nz(i.getPaidAmount()).add(pay), LocalDate.now());
            left = left.subtract(pay);
        }
    }

    // ---------- UC107: ban giao, thanh ly ----------

    @Transactional
    public CheckoutResponse finalizeCheckout(Integer id, Integer actorId) {
        CheckoutRequest c = find(id);
        requireStatus(c, "INSPECTING");
        DepositRefundVoucher v = voucherRepository.findByCheckout_CheckoutId(id)
                .orElseThrow(() -> new BusinessException("Chưa lập phiếu hoàn cọc"));
        if (!"REFUNDED".equals(v.getStatus())) {
            throw new BusinessException("Cần ghi nhận hoàn tiền đặt cọc trước khi thanh lý hợp đồng");
        }
        c.setStatus("FINALIZED");
        c.setActualCheckoutDate(v.getUtilityToDate() == null ? handoverDate(c) : v.getUtilityToDate());
        RentalContract contract = c.getContract();
        CheckoutRequest saved = checkoutRepository.save(c);
        var ins = inspectionRepository.findByCheckout_CheckoutId(id).orElse(null);
        // F8: khach con phai tra them (no / boi thuong vuot coc) thi ghi ro vao lich su hop dong, khong de bien mat
        SettlementResponse s = settlement(id);
        if (s.tenantMustPay().signum() > 0) {
            ContractAdjustment a = new ContractAdjustment();
            a.setContract(contract);
            a.setAdjustmentType("DEPOSIT_SHORTFALL");
            a.setOldValue("Coc hoan " + nz(s.refundable()).toBigInteger());
            a.setNewValue("Khách còn phải trả " + s.tenantMustPay().toBigInteger() + " dong (vuot coc)");
            if (actorId != null) {
                a.setAdjustedBy(em.getReference(User.class, actorId));
            }
            em.persist(a);
        }
        // Dung chung duong ket thuc hop dong voi Cham dut som (ContractEndService)
        endService.end(contract, saved.getActualCheckoutDate(), "Trả phòng, thanh lý hợp đồng",
                actorId != null ? actorId
                        : ins == null || ins.getInspectedBy() == null ? null : ins.getInspectedBy().getUserId(),
                ins == null || v.getUtilityToDate() != null ? null : ins.getFinalElectricMeter(),
                ins == null || v.getUtilityToDate() != null ? null : ins.getFinalWaterMeter());
        return CheckoutResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public HandoverReport handoverReport(Integer id) {
        CheckoutRequest c = find(id);
        InspectionResponse ins = inspectionRepository.findByCheckout_CheckoutId(id).map(CheckoutService::toResponse)
                .orElse(null);
        RefundVoucherResponse voucher = voucherRepository.findByCheckout_CheckoutId(id)
                .map(RefundVoucherResponse::from).orElse(null);
        return new HandoverReport(CheckoutResponse.from(c), ins, settlement(c, false), voucher,
                checkinRecord(c.getContract().getContractId()));
    }

    /** F5: bien ban nhan phong cua hop dong (null neu chua lap) de doi chieu hien trang luc tra phong. */
    @Transactional(readOnly = true)
    public CheckinRecord checkinRecord(Integer contractId) {
        return em.createQuery("select k from CheckinInspection k where k.contract.contractId = :c "
                        + "and k.room = k.contract.room order by k.inspectionId desc",
                        com.group7.minihouse.chi.entity.CheckinInspection.class)
                .setParameter("c", contractId).setMaxResults(1).getResultList().stream().findFirst()
                .map(k -> new CheckinRecord(k.getInspectionId(), k.getCheckinDate(), k.getInitialElectricMeter(),
                        k.getInitialWaterMeter(), k.getKeyHandedCount(), k.getFurnishingsCondition(), k.getNotes(),
                        k.getInspectionPhotoUrl(), k.getTenantConfirmed(), k.getInspectedByName()))
                .orElse(null);
    }

    private CheckoutRequest find(Integer id) {
        return checkoutRepository.findById(id).orElseThrow(() -> BusinessException.notFound("Yêu cầu trả phòng"));
    }

    private static void requireStatus(CheckoutRequest c, String expected) {
        if (!expected.equals(c.getStatus())) {
            throw new BusinessException("Yêu cầu trả phòng phải ở trạng thái " + expected
                    + " (hiện tại: " + c.getStatus() + ")");
        }
    }
}
