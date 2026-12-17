package com.group7.minihouse.phi.service;

import static com.group7.minihouse.shared.entity.OperatingExpense.CATEGORY_ELECTRIC_POOL;
import static com.group7.minihouse.shared.entity.OperatingExpense.CATEGORY_WATER_POOL;
import static com.group7.minihouse.shared.util.UtilityModes.BY_METER;
import static com.group7.minihouse.shared.util.UtilityModes.FIXED_ROOM;
import static com.group7.minihouse.shared.util.UtilityModes.PER_PERSON;
import static com.group7.minihouse.shared.util.UtilityModes.SHARED;

import com.group7.minihouse.phi.dto.BillingDtos.SharedAllocation;
import com.group7.minihouse.phi.dto.BillingDtos.AddItemRequest;
import com.group7.minihouse.phi.dto.BillingDtos.Anomaly;
import com.group7.minihouse.phi.dto.BillingDtos.CalculationResult;
import com.group7.minihouse.phi.dto.BillingDtos.CreatePeriodRequest;
import com.group7.minihouse.phi.dto.BillingDtos.EligibleContract;
import com.group7.minihouse.phi.dto.BillingDtos.FeeResponse;
import com.group7.minihouse.phi.dto.BillingDtos.Issue;
import com.group7.minihouse.phi.dto.BillingDtos.ItemResponse;
import com.group7.minihouse.phi.dto.BillingDtos.PeriodCreated;
import com.group7.minihouse.phi.dto.BillingDtos.PeriodResponse;
import com.group7.minihouse.phi.dto.BillingDtos.ServicePreview;
import com.group7.minihouse.phi.dto.BillingDtos.UpdateItemRequest;
import com.group7.minihouse.phi.repository.BillingPeriodRepository;
import com.group7.minihouse.phi.repository.CalculatedFeeRepository;
import com.group7.minihouse.phi.repository.ContractChargeRepository;
import com.group7.minihouse.phi.repository.FeeItemRepository;
import com.group7.minihouse.shared.entity.CalculatedMonthlyFee;
import com.group7.minihouse.shared.entity.ContractAdjustment;
import com.group7.minihouse.shared.entity.ContractCharge;
import com.group7.minihouse.shared.entity.FeeItemDetail;
import com.group7.minihouse.shared.entity.MaintenanceLog;
import com.group7.minihouse.shared.entity.MaintenanceRequest;
import com.group7.minihouse.shared.entity.MeterReading;
import com.group7.minihouse.shared.entity.MonthlyBillingPeriod;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.PropertyServiceRate;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.RentBillingMode;
import com.group7.minihouse.shared.entity.RoomCustomRate;
import com.group7.minihouse.shared.entity.ServiceRatePlan;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.util.DepositLedger;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * UC66-75: tinh tien hang thang theo ky (khu tro + thang). Ky o trang thai DRAFT thi tinh/sua/tinh lai thoai mai,
 * duyet (APPROVED) xong thi khoa; UC77 phat hanh hoa don (InvoiceService cua Toan) chi chay khi ky khac DRAFT.
 *
 * Nguon su that cua tien la cac dong fee_item_details; cac cot rent/electric/water/service/surcharge/discount/
 * late_penalty/total o calculated_monthly_fees luon duoc tinh lai tu cac dong do (xem recompute) nen sua tay 1 dong
 * (UC74) khong lam lech tong. Dien nuoc chung cua khu (UC65/72) = cac khoan chi nhom "Dien nuoc chung" trong
 * operating_expenses (ghi bang /api/expenses cua Viet), chia cho cac phong theo so nguoi o.
 */
@Service
public class BillingService {

    public static final String ITEM_RENT = "Tiền phòng";
    public static final String ITEM_ELECTRIC = "Điện";
    public static final String ITEM_WATER = "Nước";
    public static final String ITEM_WATER_FIXED = "Nước (cố định)";
    public static final String ITEM_ELECTRIC_POOL = "Điện (chia công tơ tổng)";
    public static final String ITEM_WATER_POOL = "Nước (chia công tơ tổng)";
    static final String ITEM_SURCHARGE = "Phụ thu";
    static final String ITEM_DISCOUNT = "Giảm trừ";
    static final String ITEM_PENALTY = "Phạt trễ hạn";
    /** Khoan nhap tay: tien to nay giu lai khi tinh lai ky, tinh vao phu thu (so duong) hoac giam tru (so am). */
    static final String MANUAL = "✎ ";
    public static final String ITEM_SHARED = "Điện nước và dịch vụ chung (phân bổ)";
    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("MM/yyyy");
    /** Phụ phí thiết bị lắp cho phòng (room_addon_fees), tính vào nhóm dịch vụ. */
    static final String ITEM_ADDON = "Thiết bị: ";
    public static final String ITEM_REPAIR = "Sửa chữa: ";
    public static final String ITEM_CONTRACT_CHARGE = "Khoản phát sinh: ";
    private static final String REPAIR_SETTLED = "REPAIR_SETTLED";
    private static final List<String> SHARED_CATEGORIES = List.of("Điện nước chung", "Dịch vụ chung");
    private static final List<String> METER_ITEMS = List.of(ITEM_ELECTRIC, ITEM_WATER);
    private static final List<String> SHARED_ITEMS = List.of(ITEM_SHARED, ITEM_ELECTRIC_POOL, ITEM_WATER_POOL);
    static final BigDecimal ANOMALY_RATIO = new BigDecimal("1.5");
    private static final List<String> LIVE_AT_MONTH =
            List.of("ACTIVE", "EXPIRING_SOON", "EXPIRED", "TERMINATED");
    private static final String UNBILLED_REPAIRS = """
            select l, c.contractId from MaintenanceLog l join l.request r, RentalContract c
            where r.chargeTo = 'TENANT' and r.chargeConfirmedAt is not null
            and r.status in ('RESOLVED', 'CLOSED') and l.repairCost > 0
            and l.maintenanceLogId = (select max(m.maintenanceLogId) from MaintenanceLog m where m.request = r)
            and c.contractId = (select max(k.contractId) from RentalContract k
                where k.room = r.room and k.tenant = r.tenant and k.status in :statuses
                and not exists (select v.refundId from DepositRefundVoucher v
                    where v.checkout.contract = k and v.status = 'REFUNDED')
                and not exists (select x.checkoutId from CheckoutRequest x
                    where x.contract = k and x.status = 'FINALIZED'))
            and not exists (select d.detailId from FeeItemDetail d where d.sourceRequestId = r.requestId)
            and not exists (select a.adjustmentId from ContractAdjustment a
                where a.adjustmentType = :settledType and a.oldValue = cast(r.requestId as String))
            """;

    private final BillingPeriodRepository periodRepo;
    private final CalculatedFeeRepository feeRepo;
    private final FeeItemRepository itemRepo;
    private final ContractChargeRepository chargeRepo;
    private final EntityManager em;
    private final ActivityLogService activityLogService;
    private final Clock clock;
    private final ContractPricing pricing;

    public BillingService(BillingPeriodRepository periodRepo, CalculatedFeeRepository feeRepo,
                          FeeItemRepository itemRepo, EntityManager em, ActivityLogService activityLogService,
                          Clock clock, ContractPricing pricing, ContractChargeRepository chargeRepo) {
        this.periodRepo = periodRepo;
        this.feeRepo = feeRepo;
        this.itemRepo = itemRepo;
        this.em = em;
        this.activityLogService = activityLogService;
        this.clock = clock;
        this.pricing = pricing;
        this.chargeRepo = chargeRepo;
    }

    // ------------------------------------------------------------------ UC66: tao ky

    @Transactional
    public PeriodCreated createPeriod(CreatePeriodRequest req, Integer actorId, String ip) {
        if (req == null || req.propertyId() == null || req.monthYear() == null) {
            throw bad("Cần propertyId và monthYear (YYYY-MM)");
        }
        YearMonth ym = parseMonth(req.monthYear());
        Property property = em.find(Property.class, req.propertyId());
        if (property == null) {
            throw BusinessException.notFound("Khu trọ " + req.propertyId());
        }
        em.refresh(property, LockModeType.PESSIMISTIC_WRITE);
        String key = ym.toString();
        requireMonthReached(ym, property.getRentBillingMode());
        if (periodRepo.existsByPropertyPropertyIdAndMonthYear(req.propertyId(), key)) {
            throw new BusinessException(HttpStatus.CONFLICT, "Khu trọ đã có kỳ tính tiền tháng " + key);
        }
        MonthlyBillingPeriod p = new MonthlyBillingPeriod();
        p.setProperty(property);
        p.setRentBillingMode(property.getRentBillingMode());
        p.setMonthYear(key);
        p.setCreationDate(LocalDateTime.now(clock));
        p.setStatus("DRAFT");
        MonthlyBillingPeriod saved = periodRepo.save(p);
        audit(actorId, "CREATE_BILLING_PERIOD", "Tao ky tinh tien " + key + " khu tro " + req.propertyId(), ip);
        List<EligibleContract> contracts = eligibleContracts(saved, ym).stream()
                .map(c -> new EligibleContract(c.getContractId(), c.getRoom().getRoomId(),
                        c.getRoom().getRoomCode(), c.getTenant().getTenantId(), c.getTenant().getFullName(),
                        c.getStatus()))
                .toList();
        return new PeriodCreated(toResponse(saved, 0, BigDecimal.ZERO), contracts);
    }

    /**
     * Kỳ tính tiền chỉ lập và duyệt cho tháng đã tới: thu sau thì tối đa là tháng hiện tại, thu tiền phòng trả trước
     * thì thêm được tháng kế tiếp (tiền phòng thu trước một tháng).
     */
    private void requireMonthReached(YearMonth ym, RentBillingMode mode) {
        YearMonth latest = YearMonth.now(clock);
        if (mode == RentBillingMode.ADVANCE) {
            latest = latest.plusMonths(1);
        }
        if (ym.isAfter(latest)) {
            throw new BusinessException(HttpStatus.CONFLICT, "Chưa tới tháng " + ym.getMonthValue() + "/" + ym.getYear()
                    + " nên chưa lập hoặc duyệt được kỳ này. Kỳ tính tiền chỉ lập cho "
                    + (mode == RentBillingMode.ADVANCE ? "tháng hiện tại hoặc tháng kế tiếp" : "tháng hiện tại hoặc các tháng trước")
                    + ". Hãy chọn đúng tháng ở danh sách Các kỳ tính tiền.");
        }
    }

    @Transactional(readOnly = true)
    public List<PeriodResponse> listPeriods(Integer propertyId) {
        return periodRepo.findByPropertyPropertyIdOrderByMonthYearDesc(propertyId).stream()
                .map(p -> {
                    List<CalculatedMonthlyFee> fees = feeRepo.findByPeriod(p.getBillingPeriodId());
                    return toResponse(p, fees.size(), sum(fees));
                }).toList();
    }

    @Transactional(readOnly = true)
    public CalculationResult get(Integer periodId) {
        MonthlyBillingPeriod p = period(periodId);
        List<CalculatedMonthlyFee> fees = feeRepo.findByPeriod(periodId);
        return new CalculationResult(toResponse(p, fees.size(), sum(fees)),
                fees.stream().map(f -> toResponse(f, false)).toList(), List.of());
    }

    @Transactional(readOnly = true)
    public FeeResponse getFee(Integer feeId) {
        return toResponse(fee(feeId), true);
    }

    // ------------------------------------------------------------------ UC67: kiem tra dau vao

    @Transactional(readOnly = true)
    public List<Issue> validate(Integer periodId) {
        MonthlyBillingPeriod p = period(periodId);
        YearMonth ym = YearMonth.parse(p.getMonthYear());
        List<Issue> issues = new ArrayList<>();
        RentBillingMode mode = billingModeForValidation(p);
        if (mode != p.getRentBillingMode()) {
            issues.add(new Issue(null, "Cách thu tiền phòng của khu trọ đã đổi. Hãy Tính lại kỳ nháp trước khi duyệt."));
        }
        YearMonth utilityMonth = mode.utilityMonth(ym);
        Set<Integer> previouslyBilled = roomsBilledInArrears(p, mode, utilityMonth);
        List<RentalContract> contracts = eligibleContracts(p, ym).stream()
                .filter(c -> mode == RentBillingMode.ARREARS ? needsReadings(c)
                        : needsAdvanceReading(c, utilityMonth, previouslyBilled))
                .toList();
        boolean needsReadings = !contracts.isEmpty();
        if (needsReadings && ratePlan(utilityMonth) == null
                && contracts.stream().anyMatch(BillingService::needsUtilityRatePlan)) {
            issues.add(new Issue(null, "Chưa có đơn giá điện nước hiệu lực trong tháng " + utilityMonth));
        }
        var readingPeriod = needsReadings ? readingPeriod(p.getProperty().getPropertyId(), utilityMonth) : null;
        if (needsReadings && readingPeriod == null) issues.add(missingReadingPeriod(utilityMonth));
        addContractWarnings(p, ym, issues);
        for (RentalContract c : contracts) {
            if (readingPeriod == null) {
                break;
            }
            MeterReading m = reading(c.getRoom().getRoomId(), readingPeriod.getPeriodId());
            if (!readingAppliesTo(m, c, mode)) {
                issues.add(new Issue(c.getRoom().getRoomCode(), missingReading(mode, utilityMonth)));
            } // chỉ số chưa xác nhận chỉ hiện làm cảnh báo lúc tính (addMeter), không chặn
        }
        addUtilityBillWarning(p, issues);
        return issues;
    }

    /** Thông tư 60/2025/TT-BCT Điều 12 khoản 5: tổng tiền điện chủ trọ thu không được vượt hóa đơn của điện lực. */
    private void addUtilityBillWarning(MonthlyBillingPeriod p, List<Issue> issues) {
        if (p.getUtilityProviderBill() == null) {
            return;
        }
        BigDecimal collected = feeRepo.findByPeriod(p.getBillingPeriodId()).stream()
                .map(f -> f.getElectricAmount() == null ? BigDecimal.ZERO : f.getElectricAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (collected.compareTo(p.getUtilityProviderBill()) > 0) {
            issues.add(new Issue(null, "Tổng tiền điện thu của các phòng (" + collected.toBigInteger() + " ₫) lớn hơn hóa đơn điện lực ("
                    + p.getUtilityProviderBill().toBigInteger() + " ₫). Theo Thông tư 60/2025 chủ trọ không được thu vượt hóa đơn điện lực. "
                    + "Cách sửa: kiểm tra lại đơn giá điện trong hợp đồng hoặc chỉ số công tơ, rồi bấm Tính lại."));
        }
    }

    /** Nhập (hoặc xóa) tổng tiền trên hóa đơn điện lực của kỳ để đối chiếu với tiền điện đã thu. Chỉ sửa được khi kỳ còn nháp. */
    @Transactional
    public PeriodResponse setUtilityProviderBill(Integer periodId, BigDecimal amount, Integer actorId, String ip) {
        MonthlyBillingPeriod p = period(periodId);
        lockPeriodForChanges(p);
        requireDraft(p);
        if (amount != null && (amount.signum() < 0 || amount.stripTrailingZeros().scale() > 2)) {
            throw bad("Tổng hóa đơn điện lực phải là số tiền từ 0 trở lên, tối đa 2 chữ số thập phân. Hãy nhập lại số ở hóa đơn của điện lực.");
        }
        p.setUtilityProviderBill(amount);
        audit(actorId, "SET_UTILITY_BILL", "Nhap hoa don dien luc ky " + p.getMonthYear() + ": " + amount, ip);
        List<CalculatedMonthlyFee> fees = feeRepo.findByPeriod(periodId);
        return toResponse(p, fees.size(), sum(fees));
    }

    // ------------------------------------------------------------------ UC68-73: tinh tien

    @Transactional
    public boolean calculateUnpreparedPeriod(Integer periodId) {
        MonthlyBillingPeriod period = period(periodId);
        lockPeriodForChanges(period);
        if (!"DRAFT".equals(period.getStatus()) || !feeRepo.findByPeriod(periodId).isEmpty()
                || !validate(periodId).isEmpty()) {
            return false;
        }
        calculate(period, null, null, null);
        return true;
    }

    /** Tính lại kỳ DRAFT từ hợp đồng, chỉ số, đơn giá và các khoản được giữ lại. */
    @Transactional
    public CalculationResult calculate(Integer periodId, Integer actorId, String ip) {
        return calculate(periodId, actorId, ip, null);
    }

    @Transactional
    public CalculationResult calculate(Integer periodId, Integer actorId, String ip,
                                       SharedAllocation sharedAllocation) {
        MonthlyBillingPeriod p = period(periodId);
        lockPeriodForChanges(p);
        return calculate(p, actorId, ip, sharedAllocation);
    }

    private void lockPeriodForChanges(MonthlyBillingPeriod period) {
        // Cùng khóa khu trọ với xác nhận phí và hoàn cọc khi lấy các khoản sửa chữa chưa thu.
        em.lock(period.getProperty(), LockModeType.PESSIMISTIC_WRITE);
        em.refresh(period, LockModeType.PESSIMISTIC_WRITE);
    }

    private CalculationResult calculate(MonthlyBillingPeriod p, Integer actorId, String ip,
                                        SharedAllocation sharedAllocation) {
        requireDraft(p);
        Integer periodId = p.getBillingPeriodId();
        if (hasInvoicesInPeriod(periodId)) {
            throw new BusinessException(HttpStatus.CONFLICT, "Kỳ " + p.getMonthYear() + " đã có hóa đơn (kể cả hóa đơn "
                    + "đã hủy) nên không tính lại toàn kỳ được. Sửa từng khoản trong bảng tính của phòng cần sửa rồi duyệt lại");
        }
        YearMonth ym = YearMonth.parse(p.getMonthYear());
        Integer propertyId = p.getProperty().getPropertyId();
        List<Issue> warnings = new ArrayList<>();

        // Khoan nhap tay (tien to MANUAL) duoc giu lai theo phong, dung lai sau khi tinh
        Map<Integer, List<Line>> manual = new HashMap<>();
        for (FeeItemDetail i : em.createQuery("select i from FeeItemDetail i where i.calculatedFee.billingPeriod.billingPeriodId = :p "
                + "and i.itemName like :pre order by i.detailId", FeeItemDetail.class)
                .setParameter("p", periodId).setParameter("pre", MANUAL + "%").getResultList()) {
            manual.computeIfAbsent(i.getCalculatedFee().getRoom().getRoomId(), k -> new ArrayList<>())
                    .add(new Line(i.getItemName(), i.getQuantity(), i.getUnitPrice()));
        }
        // Xac dinh hop dong nao duoc tinh TRUOC khi xoa bang tinh cu (hop dong da tung duoc tinh = da ban giao)
        Set<Integer> eligibleIds = new HashSet<>();
        eligibleContracts(p, ym).forEach(c -> eligibleIds.add(c.getContractId()));
        addContractWarnings(p, ym, warnings);
        feeRepo.deleteItemsOfPeriod(periodId);
        feeRepo.deleteFeesOfPeriod(periodId);
        em.flush();
        em.clear();
        p = period(periodId);
        RentBillingMode mode = p.getProperty().getRentBillingMode();
        p.setRentBillingMode(mode);
        YearMonth utilityMonth = mode.utilityMonth(ym);
        Set<Integer> previouslyBilled = roomsBilledInArrears(p, mode, utilityMonth);
        Map<FeeKey, List<FeeItemDetail>> retainedCharges = em.createQuery(
                "select i from FeeItemDetail i join fetch i.calculatedFee f "
                        + "where f.billingPeriod.billingPeriodId = :p "
                        + "and (i.sourceRequestId is not null or i.sourceChargeId is not null) "
                        + "order by i.detailId", FeeItemDetail.class)
                .setParameter("p", periodId).getResultList().stream()
                .collect(Collectors.groupingBy(i -> new FeeKey(i.getCalculatedFee().getContract().getContractId(),
                        i.getCalculatedFee().getRoom().getRoomId())));

        List<PropertyServiceRate> services = em.createQuery(
                "select s from PropertyServiceRate s where s.property.propertyId = :p and s.isActive = true "
                        + "order by s.rateId", PropertyServiceRate.class)
                .setParameter("p", propertyId).getResultList();

        // Lần 1: tính tiền phòng và điện nước theo chỉ số, đếm số người ở để phân bổ chi phí chung.
        // Phòng đổi khách giữa tháng có một bảng tính cho mỗi hợp đồng. Chỉ số định kỳ tính cho hợp đồng sau cùng.
        Map<Integer, List<MeterReading>> closingReadings = transferClosingReadings(eligibleIds, utilityMonth);
        List<Draft> drafts = new ArrayList<>();
        Map<Integer, List<RentalContract>> byRoom = new java.util.LinkedHashMap<>();
        for (RentalContract c : candidateContracts(p, ym)) {
            if (!eligibleIds.contains(c.getContractId())) {
                continue;
            }
            byRoom.computeIfAbsent(c.getRoom().getRoomId(), k -> new ArrayList<>()).add(c);
        }
        List<RentalContract> meteredContracts = byRoom.values().stream().flatMap(List::stream)
                .filter(c -> mode == RentBillingMode.ARREARS ? needsReadings(c)
                        : needsAdvanceReading(c, utilityMonth, previouslyBilled))
                .toList();
        boolean needsReadings = !meteredContracts.isEmpty();
        ServiceRatePlan plan = needsReadings ? ratePlan(utilityMonth) : null;
        if (plan == null && meteredContracts.stream().anyMatch(BillingService::needsUtilityRatePlan)) {
            warnings.add(new Issue(null, "Chưa có đơn giá điện nước hiệu lực, chưa tính các khoản theo chỉ số còn thiếu đơn giá"));
        }
        var readingPeriod = needsReadings ? readingPeriod(propertyId, utilityMonth) : null;
        if (mode == RentBillingMode.ADVANCE && needsReadings && readingPeriod == null) {
            warnings.add(missingReadingPeriod(utilityMonth));
        }
        for (Map.Entry<Integer, List<RentalContract>> e : byRoom.entrySet()) {
            Integer roomId = e.getKey();
            List<RentalContract> list = e.getValue();
            boolean shared = list.size() > 1;
            RentalContract utilityContract = mode == RentBillingMode.ARREARS ? list.get(list.size() - 1)
                    : list.stream().filter(c -> eligibleForAdvanceUtilities(c, utilityMonth, previouslyBilled))
                            .reduce((first, last) -> last).orElse(null);
            for (int k = 0; k < list.size(); k++) {
                RentalContract c = list.get(k);
                int days = daysInMonth(c, ym, effectiveEnd(c));
                if (days <= 0) {
                    continue;
                }
                Draft d = new Draft(c);
                d.shared = shared;
                d.primary = k == list.size() - 1;
                d.utilityPrimary = c == utilityContract;
                d.days = days;
                BigDecimal monthlyRent = pricing.rentOn(c, ym.atDay(1));
                d.add(ITEM_RENT, BigDecimal.ONE, prorateRent(monthlyRent, days, ym.lengthOfMonth()));
                if (d.utilityPrimary && needsReadings(c)) {
                    MeterReading current = readingPeriod == null ? null : reading(roomId, readingPeriod.getPeriodId());
                    if (!readingAppliesTo(current, c, mode)) {
                        warnings.add(new Issue(c.getRoom().getRoomCode(), missingReading(mode, utilityMonth)
                                + ", chưa tính tiền điện nước theo chỉ số của phòng này"));
                    } else if (current.getClosingContract() == null) {
                        addMeter(d, c.getRoom().getRoomCode(), plan, c, utilityMonth, current, warnings);
                    }
                }
                if (mode == RentBillingMode.ARREARS || !c.getStartDate().isAfter(utilityMonth.atEndOfMonth())) {
                    for (MeterReading closing : closingReadings.getOrDefault(c.getContractId(), List.of())) {
                        if (mode == RentBillingMode.ARREARS
                                || !previouslyBilled.contains(closing.getRoom().getRoomId())) {
                            addMeter(d, closing.getRoom().getRoomCode(), plan, c, utilityMonth, closing, warnings);
                        }
                    }
                }
                d.residents = 1 + (int) othersInRoom(roomId, c.getTenant().getTenantId());
                drafts.add(d);
            }
            if (shared) {
                warnings.add(new Issue(list.get(0).getRoom().getRoomCode(), "Phòng đổi khách giữa tháng (" + list.size()
                        + " hợp đồng): tiền phòng và dịch vụ tính theo số ngày của từng khách, điện nước tính cho khách "
                        + "sau cùng; chỉnh tay (thêm/sửa khoản) nếu cần chia điện nước"));
            }
        }

        // Lần 2: tính nước cố định, dịch vụ hàng tháng, phụ thu, giảm trừ, phạt trễ hạn và chi phí chung.
        for (Draft d : drafts) {
            RentalContract c = d.contract;
            addFixedWater(d, ym);
            for (PropertyServiceRate s : services) {
                addService(d, s, ym);
            }
            for (RoomCustomRate r : em.createQuery("select r from RoomCustomRate r where r.room.roomId = :x "
                    + "order by r.customRateId", RoomCustomRate.class)
                    .setParameter("x", c.getRoom().getRoomId()).getResultList()) {
                if (r.getCustomPrice().signum() > 0) {
                    d.add(ITEM_SURCHARGE + ": " + r.getRateName(), BigDecimal.ONE, r.getCustomPrice());
                } else if (r.getCustomPrice().signum() < 0) {
                    d.add(ITEM_DISCOUNT + ": " + r.getRateName(), BigDecimal.ONE, r.getCustomPrice());
                }
            }
            // So ngay tre = tu han cua hoa don con no cu nhat den hom nay, tinh truc tiep tu hoa don (khong dung
            // bang tenant_debts vi bang do chi duoc lam moi khi co nguoi mo trang Cong no / chay job).
            LocalDate oldestDue = em.createQuery("select min(i.dueDate) from Invoice i "
                    + "where i.calculatedFee.room.roomId = :room and i.tenant.tenantId = :tenant "
                    + "and i.paymentStatus in ('UNPAID', 'PARTIALLY_PAID', 'OVERDUE') "
                    + "and i.totalAmount > i.paidAmount and i.dueDate < :today", LocalDate.class)
                    .setParameter("room", c.getRoom().getRoomId())
                    .setParameter("tenant", c.getTenant().getTenantId())
                    .setParameter("today", LocalDate.now(clock)).getSingleResult();
            // M11: khong cong don. Ngay nao da bi phat o ky truoc (ky co dong phat tre han cua hop dong nay) thi khong
            // phat lai: chi dem tu ngay lap ky truoc do tro di.
            LocalDateTime lastPenaltyAt = em.createQuery("select max(i.calculatedFee.billingPeriod.creationDate) "
                            + "from FeeItemDetail i where i.calculatedFee.contract.contractId = :c "
                            + "and i.itemName = :n and i.calculatedFee.billingPeriod.monthYear < :ym", LocalDateTime.class)
                    .setParameter("c", c.getContractId()).setParameter("n", ITEM_PENALTY)
                    .setParameter("ym", ym.toString()).getSingleResult();
            LocalDate countFrom = oldestDue;
            if (oldestDue != null && lastPenaltyAt != null && lastPenaltyAt.toLocalDate().isAfter(oldestDue)) {
                countFrom = lastPenaltyAt.toLocalDate();
            }
            long overdueDays = countFrom == null ? 0 : ChronoUnit.DAYS.between(countFrom, LocalDate.now(clock));
            if (overdueDays > 0 && c.getLateFeePerDay() != null && c.getLateFeePerDay().signum() > 0) {
                d.add(ITEM_PENALTY, BigDecimal.valueOf(overdueDays), c.getLateFeePerDay());
            }
            if (d.primary) {
                addAddonFees(d, ym);
            }
        }
        Set<String> reservedPools = mode == RentBillingMode.ADVANCE ? sharedBilledInArrears(p, utilityMonth) : Set.of();
        boolean perRoom = sharedAllocation == null
                ? SharedAllocation.PER_ROOM.name().equals(p.getProperty().getSharedAllocation())
                : sharedAllocation == SharedAllocation.PER_ROOM;
        if (!reservedPools.contains(ITEM_SHARED)) {
            allocateSharedCost(ITEM_SHARED, sharedCost(propertyId, utilityMonth, SHARED_CATEGORIES),
                    drafts, d -> true, perRoom, warnings, "Chi phí điện nước và dịch vụ chung");
        }
        if (!reservedPools.contains(ITEM_ELECTRIC_POOL)) {
            allocateSharedCost(ITEM_ELECTRIC_POOL, sharedCost(propertyId, utilityMonth, List.of(CATEGORY_ELECTRIC_POOL)),
                    drafts, d -> SHARED.equals(d.contract.getElectricMode()), perRoom, warnings, "Chi phí công tơ tổng điện");
        }
        if (!reservedPools.contains(ITEM_WATER_POOL)) {
            allocateSharedCost(ITEM_WATER_POOL, sharedCost(propertyId, utilityMonth, List.of(CATEGORY_WATER_POOL)),
                    drafts, d -> SHARED.equals(d.contract.getWaterMode()), perRoom, warnings, "Chi phí công tơ tổng nước");
        }

        for (int k = drafts.size() - 1; k >= 0; k--) { // phong doi khach: khoan nhap tay ve hop dong sau cung
            Draft d = drafts.get(k);
            List<Line> kept = manual.remove(d.contract.getRoom().getRoomId());
            if (kept != null) {
                d.lines.addAll(kept);
            }
        }
        for (Map.Entry<Integer, List<Line>> lost : manual.entrySet()) {
            warnings.add(new Issue(null, "Co " + lost.getValue().size() + " khoản nhập tay của phòng không còn trong kỳ "
                    + "(hết hợp đồng trong tháng) nên bị bỏ: " + lost.getValue().stream()
                    .map(l -> l.name().substring(MANUAL.length())).toList()));
        }
        Set<Integer> draftContracts = drafts.stream().map(d -> d.contract.getContractId()).collect(Collectors.toSet());
        LocalDateTime nextMonthStart = ym.plusMonths(1).atDay(1).atStartOfDay();
        Map<Integer, List<RepairCharge>> newRepairs = draftContracts.isEmpty() ? Map.of() : repairQuery(
                "and c.contractId in :contracts and r.chargeConfirmedAt < :before order by r.requestId")
                .setParameter("contracts", draftContracts)
                .setParameter("before", nextMonthStart)
                .getResultList().stream().map(RepairCharge::from)
                .collect(Collectors.groupingBy(RepairCharge::contractId));
        Map<Integer, List<ContractCharge>> pendingCharges = draftContracts.isEmpty() ? Map.of()
                : chargeRepo.findByContractContractIdInAndStatusOrderByChargeId(draftContracts, ContractCharge.PENDING)
                        .stream().filter(c -> c.getCreatedAt().isBefore(nextMonthStart))
                        .collect(Collectors.groupingBy(c -> c.getContract().getContractId()));
        MonthlyBillingPeriod periodRef = em.getReference(MonthlyBillingPeriod.class, periodId);
        for (Draft d : drafts) {
            Integer contractId = d.contract.getContractId();
            List<FeeItemDetail> kept = retainedCharges.remove(new FeeKey(contractId, d.contract.getRoom().getRoomId()));
            List<FeeItemDetail> items = kept == null ? new ArrayList<>() : new ArrayList<>(kept);
            CalculatedMonthlyFee f;
            if (kept == null) {
                f = new CalculatedMonthlyFee();
                f.setBillingPeriod(periodRef);
                f.setRoom(d.contract.getRoom());
                f.setContract(d.contract);
                zero(f);
                f = feeRepo.save(f);
            } else {
                f = kept.get(0).getCalculatedFee();
            }
            for (Line l : d.lines) {
                FeeItemDetail i = new FeeItemDetail();
                i.setCalculatedFee(f);
                i.setItemName(l.name);
                i.setQuantity(l.quantity);
                i.setUnitPrice(l.unitPrice);
                i.setSubtotal(subtotal(l.quantity, l.unitPrice));
                i.setMeterReadingId(l.meterReadingId());
                items.add(itemRepo.save(i));
            }
            for (RepairCharge charge : newRepairs.getOrDefault(contractId, List.of())) {
                items.add(itemRepo.save(repairItem(f, charge.log())));
            }
            BigDecimal total = itemTotal(items);
            // Một hợp đồng có thể xuất hiện ở nhiều phòng trong tháng do đổi phòng.
            List<ContractCharge> charges = pendingCharges.getOrDefault(contractId, List.of());
            for (ContractCharge charge : charges) {
                if (ContractCharge.PENDING.equals(charge.getStatus())) {
                    BigDecimal signedAmount = charge.signedAmount();
                    if (signedAmount.signum() < 0 && total.add(signedAmount).signum() < 0) {
                        warnings.add(discountIssue(f, charge.getAmount()));
                        continue;
                    }
                    items.add(billContractCharge(f, charge, actorId, ip));
                    total = total.add(signedAmount);
                }
            }
            recomputeForCalculation(f, items);
        }
        // Nếu hợp đồng ra khỏi kỳ khi tính lại, giữ các dòng đã gắn nguồn của hợp đồng đó.
        for (List<FeeItemDetail> kept : retainedCharges.values()) {
            recomputeForCalculation(kept.get(0).getCalculatedFee(), kept);
        }
        audit(actorId, "CALCULATE_BILLING", "Tinh tien ky " + p.getMonthYear() + " (" + drafts.size() + " phong)", ip);
        List<CalculatedMonthlyFee> fees = feeRepo.findByPeriod(periodId);
        return new CalculationResult(toResponse(p, fees.size(), sum(fees)),
                fees.stream().map(f -> toResponse(f, false)).toList(), warnings);
    }

    // ------------------------------------------------------------------ UC74: sua 1 dong

    @Transactional
    public FeeResponse updateItem(Integer detailId, UpdateItemRequest req, Integer actorId, String ip) {
        FeeItemDetail item = itemRepo.findById(detailId)
                .orElseThrow(() -> BusinessException.notFound("Dòng chi tiết " + detailId));
        CalculatedMonthlyFee fee = item.getCalculatedFee();
        lockPeriodForChanges(fee.getBillingPeriod());
        requireDraft(fee.getBillingPeriod());
        em.refresh(item);
        requireEditableItem(item);
        if (req == null || req.quantity() == null && req.unitPrice() == null) {
            throw bad("Cần quantity hoặc unitPrice");
        }
        BigDecimal q = req.quantity() != null ? req.quantity() : item.getQuantity();
        BigDecimal u = req.unitPrice() != null ? req.unitPrice() : item.getUnitPrice();
        if (q.signum() < 0) {
            throw bad("Số lượng không được âm");
        }
        if (item.getItemName().startsWith(MANUAL)) {
            // khoan nhap tay: don gia duong = phu thu, am = giam tru (cho sua so luong / don gia, khong duoc bang 0)
            if (u.signum() == 0) {
                throw bad("Đơn giá phải khác 0 (số âm là giảm trừ)");
            }
        } else {
            boolean credit = item.getItemName().startsWith(ITEM_DISCOUNT);
            if (!credit && u.signum() < 0 || credit && u.signum() > 0) {
                throw bad(credit ? "Dòng giảm trừ phải có đơn giá âm" : "Đơn giá không được âm");
            }
        }
        item.setQuantity(q);
        item.setUnitPrice(u);
        item.setSubtotal(subtotal(q, u));
        recompute(fee, itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(fee.getCalculatedFeeId()));
        audit(actorId, "UPDATE_FEE_ITEM", "Sua dong " + item.getItemName() + " cua bang tinh " + fee.getCalculatedFeeId(),
                ip);
        return toResponse(fee, true);
    }

    // ------------------------------------------------------------------ UC75: bat thuong, duyet

    @Transactional(readOnly = true)
    public List<Anomaly> anomalies(Integer periodId) {
        period(periodId);
        List<Anomaly> out = new ArrayList<>();
        for (CalculatedMonthlyFee f : feeRepo.findByPeriod(periodId)) {
            BigDecimal avg = feeRepo.averageOfOtherPeriods(f.getRoom().getRoomId(), periodId);
            if (isAnomaly(f.getTotalCalculatedAmount(), avg)) {
                out.add(new Anomaly(f.getCalculatedFeeId(), f.getRoom().getRoomCode(),
                        f.getTotalCalculatedAmount(), avg.setScale(0, RoundingMode.HALF_UP)));
            }
        }
        return out;
    }

    @Transactional
    public PeriodResponse approve(Integer periodId, Integer actorId, String ip) {
        return approve(periodId, actorId, ip, false);
    }

    /** Chặn duyệt khi phòng cần ghi chỉ số còn thiếu dữ liệu, trừ khi người dùng đã xác nhận duyệt. */
    @Transactional
    public PeriodResponse approve(Integer periodId, Integer actorId, String ip, boolean force) {
        MonthlyBillingPeriod p = period(periodId);
        lockPeriodForChanges(p);
        requireDraft(p);
        requireMonthReached(YearMonth.parse(p.getMonthYear()), p.getRentBillingMode());
        if (billingModeForValidation(p) != p.getRentBillingMode()) {
            throw new BusinessException(HttpStatus.CONFLICT, "Cách thu tiền phòng đã đổi. Hãy Tính lại kỳ trước khi duyệt");
        }
        List<CalculatedMonthlyFee> fees = feeRepo.findByPeriod(periodId);
        if (fees.isEmpty()) {
            throw new BusinessException(HttpStatus.CONFLICT, "Kỳ chưa có bảng tính nào, hãy tính tiền trước khi duyệt");
        }
        requireNoOverlappingUtilities(p, fees);
        requireNoFeeSettledAtCheckout(p, fees);
        if (!force) {
            List<String> missing = roomsMissingReading(p, fees);
            if (!missing.isEmpty()) {
                throw new BusinessException(HttpStatus.CONFLICT, "Còn " + missing.size() + " phòng thiếu chỉ số điện nước "
                        + missing + ": chưa tính tiền điện nước theo chỉ số. Vào trang Chỉ số điện nước, "
                        + "ghi chỉ số cho các phòng này rồi quay lại bấm Tính lại và Duyệt kỳ");
            }
        }
        p.setStatus("APPROVED");
        // Ky tinh tien da duyet thi ky ghi chi so cung thang cung dong lai, de hai trang thai khong mau thuan
        var reading = meterPeriodToClose(p, fees);
        if (reading != null) {
            reading.setIsClosed(true);
        }
        audit(actorId, "APPROVE_BILLING", "Duyet ky tinh tien " + p.getMonthYear(), ip);
        return toResponse(p, fees.size(), sum(fees));
    }

    /**
     * T4: mo lai ky da duyet ve DRAFT de sua (vd hoa don phat hanh sai, da huy). Chi mo duoc khi khong con hoa don nao
     * dang hieu luc (hoa don da huy thi duoc); ky ghi chi so cung thang mo lai de sua chi so.
     */
    @Transactional
    public PeriodResponse reopen(Integer periodId, Integer actorId, String ip) {
        MonthlyBillingPeriod p = period(periodId);
        lockPeriodForChanges(p);
        if (!"APPROVED".equals(p.getStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Chỉ mở lại được kỳ đã duyệt (hiện là " + p.getStatus() + ")");
        }
        long active = em.createQuery("select count(i) from Invoice i where i.calculatedFee.billingPeriod.billingPeriodId = :p "
                + "and i.paymentStatus <> 'CANCELLED'", Long.class).setParameter("p", periodId).getSingleResult();
        if (active > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "Kỳ còn " + active
                    + " hóa đơn đang hiệu lực, hãy hủy các hóa đơn đó trước khi mở lại kỳ");
        }
        p.setStatus("DRAFT");
        List<CalculatedMonthlyFee> fees = feeRepo.findByPeriod(periodId);
        var reading = meterPeriodToClose(p, fees);
        if (reading != null) {
            reading.setIsClosed(false);
        }
        audit(actorId, "REOPEN_BILLING", "Mo lai ky tinh tien " + p.getMonthYear(), ip);
        return toResponse(p, fees.size(), sum(fees));
    }

    private com.group7.minihouse.shared.entity.UtilityReadingPeriod meterPeriodToClose(
            MonthlyBillingPeriod period, List<CalculatedMonthlyFee> fees) {
        var mode = period.getRentBillingMode();
        var month = mode.utilityMonth(YearMonth.parse(period.getMonthYear()));
        if (mode == RentBillingMode.ADVANCE && fees.stream().noneMatch(f ->
                itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(f.getCalculatedFeeId()).stream()
                        .anyMatch(i -> i.getMeterReadingId() != null
                                || (METER_ITEMS.contains(i.getItemName()) && i.getSubtotal().signum() != 0)))) {
            return null;
        }
        // Một kỳ trả sau đã duyệt có thể đang dùng cùng kỳ chỉ số ở ranh giới đổi cách thu.
        if (mode == RentBillingMode.ADVANCE && "DRAFT".equals(period.getStatus())
                && !roomsBilledInArrears(period, mode, month).isEmpty()) {
            return null;
        }
        return readingPeriod(period.getProperty().getPropertyId(), month);
    }

    /** Bảng tính lập trước khi khách trả phòng vẫn còn dòng của hợp đồng đã tất toán tháng cuối: phải Tính lại. */
    private void requireNoFeeSettledAtCheckout(MonthlyBillingPeriod p, List<CalculatedMonthlyFee> fees) {
        if (p.getRentBillingMode() != RentBillingMode.ARREARS || fees.isEmpty()) {
            return;
        }
        YearMonth ym = YearMonth.parse(p.getMonthYear());
        List<String> rooms = em.createQuery("select distinct f.room.roomCode from CalculatedMonthlyFee f, DepositRefundVoucher v "
                        + "where f.billingPeriod.billingPeriodId = :p and v.checkout.contract = f.contract "
                        + "and v.status = 'REFUNDED' and v.utilityToDate between :first and :last", String.class)
                .setParameter("p", p.getBillingPeriodId()).setParameter("first", ym.atDay(1))
                .setParameter("last", ym.atEndOfMonth()).getResultList();
        if (!rooms.isEmpty()) {
            throw new BusinessException(HttpStatus.CONFLICT, "Phòng " + String.join(", ", rooms) + " đã tất toán tháng cuối "
                    + "khi trả phòng (trừ vào cọc). Hãy bấm Tính lại để bỏ phòng đó khỏi kỳ rồi mới Duyệt kỳ");
        }
    }

    private List<String> roomsMissingReading(MonthlyBillingPeriod p, List<CalculatedMonthlyFee> fees) {
        var mode = p.getRentBillingMode();
        var month = mode.utilityMonth(YearMonth.parse(p.getMonthYear()));
        var readingPeriod = readingPeriod(p.getProperty().getPropertyId(), month);
        var previouslyBilled = roomsBilledInArrears(p, mode, month);
        Set<String> missing = new java.util.TreeSet<>();
        for (CalculatedMonthlyFee f : fees) {
            RentalContract contract = f.getContract();
            if (f.getRoom() == null || (contract != null && !needsReadings(contract))
                    || (mode == RentBillingMode.ADVANCE && !needsAdvanceReading(contract, month, previouslyBilled))) {
                continue;
            }
            if (readingPeriod == null || !readingAppliesTo(
                    reading(f.getRoom().getRoomId(), readingPeriod.getPeriodId()), f.getContract(), mode)) {
                missing.add(f.getRoom().getRoomCode());
            }
        }
        return new ArrayList<>(missing);
    }

    // ------------------------------------------------------------------ them / xoa khoan trong bang tinh (ky DRAFT)

    @Transactional
    public Optional<Integer> addRepairCharge(Integer requestId, Integer actorId) {
        MaintenanceRequest request = em.find(MaintenanceRequest.class, requestId);
        if (request == null || !"TENANT".equals(request.getChargeTo()) || request.getChargeConfirmedAt() == null) {
            return Optional.empty();
        }
        Property property = request.getRoom().getProperty();
        em.lock(property, LockModeType.PESSIMISTIC_WRITE);
        if (itemRepo.existsBySourceRequestId(requestId)) {
            return Optional.empty();
        }
        RepairCharge charge = repairQuery("and r.requestId = :request")
                .setParameter("request", requestId).getResultList().stream().findFirst().map(RepairCharge::from)
                .orElse(null);
        if (charge == null) {
            return Optional.empty();
        }
        List<CalculatedMonthlyFee> fees = em.createQuery("""
                select f from CalculatedMonthlyFee f join fetch f.billingPeriod p
                where f.contract.contractId = :contract and f.room = :room
                and p.property.propertyId = :property and p.status = 'DRAFT' and p.monthYear >= :month
                and not exists (select i.invoiceId from Invoice i where i.calculatedFee.billingPeriod = p)
                order by p.monthYear, f.calculatedFeeId
                """, CalculatedMonthlyFee.class)
                .setParameter("contract", charge.contractId()).setParameter("room", request.getRoom())
                .setParameter("property", property.getPropertyId())
                .setParameter("month", YearMonth.from(request.getChargeConfirmedAt()).toString())
                .getResultList();
        for (CalculatedMonthlyFee fee : fees) {
            MonthlyBillingPeriod period = fee.getBillingPeriod();
            em.refresh(period, LockModeType.PESSIMISTIC_WRITE);
            if (!"DRAFT".equals(period.getStatus()) || hasInvoicesInPeriod(period.getBillingPeriodId())) {
                continue;
            }
            FeeItemDetail item = itemRepo.saveAndFlush(repairItem(fee, charge.log()));
            recompute(fee, itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(fee.getCalculatedFeeId()));
            audit(actorId, "ADD_REPAIR_CHARGE", "Thêm phí sửa chữa yêu cầu #" + requestId, null);
            return Optional.of(item.getDetailId());
        }
        return Optional.empty();
    }

    /** Gọi sau khi khóa khu trọ trong giao dịch ghi khoản phát sinh. */
    public void addContractCharge(ContractCharge charge, Integer actorId, String ip) {
        if (!ContractCharge.PENDING.equals(charge.getStatus())) {
            return;
        }
        String month = YearMonth.from(charge.getCreatedAt()).toString();
        List<CalculatedMonthlyFee> fees = em.createQuery("""
                select f from CalculatedMonthlyFee f join fetch f.billingPeriod p
                where f.contract = :contract and f.room = :room
                and p.property = :property and p.status = 'DRAFT' and p.monthYear >= :month
                and not exists (select i.invoiceId from Invoice i where i.calculatedFee.billingPeriod = p)
                order by p.monthYear, f.calculatedFeeId
                """, CalculatedMonthlyFee.class)
                .setParameter("contract", charge.getContract())
                .setParameter("room", charge.getContract().getRoom())
                .setParameter("property", charge.getContract().getRoom().getProperty())
                .setParameter("month", month)
                .getResultList();
        for (CalculatedMonthlyFee fee : fees) {
            MonthlyBillingPeriod period = fee.getBillingPeriod();
            em.refresh(period, LockModeType.PESSIMISTIC_WRITE);
            if (!"DRAFT".equals(period.getStatus()) || period.getMonthYear().compareTo(month) < 0
                    || hasInvoicesInPeriod(period.getBillingPeriodId())) {
                continue;
            }
            List<FeeItemDetail> items = new ArrayList<>(
                    itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(fee.getCalculatedFeeId()));
            BigDecimal signedAmount = charge.signedAmount();
            if (signedAmount.signum() < 0 && itemTotal(items).add(signedAmount).signum() < 0) {
                throw new ExcessContractDiscount(period.getMonthYear());
            }
            items.add(billContractCharge(fee, charge, actorId, ip));
            recompute(fee, items);
            return;
        }
    }

    /** Gọi trong giao dịch hủy đã khóa hợp đồng và khu trọ hiện tại. */
    public void removeContractCharge(ContractCharge charge) {
        FeeItemDetail item = itemRepo.findBySourceChargeId(charge.getChargeId())
                .orElseThrow(() -> new BusinessException(HttpStatus.CONFLICT,
                        "Khoản phát sinh đã tất toán hoặc không còn dòng trong bảng tính"));
        CalculatedMonthlyFee fee = item.getCalculatedFee();
        MonthlyBillingPeriod period = fee.getBillingPeriod();
        // Dòng có thể thuộc khu trọ cũ nếu hợp đồng đã chuyển phòng.
        lockPeriodForChanges(period);
        if (!"DRAFT".equals(period.getStatus()) || hasInvoicesInPeriod(period.getBillingPeriodId())) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "Khoản đã nằm trong kỳ đã duyệt/đã phát hành, hãy dùng Điều chỉnh tổng tiền của hóa đơn");
        }
        Integer feeId = fee.getCalculatedFeeId();
        List<FeeItemDetail> remaining = itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(feeId).stream()
                .filter(i -> !charge.getChargeId().equals(i.getSourceChargeId())).toList();
        if (itemTotal(remaining).signum() < 0 && item.getSubtotal().signum() > 0) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "Hủy khoản này sẽ làm âm tổng tiền của phòng trong kỳ " + period.getMonthYear() + ". Hãy kiểm tra các dòng giảm trừ");
        }
        itemRepo.delete(item);
        itemRepo.flush();
        recompute(fee, remaining);
    }

    static final class ExcessContractDiscount extends BusinessException {
        ExcessContractDiscount(String month) {
            super(HttpStatus.CONFLICT, "Giảm trừ vượt tổng tiền của phòng trong kỳ " + month
                    + ". Khoản đã được ghi và đang chờ tính tiền.");
        }
    }

    private static BigDecimal itemTotal(List<FeeItemDetail> items) {
        return items.stream().map(FeeItemDetail::getSubtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static Issue discountIssue(CalculatedMonthlyFee fee, BigDecimal amount) {
        return new Issue(fee.getRoom().getRoomCode(), "Giảm trừ " + amount.stripTrailingZeros().toPlainString()
                + " đồng vượt tổng tiền của phòng, khoản vẫn chờ tính tiền");
    }

    private static void recomputeForCalculation(CalculatedMonthlyFee fee, List<FeeItemDetail> items) {
        recompute(fee, items);
        if (fee.getTotalCalculatedAmount().signum() < 0) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "Tổng bảng tính của phòng " + fee.getRoom().getRoomCode() + " bị âm. Hãy kiểm tra các dòng giảm trừ");
        }
    }

    private FeeItemDetail billContractCharge(CalculatedMonthlyFee fee, ContractCharge charge, Integer actorId, String ip) {
        FeeItemDetail item = new FeeItemDetail();
        item.setCalculatedFee(fee);
        item.setItemName(ITEM_CONTRACT_CHARGE + charge.getDescription());
        item.setQuantity(BigDecimal.ONE);
        item.setUnitPrice(charge.signedAmount());
        item.setSubtotal(subtotal(BigDecimal.ONE, item.getUnitPrice()));
        item.setSourceChargeId(charge.getChargeId());
        FeeItemDetail saved = itemRepo.save(item);
        charge.setStatus(ContractCharge.BILLED);
        audit(actorId, "BILL_CONTRACT_CHARGE", "Đưa khoản #" + charge.getChargeId()
                + " vào bảng tính #" + fee.getCalculatedFeeId(), ip);
        return saved;
    }

    /** Khoản đã có dòng hóa đơn, hoặc còn thu được ở kỳ tính tiền sau / lúc quyết toán. */
    @Transactional(readOnly = true)
    public boolean willBeCharged(Integer requestId) {
        return itemRepo.existsBySourceRequestId(requestId)
                || !repairQuery("and r.requestId = :request").setParameter("request", requestId).getResultList().isEmpty();
    }

    private boolean hasInvoicesInPeriod(Integer periodId) {
        return em.createQuery("select count(i) from Invoice i "
                        + "where i.calculatedFee.billingPeriod.billingPeriodId = :p", Long.class)
                .setParameter("p", periodId).getSingleResult() > 0;
    }

    @Transactional(readOnly = true)
    public BigDecimal unbilledRepairTotal(Integer contractId) {
        return unbilledRepairs(contractId).stream().map(RepairCharge::log).map(MaintenanceLog::getRepairCost)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Gọi trong giao dịch hoàn cọc sau khi đã khóa khu trọ và tính khoản khấu trừ. */
    @Transactional
    public void settleUnbilledRepairs(Integer contractId) {
        for (RepairCharge charge : unbilledRepairs(contractId)) {
            ContractAdjustment adjustment = new ContractAdjustment();
            adjustment.setContract(em.getReference(RentalContract.class, contractId));
            adjustment.setAdjustmentType(REPAIR_SETTLED);
            adjustment.setOldValue(charge.log().getRequest().getRequestId().toString());
            adjustment.setNewValue(charge.log().getRepairCost().toPlainString());
            adjustment.setAdjustedAt(LocalDateTime.now(clock));
            em.persist(adjustment);
        }
    }

    @Transactional(readOnly = true)
    public BigDecimal settledRepairTotal(Integer contractId) {
        return em.createQuery("select a.newValue from ContractAdjustment a "
                        + "where a.contract.contractId = :contract and a.adjustmentType = :type", String.class)
                .setParameter("contract", contractId).setParameter("type", REPAIR_SETTLED)
                .getResultList().stream().map(BigDecimal::new).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private List<RepairCharge> unbilledRepairs(Integer contractId) {
        return repairQuery("and c.contractId = :contract order by r.requestId")
                .setParameter("contract", contractId).getResultList().stream().map(RepairCharge::from).toList();
    }

    private TypedQuery<Object[]> repairQuery(String condition) {
        return em.createQuery(UNBILLED_REPAIRS + condition, Object[].class)
                .setParameter("statuses", LIVE_AT_MONTH).setParameter("settledType", REPAIR_SETTLED);
    }

    private static FeeItemDetail repairItem(CalculatedMonthlyFee fee, MaintenanceLog log) {
        MaintenanceRequest request = log.getRequest();
        String description = request.getDescription().strip().replaceAll("\\s+", " ");
        if (description.length() > 90) {
            int end = Character.isHighSurrogate(description.charAt(89)) ? 89 : 90;
            description = description.substring(0, end).stripTrailing();
        }
        FeeItemDetail item = new FeeItemDetail();
        item.setCalculatedFee(fee);
        item.setItemName(ITEM_REPAIR + description);
        item.setQuantity(BigDecimal.ONE);
        item.setUnitPrice(log.getRepairCost());
        item.setSubtotal(subtotal(BigDecimal.ONE, log.getRepairCost()));
        item.setSourceRequestId(request.getRequestId());
        return item;
    }

    private record RepairCharge(MaintenanceLog log, Integer contractId) {
        private static RepairCharge from(Object[] row) {
            return new RepairCharge((MaintenanceLog) row[0], (Integer) row[1]);
        }
    }

    /** Them 1 khoan tay vao phong. Khoan nay duoc giu lai khi tinh lai ky. */
    @Transactional
    public FeeResponse addItem(Integer feeId, AddItemRequest req, Integer actorId, String ip) {
        CalculatedMonthlyFee fee = fee(feeId);
        lockPeriodForChanges(fee.getBillingPeriod());
        requireDraft(fee.getBillingPeriod());
        em.refresh(fee);
        if (req == null || req.itemName() == null || req.itemName().isBlank()) {
            throw bad("Cần tên khoản");
        }
        String name = req.itemName().trim();
        if (name.length() > 90) {
            throw bad("Tên khoản tối đa 90 ký tự");
        }
        if (req.quantity() == null || req.quantity().signum() <= 0) {
            throw bad("Số lượng phải lớn hơn 0");
        }
        if (req.unitPrice() == null || req.unitPrice().signum() == 0) {
            throw bad("Đơn giá phải khác 0 (số âm là giảm trừ)");
        }
        FeeItemDetail i = new FeeItemDetail();
        i.setCalculatedFee(fee);
        i.setItemName(MANUAL + name);
        i.setQuantity(req.quantity());
        i.setUnitPrice(req.unitPrice());
        i.setSubtotal(subtotal(req.quantity(), req.unitPrice()));
        itemRepo.saveAndFlush(i);
        recompute(fee, itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(feeId));
        audit(actorId, "ADD_FEE_ITEM", "Them khoan '" + name + "' vao bang tinh " + feeId, ip);
        return toResponse(fee, true);
    }

    /** Xoa 1 dong (ke ca dong tu tinh; tinh lai ky thi dong tu tinh se hien lai). */
    @Transactional
    public FeeResponse deleteItem(Integer detailId, Integer actorId, String ip) {
        FeeItemDetail item = itemRepo.findById(detailId).orElseThrow(() -> BusinessException.notFound("Dòng chi tiết " + detailId));
        CalculatedMonthlyFee fee = item.getCalculatedFee();
        lockPeriodForChanges(fee.getBillingPeriod());
        requireDraft(fee.getBillingPeriod());
        em.refresh(item);
        requireEditableItem(item);
        String name = item.getItemName();
        itemRepo.delete(item);
        itemRepo.flush();
        recompute(fee, itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(fee.getCalculatedFeeId()));
        audit(actorId, "DELETE_FEE_ITEM", "Xoa dong '" + name + "' cua bang tinh " + fee.getCalculatedFeeId(), ip);
        return toResponse(fee, true);
    }

    private static void requireEditableItem(FeeItemDetail item) {
        if (item.getSourceChargeId() != null) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "Khoản phát sinh đã vào bảng tính. Không thể sửa hoặc xóa dòng gắn với hợp đồng");
        }
    }

    // ------------------------------------------------------------------ xem truoc anh huong cua dich vu

    @Transactional(readOnly = true)
    public ServicePreview servicePreview(String chargeType, BigDecimal unitPrice) {
        if (chargeType == null || unitPrice == null || unitPrice.signum() < 0) {
            throw bad("Cần chargeType và unitPrice");
        }
        List<RentalContract> live = em.createQuery("select c from RentalContract c where c.status in ('ACTIVE', 'EXPIRING_SOON')",
                RentalContract.class).getResultList();
        long rooms = live.stream().map(c -> c.getRoom().getRoomId()).distinct().count();
        long units;
        switch (chargeType) {
            case "FIXED_ROOM" -> units = rooms;
            case "PER_PERSON" -> units = live.stream().mapToLong(c -> 1 + othersInRoom(c.getRoom().getRoomId(), c.getTenant().getTenantId())).sum();
            case "PER_VEHICLE" -> units = live.stream().map(c -> c.getTenant().getTenantId()).distinct().mapToLong(t ->
                    em.createQuery("select count(v) from TenantVehicle v where v.tenant.tenantId = :x and v.isActive = true", Long.class)
                            .setParameter("x", t).getSingleResult()).sum();
            default -> throw bad("chargeType không hỗ trợ tính tự động: " + chargeType);
        }
        return new ServicePreview(rooms, units, unitPrice.multiply(BigDecimal.valueOf(units)));
    }

    /** So nguoi o cung da khai trong phong (khong tinh nguoi dung ten hop dong, nguoi do luon la 1 nguoi). */
    private long othersInRoom(Integer roomId, Integer contractTenantId) {
        return em.createQuery("select count(r) from RoomResident r where r.room.roomId = :room and r.isActive = true "
                + "and (r.tenant is null or r.tenant.tenantId <> :tenant)", Long.class)
                .setParameter("room", roomId).setParameter("tenant", contractTenantId).getSingleResult();
    }

    // ------------------------------------------------------------------ cong thuc thuan (de test)

    /** Tien thuc te = gia * so ngay o / so ngay trong thang, lam tron den dong; du thang thi giu nguyen gia. */
    static BigDecimal prorateRent(BigDecimal monthlyRent, int days, int daysInMonth) {
        if (days >= daysInMonth) {
            return monthlyRent;
        }
        return monthlyRent.multiply(BigDecimal.valueOf(days))
                .divide(BigDecimal.valueOf(daysInMonth), 0, RoundingMode.HALF_UP);
    }

    /** Một khoản của tháng cuối khi tất toán ngay lúc trả phòng (thu sau, tháng cuối chưa có hóa đơn). */
    public record FinalMonthLine(String name, BigDecimal amount) {}

    /**
     * Các khoản KHÔNG theo công tơ của tháng cuối, tính như kỳ tính tiền sẽ tính cho hợp đồng này: tiền phòng theo số
     * ngày ở đến lastDay, nước cố định, dịch vụ, phụ thu/giảm trừ của phòng, phụ phí thiết bị. Điện nước theo công tơ
     * do CheckoutService tính từ chỉ số cuối.
     */
    @Transactional(readOnly = true)
    public List<FinalMonthLine> finalMonthFixedCharges(RentalContract c, YearMonth ym, LocalDate lastDay) {
        Draft d = new Draft(c);
        d.days = Math.max(0, daysInMonth(c, ym, lastDay));
        if (d.days == 0) {
            return List.of();
        }
        d.residents = 1 + (int) othersInRoom(c.getRoom().getRoomId(), c.getTenant().getTenantId());
        d.add(ITEM_RENT + " " + d.days + " ngày", BigDecimal.ONE, rentThrough(c, ym, lastDay));
        addFixedWater(d, ym);
        for (PropertyServiceRate s : em.createQuery("select s from PropertyServiceRate s where s.property.propertyId = :p "
                + "and s.isActive = true order by s.rateId", PropertyServiceRate.class)
                .setParameter("p", c.getRoom().getProperty().getPropertyId()).getResultList()) {
            addService(d, s, ym);
        }
        for (RoomCustomRate r : em.createQuery("select r from RoomCustomRate r where r.room.roomId = :x "
                + "order by r.customRateId", RoomCustomRate.class)
                .setParameter("x", c.getRoom().getRoomId()).getResultList()) {
            if (r.getCustomPrice().signum() != 0) {
                d.add((r.getCustomPrice().signum() > 0 ? ITEM_SURCHARGE : ITEM_DISCOUNT) + ": " + r.getRateName(),
                        BigDecimal.ONE, r.getCustomPrice());
            }
        }
        addAddonFees(d, ym);
        return d.lines.stream().map(l -> new FinalMonthLine(l.name(), l.quantity().multiply(l.unitPrice())
                .setScale(0, RoundingMode.HALF_UP))).filter(l -> l.amount().signum() != 0).toList();
    }

    public BigDecimal rentThrough(RentalContract contract, YearMonth month, LocalDate lastDay) {
        int days = Math.max(0, daysInMonth(contract, month, lastDay));
        return prorateRent(pricing.rentOn(contract, month.atDay(1)), days, month.lengthOfMonth());
    }

    /** Mốc điện nước đã đi vào hóa đơn còn hiệu lực của chính hợp đồng và phòng này. */
    public MeterReading billedRoomMeter(RentalContract contract, YearMonth month) {
        List<MeterReading> linked = em.createQuery("""
                select m from MeterReading m, FeeItemDetail d, Invoice i
                where d.meterReadingId = m.readingId and i.calculatedFee = d.calculatedFee
                  and d.calculatedFee.contract = :contract and m.room = :room and m.closingContract is null
                  and i.paymentStatus <> 'CANCELLED' and d.itemName = :electric
                  and m.period.startDate between :first and :last
                order by m.period.startDate desc, m.readingId desc
                """, MeterReading.class).setParameter("contract", contract).setParameter("room", contract.getRoom())
                .setParameter("electric", ITEM_ELECTRIC).setParameter("first", month.atDay(1))
                .setParameter("last", month.atEndOfMonth()).setMaxResults(1).getResultList();
        if (!linked.isEmpty()) return linked.get(0);

        // Khi vừa đổi từ trả sau, bảng tính cũ chưa lưu readingId. Chỉ dùng mốc có cặp số lượng khớp phiếu đã phát hành.
        List<MeterReading> legacy = em.createQuery("""
                select m from MeterReading m, Invoice i
                where m.room = :room and m.closingContract is null and m.period.isClosed = true
                  and m.period.startDate between :first and :last
                  and i.calculatedFee.contract = :contract and i.calculatedFee.room = m.room
                  and i.calculatedFee.billingPeriod.monthYear = :month
                  and i.calculatedFee.billingPeriod.rentBillingMode = :arrears
                  and i.paymentStatus <> 'CANCELLED'
                  and exists (select e.detailId from FeeItemDetail e where e.calculatedFee = i.calculatedFee
                      and e.itemName = :electric and e.quantity = m.usedElectric)
                  and exists (select w.detailId from FeeItemDetail w where w.calculatedFee = i.calculatedFee
                      and w.itemName = :water and w.quantity = m.usedWater)
                order by m.period.startDate desc, m.readingId desc
                """, MeterReading.class).setParameter("contract", contract).setParameter("room", contract.getRoom())
                .setParameter("electric", ITEM_ELECTRIC).setParameter("water", ITEM_WATER)
                .setParameter("first", month.atDay(1)).setParameter("last", month.atEndOfMonth())
                .setParameter("month", month.toString()).setParameter("arrears", RentBillingMode.ARREARS)
                .setMaxResults(1).getResultList();
        return legacy.isEmpty() ? null : legacy.get(0);
    }

    public boolean hasLaterInvoice(RentalContract contract, YearMonth month) {
        return !em.createQuery("""
                select i.invoiceId from Invoice i where i.calculatedFee.contract = :contract
                  and i.calculatedFee.billingPeriod.monthYear > :month and i.paymentStatus <> 'CANCELLED'
                """, Integer.class).setParameter("contract", contract).setParameter("month", month.toString())
                .setMaxResults(1).getResultList().isEmpty();
    }

    /** Khoản đã gắn vào bảng tính nhưng chưa có hóa đơn hiệu lực vẫn thuộc tất toán trả trước. */
    @Transactional(readOnly = true)
    public List<FeeItemDetail> chargesWithoutInvoice(Integer contractId) {
        return em.createQuery("""
                select d from FeeItemDetail d where d.calculatedFee.contract.contractId = :contract
                  and (d.sourceRequestId is not null or d.sourceChargeId is not null)
                  and not exists (select i.invoiceId from Invoice i where i.calculatedFee = d.calculatedFee
                      and i.paymentStatus <> 'CANCELLED')
                order by d.detailId
                """, FeeItemDetail.class).setParameter("contract", contractId).getResultList();
    }

    @Transactional
    public void settleChargesWithoutInvoice(Integer contractId) {
        Set<CalculatedMonthlyFee> fees = new HashSet<>();
        for (FeeItemDetail item : chargesWithoutInvoice(contractId)) {
            var fee = item.getCalculatedFee();
            var adjustment = new ContractAdjustment();
            adjustment.setContract(fee.getContract());
            boolean repair = item.getSourceRequestId() != null;
            adjustment.setAdjustmentType(repair ? REPAIR_SETTLED : ContractChargeService.CHARGE_SETTLED);
            adjustment.setOldValue((repair ? item.getSourceRequestId() : item.getSourceChargeId()).toString());
            adjustment.setNewValue(item.getSubtotal().toPlainString());
            adjustment.setAdjustedAt(LocalDateTime.now(clock));
            em.persist(adjustment);
            if (count("select count(i) from Invoice i where i.calculatedFee.calculatedFeeId = :id",
                    fee.getCalculatedFeeId()) == 0) {
                itemRepo.delete(item);
                fees.add(fee);
            }
        }
        itemRepo.flush();
        for (var fee : fees) {
            recompute(fee, itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(fee.getCalculatedFeeId()));
        }
    }

    static boolean isAnomaly(BigDecimal total, BigDecimal average) {
        return average != null && average.signum() > 0 && total.compareTo(average.multiply(ANOMALY_RATIO)) > 0;
    }

    static BigDecimal subtotal(BigDecimal quantity, BigDecimal unitPrice) {
        return quantity.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
    }

    /** Tinh lai cac cot thanh phan va tong tu danh sach dong chi tiet (nguon su that). */
    static void recompute(CalculatedMonthlyFee f, List<FeeItemDetail> items) {
        BigDecimal rent = BigDecimal.ZERO;
        BigDecimal electric = BigDecimal.ZERO;
        BigDecimal water = BigDecimal.ZERO;
        BigDecimal service = BigDecimal.ZERO;
        BigDecimal surcharge = BigDecimal.ZERO;
        BigDecimal discount = BigDecimal.ZERO;
        BigDecimal penalty = BigDecimal.ZERO;
        for (FeeItemDetail i : items) {
            String n = i.getItemName();
            BigDecimal s = i.getSubtotal();
            if (i.getSourceRequestId() != null || n.startsWith(ITEM_SURCHARGE)) {
                surcharge = surcharge.add(s);
            } else if (i.getSourceChargeId() != null || n.startsWith(MANUAL)) {
                if (s.signum() >= 0) {
                    surcharge = surcharge.add(s);
                } else {
                    discount = discount.add(s.negate());
                }
            } else if (n.equals(ITEM_RENT)) {
                rent = rent.add(s);
            } else if (n.equals(ITEM_ELECTRIC) || n.equals(ITEM_ELECTRIC_POOL)) {
                electric = electric.add(s);
            } else if (n.equals(ITEM_WATER) || n.equals(ITEM_WATER_FIXED) || n.equals(ITEM_WATER_POOL)) {
                water = water.add(s);
            } else if (n.startsWith(ITEM_DISCOUNT)) {
                discount = discount.add(s.negate());
            } else if (n.equals(ITEM_PENALTY)) {
                penalty = penalty.add(s);
            } else {
                service = service.add(s);
            }
        }
        f.setRentAmount(rent);
        f.setElectricAmount(electric);
        f.setWaterAmount(water);
        f.setServiceAmount(service);
        f.setSurchargeAmount(surcharge);
        f.setDiscountAmount(discount);
        f.setLatePenaltyAmount(penalty);
        f.setTotalCalculatedAmount(rent.add(electric).add(water).add(service).add(surcharge).subtract(discount)
                .add(penalty));
    }

    // ------------------------------------------------------------------ noi bo

    private Map<Integer, List<MeterReading>> transferClosingReadings(Set<Integer> contractIds, YearMonth month) {
        if (contractIds.isEmpty()) {
            return Map.of();
        }
        return em.createQuery("select m from MeterReading m join fetch m.room "
                        + "where m.closingContract.contractId in :contracts "
                        + "and m.period.startDate between :first and :last order by m.readingId", MeterReading.class)
                .setParameter("contracts", contractIds)
                .setParameter("first", month.atDay(1))
                .setParameter("last", month.atEndOfMonth())
                .getResultList().stream().collect(java.util.stream.Collectors.groupingBy(
                        m -> m.getClosingContract().getContractId()));
    }

    private void addMeter(Draft d, String room, ServiceRatePlan plan, RentalContract c, YearMonth utilityMonth,
                          MeterReading m, List<Issue> warnings) {
        if (!needsReadings(c)) {
            return;
        }
        if (!Boolean.TRUE.equals(m.getIsVerified())) {
            warnings.add(new Issue(room, "Chỉ số điện nước chưa xác nhận"));
        }
        // Giá ghi trong hợp đồng (hoặc phụ lục đã ký) được ưu tiên, không có thì dùng bảng giá của khu.
        BigDecimal electric = BY_METER.equals(c.getElectricMode())
                ? pricing.electricOn(c, utilityMonth.atDay(1), plan == null ? null : plan.getElectricUnitPrice()) : null;
        BigDecimal water = BY_METER.equals(c.getWaterMode())
                ? pricing.waterOn(c, utilityMonth.atDay(1), plan == null ? null : plan.getWaterUnitPrice()) : null;
        if (electric != null) {
            d.lines.add(new Line(ITEM_ELECTRIC, BigDecimal.valueOf(m.getUsedElectric()), electric, m.getReadingId()));
        }
        if (water != null) {
            d.lines.add(new Line(ITEM_WATER, BigDecimal.valueOf(m.getUsedWater()), water, m.getReadingId()));
        }
    }

    private void addFixedWater(Draft d, YearMonth ym) {
        String waterMode = d.contract.getWaterMode();
        if (FIXED_ROOM.equals(waterMode) || PER_PERSON.equals(waterMode)) {
            BigDecimal unit = d.contract.getWaterFixedPrice();
            d.add(ITEM_WATER_FIXED, BigDecimal.valueOf(PER_PERSON.equals(waterMode) ? d.residents : 1),
                    d.shared ? prorateRent(unit, d.days, ym.lengthOfMonth()) : unit);
        }
    }

    private void addService(Draft d, PropertyServiceRate s, YearMonth ym) {
        // phong doi khach: moi khach chi chiu dich vu theo so ngay o cua minh, khong tinh du thang cho ca hai
        BigDecimal unit = d.shared ? prorateRent(s.getUnitPrice(), d.days, ym.lengthOfMonth()) : s.getUnitPrice();
        switch (s.getChargeType()) {
            case "FIXED_ROOM" -> d.add(s.getServiceName(), BigDecimal.ONE, unit);
            case "PER_PERSON" -> d.add(s.getServiceName(), BigDecimal.valueOf(d.residents), unit);
            case "PER_VEHICLE" -> {
                long vehicles = em.createQuery("select count(v) from TenantVehicle v where v.tenant.tenantId = :x "
                        + "and v.isActive = true", Long.class)
                        .setParameter("x", d.contract.getTenant().getTenantId()).getSingleResult();
                if (vehicles > 0) {
                    d.add(s.getServiceName(), BigDecimal.valueOf(vehicles), unit);
                }
            }
            default -> { /* PER_METER_UNIT: chua ap dung tu dong, nhap tay o UC74 neu can */ }
        }
    }

    /**
     * M7: phu phi thiet bi (room_addon_fees do viet tao khi lap dat) vao hoa don thang. Phi dang chay trong thang
     * (da bat dau, chua ket thuc), chu ky N thang thi chi thu vao cac thang cach thang bat dau boi so cua N.
     */
    private void addAddonFees(Draft d, YearMonth ym) {
        List<com.group7.minihouse.shared.entity.RoomAddonFee> fees = em.createQuery(
                "select f from RoomAddonFee f where f.room.roomId = :r and f.startDate <= :last "
                        + "and ((f.endDate is null and f.isActive = true) or f.endDate >= :first) order by f.addonFeeId",
                com.group7.minihouse.shared.entity.RoomAddonFee.class)
                .setParameter("r", d.contract.getRoom().getRoomId())
                .setParameter("first", ym.atDay(1)).setParameter("last", ym.atEndOfMonth()).getResultList();
        for (var f : fees) {
            int cycle = f.getBillingCycleMonths() == null || f.getBillingCycleMonths() < 1 ? 1 : f.getBillingCycleMonths();
            long monthsSinceStart = ChronoUnit.MONTHS.between(YearMonth.from(f.getStartDate()), ym);
            if (monthsSinceStart % cycle == 0 && f.getAmount() != null && f.getAmount().signum() > 0) {
                String name = ITEM_ADDON + f.getFeeName();
                d.add(name.length() > 100 ? name.substring(0, 100) : name, BigDecimal.ONE, f.getAmount());
            }
        }
    }

    private BigDecimal sharedCost(Integer propertyId, YearMonth ym, List<String> categories) {
        BigDecimal v = em.createQuery("select coalesce(sum(e.amount), 0) from OperatingExpense e "
                + "where e.property.propertyId = :p and e.expenseCategory in :categories "
                + "and e.expenseDate between :from and :to", BigDecimal.class)
                .setParameter("p", propertyId).setParameter("categories", categories)
                .setParameter("from", ym.atDay(1)).setParameter("to", ym.atEndOfMonth()).getSingleResult();
        return v == null ? BigDecimal.ZERO : v;
    }

    private static void allocateSharedCost(String item, BigDecimal total, List<Draft> drafts,
                                           Predicate<Draft> eligible, boolean perRoom, List<Issue> warnings,
                                           String expenseName) {
        if (total.signum() <= 0) {
            return;
        }
        var recipients = drafts.stream().filter(d -> d.utilityPrimary).filter(eligible).toList();
        int totalWeight = recipients.stream().mapToInt(d -> perRoom ? 1 : d.residents).sum();
        if (totalWeight == 0) {
            warnings.add(new Issue(null, expenseName + " chưa phân bổ cho phòng nào ("
                    + total.stripTrailingZeros().toPlainString() + " đ)"));
            return;
        }
        // Giữ cách làm tròn đến đồng của quỹ cũ. Quỹ công tơ tổng giữ phần lẻ nếu chi phí có lẻ.
        int scale = !ITEM_SHARED.equals(item) && total.stripTrailingZeros().scale() > 0 ? 2 : 0;
        int allocatedWeight = 0;
        BigDecimal allocatedCost = BigDecimal.ZERO;
        for (Draft d : recipients) {
            allocatedWeight += perRoom ? 1 : d.residents;
            BigDecimal cumulativeCost = total.multiply(BigDecimal.valueOf(allocatedWeight))
                    .divide(BigDecimal.valueOf(totalWeight), scale, RoundingMode.HALF_UP);
            d.add(item, BigDecimal.ONE, cumulativeCost.subtract(allocatedCost));
            allocatedCost = cumulativeCost;
        }
    }

    /**
     * Hop dong chong len thang ym cua khu tro; thu tu theo ma phong. Hop dong het han ma khach con o (chua
     * TERMINATED) van duoc tinh (F3); hop dong lap do chua nhan phong (M10) thi chua tinh.
     */
    private List<RentalContract> eligibleContracts(MonthlyBillingPeriod p, YearMonth ym) {
        return candidateContracts(p, ym).stream().filter(c -> !notHandedOver(c)).toList();
    }

    private List<RentalContract> candidateContracts(MonthlyBillingPeriod p, YearMonth ym) {
        // Trả trước: khách đã kiểm phòng/trả phòng TRƯỚC đầu tháng này nhưng chưa chi hoàn cọc thì không còn tiền phòng kỳ này
        // (phần chưa ở đã nằm trong tất toán), tránh tính đủ tháng rồi trùng đoạn điện nước đã tất toán.
        String checkedOut = p.getProperty().getRentBillingMode() == RentBillingMode.ADVANCE
                ? "and not exists (select r.checkoutId from CheckoutRequest r where r.contract = c "
                + "and r.status in ('INSPECTING', 'FINALIZED') and r.actualCheckoutDate is not null "
                + "and r.actualCheckoutDate < :first) " : "";
        // Thu sau: tháng cuối đã tất toán ngay lúc trả phòng (phiếu hoàn cọc đã chi, ngày chốt trong tháng) thì
        // không tính lại trong kỳ của tháng đó, tránh thu hai lần.
        String settledAtCheckout = p.getProperty().getRentBillingMode() == RentBillingMode.ARREARS
                ? "and not exists (select v2.refundId from DepositRefundVoucher v2 where v2.checkout.contract = c "
                + "and v2.status = 'REFUNDED' and v2.utilityToDate between :first and :last) " : "";
        return em.createQuery("select c from RentalContract c where c.room.property.propertyId = :p "
                + "and c.startDate <= :last and (c.endDate >= :first or c.status <> 'TERMINATED') "
                + "and not exists (select v.refundId from DepositRefundVoucher v where v.checkout.contract = c "
                + "and v.status = 'REFUNDED' and v.utilityToDate < :first) "
                + checkedOut + settledAtCheckout
                + "and c.status in :st order by c.room.roomCode, c.startDate", RentalContract.class)
                .setParameter("p", p.getProperty().getPropertyId())
                .setParameter("first", ym.atDay(1)).setParameter("last", ym.atEndOfMonth())
                .setParameter("st", LIVE_AT_MONTH).getResultList().stream()
                .filter(c -> daysInMonth(c, ym, effectiveEnd(c)) > 0).toList();
    }

    /**
     * M10: hop dong lap dang o wizard nhan phong (chua ket thuc, can coc > 0 ma chua thu dong nao va chua co bien ban
     * nhan phong) thi chua ban giao nen chua tinh tien; calculate/validate canh bao ro de khong bi bo sot im lang.
     */
    private boolean notHandedOver(RentalContract c) {
        if ("TERMINATED".equals(c.getStatus()) || c.getDepositAmount() == null || c.getDepositAmount().signum() <= 0) {
            return false;
        }
        // da tung duoc tinh tien (ky truoc) thi hien nhien da ban giao, khong loai giua chung
        if (!em.createQuery("select f.calculatedFeeId from CalculatedMonthlyFee f where f.contract.contractId = :c",
                Integer.class).setParameter("c", c.getContractId()).setMaxResults(1).getResultList().isEmpty()) {
            return false;
        }
        if (DepositLedger.collected(em, c.getContractId()).signum() > 0) {
            return false;
        }
        List<Integer> inspections = em.createQuery("select k.inspectionId from CheckinInspection k "
                        + "where k.contract.contractId = :c", Integer.class)
                .setParameter("c", c.getContractId()).setMaxResults(1).getResultList();
        return inspections.isEmpty();
    }

    /** Canh bao cho hop dong chua nhan phong (khong tinh) va hop dong het han ma khach van o (van tinh). */
    private void addContractWarnings(MonthlyBillingPeriod p, YearMonth ym, List<Issue> warnings) {
        LocalDate today = LocalDate.now(clock);
        for (RentalContract c : candidateContracts(p, ym)) {
            String room = c.getRoom().getRoomCode();
            if (notHandedOver(c)) {
                warnings.add(new Issue(room, "Hợp đồng " + c.getContractCode() + " chưa nhận phòng (chưa thu cọc, chưa có "
                        + "biên bản nhận phòng) nên chưa tính tiền; hoàn tất nhận phòng hoặc chấm dứt hợp đồng"));
            } else if (!"TERMINATED".equals(c.getStatus()) && c.getEndDate().isBefore(today)) {
                warnings.add(new Issue(room, "Hợp đồng " + c.getContractCode() + " đã hết hạn ngày " + c.getEndDate()
                        + " nhưng chưa trả phòng/chấm dứt: vẫn tính tiền đến hôm nay, hãy gia hạn hoặc làm thủ tục trả phòng"));
            }
        }
    }

    /**
     * Ngay het hieu luc thuc te de tinh tien: ngay het han hop dong, nhung som hon neu hop dong da cham dut hoac
     * khach da bao tra phong (ngay tra du kien/thuc te cua yeu cau tra phong chua huy). Nho do tien phong cua thang
     * cuoi tinh dung theo ngay o, ke ca khi chua thanh ly va chua hoan coc.
     */
    private static boolean isAdvance(RentalContract c) {
        return c.getRoom() != null && c.getRoom().getProperty() != null
                && c.getRoom().getProperty().getRentBillingMode() == RentBillingMode.ADVANCE;
    }

    private LocalDate effectiveEnd(RentalContract c) {
        LocalDate end = c.getEndDate();
        if ("TERMINATED".equals(c.getStatus()) && c.getActualEndDate() != null && isAdvance(c)) {
            end = c.getActualEndDate().isBefore(end) ? c.getActualEndDate() : end;
        }
        if (!"TERMINATED".equals(c.getStatus()) && end.isBefore(LocalDate.now(clock))) {
            end = LocalDate.now(clock); // het han ma khach con o (chua tra phong/cham dut) thi tinh tiep den hom nay (F3)
        }
        // Trả trước: yêu cầu trả phòng đang xử lý KHÔNG cắt tiền phòng của kỳ (tiền phòng đủ tháng; phần chưa ở do tất toán
        // hoàn lại theo cờ refund_unused_rent). Nếu cắt ở đây, cờ "không hoàn" bị lách.
        boolean advance = isAdvance(c);
        var checkoutQuery = em.createQuery("select min(coalesce(r.actualCheckoutDate, r.expectedCheckoutDate)) "
                        + "from CheckoutRequest r where r.contract.contractId = :x "
                        + (advance ? "and r.status = 'FINALIZED'"
                        : "and (r.status = 'FINALIZED' or (r.status in ('PENDING', 'INSPECTING') "
                        + "and coalesce(r.actualCheckoutDate, r.expectedCheckoutDate) >= :today))"), LocalDate.class)
                .setParameter("x", c.getContractId());
        if (!advance) {
            checkoutQuery.setParameter("today", LocalDate.now(clock));
        }
        LocalDate checkout = checkoutQuery
                .getResultList().stream()
                .filter(java.util.Objects::nonNull).findFirst().orElse(null);
        if (checkout != null && checkout.isBefore(end)) {
            end = checkout;
        }
        if ("TERMINATED".equals(c.getStatus())) {
            LocalDateTime at = em.createQuery("select max(a.adjustedAt) from ContractAdjustment a "
                    + "where a.contract.contractId = :x and a.adjustmentType = 'TERMINATED'", LocalDateTime.class)
                    .setParameter("x", c.getContractId()).getSingleResult();
            if (at != null && at.toLocalDate().isBefore(end)) {
                end = at.toLocalDate();
            }
        }
        return end;
    }

    private static int daysInMonth(RentalContract c, YearMonth ym, LocalDate end) {
        LocalDate from = c.getStartDate().isAfter(ym.atDay(1)) ? c.getStartDate() : ym.atDay(1);
        LocalDate to = end.isBefore(ym.atEndOfMonth()) ? end : ym.atEndOfMonth();
        return (int) ChronoUnit.DAYS.between(from, to) + 1;
    }

    public ServiceRatePlan ratePlan(YearMonth ym) {
        List<ServiceRatePlan> plans = em.createQuery("select p from ServiceRatePlan p "
                + "where p.effectiveStartDate <= :last and (p.effectiveEndDate is null or p.effectiveEndDate >= :first) "
                + "order by p.effectiveStartDate desc", ServiceRatePlan.class)
                .setParameter("first", ym.atDay(1)).setParameter("last", ym.atEndOfMonth())
                .setMaxResults(1).getResultList();
        return plans.isEmpty() ? null : plans.get(0);
    }

    private com.group7.minihouse.shared.entity.UtilityReadingPeriod readingPeriod(Integer propertyId, YearMonth ym) {
        List<com.group7.minihouse.shared.entity.UtilityReadingPeriod> l = em.createQuery(
                "select r from UtilityReadingPeriod r where r.property.propertyId = :p "
                        + "and r.startDate between :first and :last order by r.startDate desc",
                com.group7.minihouse.shared.entity.UtilityReadingPeriod.class)
                .setParameter("p", propertyId).setParameter("first", ym.atDay(1))
                .setParameter("last", ym.atEndOfMonth()).setMaxResults(1).getResultList();
        return l.isEmpty() ? null : l.get(0);
    }

    private boolean readingAppliesTo(MeterReading reading, RentalContract contract, RentBillingMode mode) {
        if (reading == null) return false;
        if (reading.getClosingContract() != null) {
            return reading.getClosingContract().getContractId().equals(contract.getContractId());
        }
        if (mode == RentBillingMode.ARREARS) return true;
        if (contract.getStartDate().isAfter(reading.getPeriod().getEndDate())) return false;
        LocalDate handover = contract.getHandoverDate();
        return handover == null || (!handover.isAfter(reading.getPeriod().getEndDate())
                && (reading.getReadingDate() == null || !reading.getReadingDate().toLocalDate().isBefore(handover)));
    }

    private RentBillingMode billingModeForValidation(MonthlyBillingPeriod p) {
        return needsRecalculation(p) ? p.getProperty().getRentBillingMode() : p.getRentBillingMode();
    }

    private boolean needsRecalculation(MonthlyBillingPeriod p) {
        return "DRAFT".equals(p.getStatus()) && p.getRentBillingMode() != p.getProperty().getRentBillingMode()
                && !hasInvoicesInPeriod(p.getBillingPeriodId());
    }

    private static boolean needsReadings(RentalContract contract) {
        return BY_METER.equals(contract.getElectricMode()) || BY_METER.equals(contract.getWaterMode());
    }

    private static boolean needsUtilityRatePlan(RentalContract contract) {
        return (BY_METER.equals(contract.getElectricMode()) && contract.getElectricUnitPrice() == null)
                || (BY_METER.equals(contract.getWaterMode()) && contract.getWaterUnitPrice() == null);
    }

    private static boolean needsAdvanceReading(RentalContract contract, YearMonth month, Set<Integer> previouslyBilled) {
        return contract != null && needsReadings(contract) && eligibleForAdvanceUtilities(contract, month, previouslyBilled);
    }

    private static boolean eligibleForAdvanceUtilities(RentalContract contract, YearMonth month, Set<Integer> previouslyBilled) {
        return !contract.getStartDate().isAfter(month.atEndOfMonth())
                && !previouslyBilled.contains(contract.getRoom().getRoomId());
    }

    private Set<Integer> roomsBilledInArrears(MonthlyBillingPeriod p, RentBillingMode mode, YearMonth month) {
        if (mode == RentBillingMode.ARREARS) return Set.of();
        return roomsWithReservedUtilities(p, RentBillingMode.ARREARS, month);
    }

    private Set<Integer> roomsWithReservedUtilities(MonthlyBillingPeriod p, RentBillingMode mode, YearMonth month) {
        return new HashSet<>(em.createQuery("""
                select distinct d.calculatedFee.room.roomId from FeeItemDetail d
                where d.calculatedFee.billingPeriod.property = :property
                  and d.calculatedFee.billingPeriod.monthYear = :month
                  and d.calculatedFee.billingPeriod.rentBillingMode = :mode
                  and d.calculatedFee.billingPeriod.status <> 'DRAFT' and d.itemName in :items
                """, Integer.class).setParameter("property", p.getProperty()).setParameter("month", month.toString())
                .setParameter("mode", mode)
                .setParameter("items", METER_ITEMS).getResultList());
    }

    private Set<String> sharedBilledInArrears(MonthlyBillingPeriod p, YearMonth month) {
        return sharedUtilitiesReserved(p, RentBillingMode.ARREARS, month);
    }

    private Set<String> sharedUtilitiesReserved(MonthlyBillingPeriod p, RentBillingMode mode, YearMonth month) {
        return new HashSet<>(em.createQuery("""
                select distinct d.itemName from FeeItemDetail d where d.calculatedFee.billingPeriod.property = :property
                  and d.calculatedFee.billingPeriod.monthYear = :month
                  and d.calculatedFee.billingPeriod.rentBillingMode = :mode
                  and d.calculatedFee.billingPeriod.status <> 'DRAFT' and d.itemName in :items
                """, String.class).setParameter("property", p.getProperty()).setParameter("month", month.toString())
                .setParameter("mode", mode).setParameter("items", SHARED_ITEMS).getResultList());
    }

    private void requireNoOverlappingUtilities(MonthlyBillingPeriod period, List<CalculatedMonthlyFee> fees) {
        var month = YearMonth.parse(period.getMonthYear());
        boolean advance = period.getRentBillingMode() == RentBillingMode.ADVANCE;
        var otherMode = advance ? RentBillingMode.ARREARS : RentBillingMode.ADVANCE;
        var otherMonth = advance ? month.minusMonths(1) : month.plusMonths(1);
        var rooms = roomsWithReservedUtilities(period, otherMode, otherMonth);
        var sharedReserved = sharedUtilitiesReserved(period, otherMode, otherMonth);
        if (rooms.isEmpty() && sharedReserved.isEmpty()) return;

        for (var fee : fees) {
            var items = itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(fee.getCalculatedFeeId());
            if (items.stream().anyMatch(i -> sharedReserved.contains(i.getItemName())
                    || (METER_ITEMS.contains(i.getItemName()) && rooms.contains(fee.getRoom().getRoomId())))) {
                throw new BusinessException(HttpStatus.CONFLICT,
                        "Điện nước đã có trong kỳ " + otherMonth + " đã duyệt. Hãy đối chiếu và tính lại trước khi duyệt");
            }
        }
    }

    private static Issue missingReadingPeriod(YearMonth month) {
        return new Issue(null, "Chưa có kỳ ghi chỉ số điện nước cho tháng " + month);
    }

    private static String missingReading(RentBillingMode mode, YearMonth month) {
        return "Thiếu chỉ số điện nước" + (mode == RentBillingMode.ADVANCE ? " tháng " + month : "");
    }

    public static String itemPeriod(MonthlyBillingPeriod period, String name) {
        YearMonth month = YearMonth.parse(period.getMonthYear());
        return (METER_ITEMS.contains(name) || SHARED_ITEMS.contains(name)
                ? period.getRentBillingMode().utilityMonth(month) : month).format(MONTH_LABEL);
    }

    private MeterReading reading(Integer roomId, Integer periodId) {
        List<MeterReading> l = em.createQuery("select m from MeterReading m where m.room.roomId = :r "
                + "and m.period.periodId = :p and m.closingContract is null", MeterReading.class)
                .setParameter("r", roomId).setParameter("p", periodId).getResultList();
        return l.isEmpty() ? null : l.get(0);
    }

    private long count(String jpql, Integer id) {
        return em.createQuery(jpql, Long.class).setParameter("x", id).getSingleResult();
    }

    private MonthlyBillingPeriod period(Integer id) {
        return periodRepo.findById(id).orElseThrow(() -> BusinessException.notFound("Kỳ tính tiền " + id));
    }

    private CalculatedMonthlyFee fee(Integer id) {
        return feeRepo.findById(id).orElseThrow(() -> BusinessException.notFound("Bảng tính tiền " + id));
    }

    private static void requireDraft(MonthlyBillingPeriod p) {
        if (!"DRAFT".equals(p.getStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "Kỳ " + p.getMonthYear() + " ở trạng thái " + p.getStatus() + ", chỉ sửa được khi DRAFT");
        }
    }

    private static YearMonth parseMonth(String s) {
        try {
            return YearMonth.parse(s.trim());
        } catch (DateTimeParseException e) {
            throw bad("monthYear phải dạng YYYY-MM (vd 2026-11)");
        }
    }

    private static void zero(CalculatedMonthlyFee f) {
        f.setRentAmount(BigDecimal.ZERO);
        f.setElectricAmount(BigDecimal.ZERO);
        f.setWaterAmount(BigDecimal.ZERO);
        f.setServiceAmount(BigDecimal.ZERO);
        f.setSurchargeAmount(BigDecimal.ZERO);
        f.setDiscountAmount(BigDecimal.ZERO);
        f.setLatePenaltyAmount(BigDecimal.ZERO);
        f.setTotalCalculatedAmount(BigDecimal.ZERO);
    }

    private static BigDecimal sum(List<CalculatedMonthlyFee> fees) {
        return fees.stream().map(CalculatedMonthlyFee::getTotalCalculatedAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private void audit(Integer actorId, String action, String description, String ip) {
        if (actorId != null) {
            activityLogService.log(actorId, action, description, ip);
        }
    }

    private static BusinessException bad(String m) {
        return new BusinessException(HttpStatus.BAD_REQUEST, m);
    }

    private PeriodResponse toResponse(MonthlyBillingPeriod p, long rooms, BigDecimal total) {
        YearMonth month = YearMonth.parse(p.getMonthYear());
        var meterMonth = billingModeForValidation(p).utilityMonth(month);
        boolean advance = p.getRentBillingMode() == RentBillingMode.ADVANCE;
        return new PeriodResponse(p.getBillingPeriodId(), p.getProperty().getPropertyId(), p.getMonthYear(),
                p.getStatus(), p.getCreationDate(), rooms, total, p.getRentBillingMode(), meterMonth.toString(),
                "Tiền phòng tháng " + month.format(MONTH_LABEL) + (advance ? " (trả trước)" : ""),
                "Điện nước tháng " + p.getRentBillingMode().utilityMonth(month).format(MONTH_LABEL),
                !meterMonth.equals(p.getRentBillingMode().utilityMonth(month)), p.getUtilityProviderBill());
    }

    private FeeResponse toResponse(CalculatedMonthlyFee f, boolean withItems) {
        List<ItemResponse> items = withItems
                ? itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(f.getCalculatedFeeId()).stream()
                        .map(i -> new ItemResponse(i.getDetailId(), i.getItemName(), i.getQuantity(),
                                i.getUnitPrice(), i.getSubtotal(), i.getSourceRequestId(), i.getSourceChargeId(),
                                itemPeriod(f.getBillingPeriod(), i.getItemName()))).toList()
                : List.of();
        return new FeeResponse(f.getCalculatedFeeId(), f.getRoom().getRoomId(), f.getRoom().getRoomCode(),
                f.getContract().getContractId(), f.getContract().getTenant().getTenantId(),
                f.getContract().getTenant().getFullName(), f.getRentAmount(),
                f.getElectricAmount(), f.getWaterAmount(), f.getServiceAmount(), f.getSurchargeAmount(),
                f.getDiscountAmount(), f.getLatePenaltyAmount(), f.getTotalCalculatedAmount(), items);
    }

    /** Ban nhap 1 phong truoc khi luu. */
    private static final class Draft {
        final RentalContract contract;
        final List<Line> lines = new ArrayList<>();
        int residents = 1;
        /** Phong co nhieu hop dong trong thang. */
        boolean shared;
        /** Hop dong sau cung cua phong: nhan dien nuoc va phan bo dien nuoc chung. */
        boolean primary = true;
        boolean utilityPrimary;
        int days;

        Draft(RentalContract contract) {
            this.contract = contract;
        }

        void add(String name, BigDecimal quantity, BigDecimal unitPrice) {
            lines.add(new Line(name, quantity, unitPrice));
        }
    }

    private record Line(String name, BigDecimal quantity, BigDecimal unitPrice, Integer meterReadingId) {
        Line(String name, BigDecimal quantity, BigDecimal unitPrice) {
            this(name, quantity, unitPrice, null);
        }
    }

    private record FeeKey(Integer contractId, Integer roomId) {}
}
