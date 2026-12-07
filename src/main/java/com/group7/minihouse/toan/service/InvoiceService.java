package com.group7.minihouse.toan.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.group7.minihouse.phi.repository.BankAccountRepository;
import com.group7.minihouse.phi.service.BankAccountService;
import com.group7.minihouse.phi.service.BillingService;
import com.group7.minihouse.shared.entity.CalculatedMonthlyFee;
import com.group7.minihouse.shared.entity.FeeItemDetail;
import com.group7.minihouse.shared.entity.Invoice;
import com.group7.minihouse.shared.entity.InvoiceNotification;
import com.group7.minihouse.shared.entity.MeterReading;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.RentBillingMode;
import com.group7.minihouse.shared.entity.User;
import com.group7.minihouse.shared.entity.UserActivityLog;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.util.PaymentStatuses;
import com.group7.minihouse.toan.dto.CancelInvoiceRequest;
import com.group7.minihouse.toan.dto.CancelInvoiceResponse;
import com.group7.minihouse.toan.dto.InvoiceDtos.*;
import com.group7.minihouse.toan.dto.InvoiceStatement;
import com.group7.minihouse.toan.dto.InvoiceStatement.Line;
import com.group7.minihouse.toan.repository.ToanPaymentTransactionRepository;
import com.group7.minihouse.toan.repository.PartialPaymentLogRepository;
import com.group7.minihouse.toan.repository.ToanUserActivityLogRepository;
import com.group7.minihouse.toan.repository.ToanUserRepository;
import com.group7.minihouse.toan.repository.InvoiceNotificationRepository;
import com.group7.minihouse.toan.repository.InvoiceRepository;
import com.group7.minihouse.toan.repository.InvoiceScanRepository;
import com.group7.minihouse.viet.repository.NotificationTemplateRepository;
import com.group7.minihouse.viet.service.NotificationSender;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/**
 * Hoa don (UC 76, 78-84): phat hanh, xem chi tiet / in, gui email & website, nhac han / qua han,
 * thong bao khi dieu chinh, tra cuu, tong hop tien phai thu.
 */
@Service
public class InvoiceService {

    public static final String SHARE_PREFIX = "/api/invoices/share/";
    static final String ST_REMINDER = "REMINDER_BEFORE_DUE";
    static final String ST_OVERDUE = "OVERDUE_NOTICE";
    static final String ST_ADJUSTED = "INVOICE_ADJUSTED";
    private static final String ELECTRIC = "Điện";
    private static final String WATER = "Nước";
    private static final DateTimeFormatter STATEMENT_MONTH = DateTimeFormatter.ofPattern("MM/yyyy");

    private final InvoiceRepository invoiceRepo;
    private final InvoiceScanRepository scanRepo;
    private final InvoiceNotificationRepository notificationRepo;
    private final InvoiceBalanceCalculator calculator;
    private final PrepaymentService prepaymentService;
    private final ObjectProvider<InvoiceMailGateway> mailGateway;
    private final NotificationSender webNotifications;
    private final NotificationTemplateRepository notificationTemplates;
    private final BankAccountRepository bankAccounts;

    @Value("${app.public-base-url:}")
    private String publicBaseUrl = "";
    private final ToanPaymentTransactionRepository paymentTransactionRepo;
    private final PartialPaymentLogRepository partialPaymentLogRepo;
    private final ToanUserActivityLogRepository activityLogRepo;
    private final ToanUserRepository userRepo;

    @PersistenceContext
    private EntityManager em;

    public InvoiceService(InvoiceRepository invoiceRepo, InvoiceNotificationRepository notificationRepo,
                          InvoiceBalanceCalculator calculator, PrepaymentService prepaymentService,
                          ObjectProvider<InvoiceMailGateway> mailGateway,
                          ToanPaymentTransactionRepository paymentTransactionRepo,
                          PartialPaymentLogRepository partialPaymentLogRepo,
                          ToanUserActivityLogRepository activityLogRepo, ToanUserRepository userRepo,
                          NotificationSender webNotifications, NotificationTemplateRepository notificationTemplates,
                          BankAccountRepository bankAccounts, InvoiceScanRepository scanRepo) {
        this.invoiceRepo = invoiceRepo;
        this.scanRepo = scanRepo;
        this.notificationRepo = notificationRepo;
        this.calculator = calculator;
        this.prepaymentService = prepaymentService;
        this.mailGateway = mailGateway;
        this.webNotifications = webNotifications;
        this.notificationTemplates = notificationTemplates;
        this.paymentTransactionRepo = paymentTransactionRepo;
        this.partialPaymentLogRepo = partialPaymentLogRepo;
        this.activityLogRepo = activityLogRepo;
        this.userRepo = userRepo;
        this.bankAccounts = bankAccounts;
    }

    // ------------------------------------------------------------------ UC 79: phat hanh

    @Transactional
    public InvoiceResponse issue(IssueRequest req) {
        return issue(req, null, null);
    }

    @Transactional
    public InvoiceResponse issue(IssueRequest req, Integer actorUserId, String ipAddress) {
        if (req.calculatedFeeId() == null) throw bad("Thiếu mã bảng tính tiền");
        Invoice invoice = issueOne(req.calculatedFeeId(), req.issueDate(), req.dueDate(), true);
        writeActivity(actorUserId, "CREATE_INVOICE", "Phát hành hóa đơn " + invoice.getInvoiceCode(), ipAddress);
        return toResponse(invoice);
    }

    /** Phat hanh hang loat cho moi phong cua mot ky tinh tien chua co hoa don. */
    @Transactional
    public List<InvoiceResponse> issueBatch(IssueBatchRequest req) {
        return issueBatch(req, null, null);
    }

    @Transactional
    public List<InvoiceResponse> issueBatch(IssueBatchRequest req, Integer actorUserId, String ipAddress) {
        if (req.billingPeriodId() == null) {
            throw bad("Thiếu billingPeriodId");
        }
        List<Integer> feeIds = em.createQuery(
                "select f.calculatedFeeId from CalculatedMonthlyFee f "
                        + "where f.billingPeriod.billingPeriodId = :bp "
                        + "and not exists (select i.invoiceId from Invoice i where i.calculatedFee = f) "
                        + "order by f.room.roomCode", Integer.class)
                .setParameter("bp", req.billingPeriodId()).getResultList();
        List<InvoiceResponse> out = new ArrayList<>();
        for (Integer id : feeIds) {
            Invoice invoice = issueOne(id, req.issueDate(), req.dueDate(), false);
            if (invoice == null) continue;
            writeActivity(actorUserId, "CREATE_INVOICE", "Phát hành hóa đơn " + invoice.getInvoiceCode(), ipAddress);
            out.add(toResponse(invoice));
        }
        return out;
    }

    /**
     * Phat hanh hoa don cho 1 bang tinh. reissue=true (phat hanh tung phong): neu hoa don truoc cua bang tinh nay da bi
     * HUY thi dung lai chinh dong hoa don do (UNIQUE calculated_fee_id) de phat hanh lai, khong phai ngo cut.
     */
    private Invoice issueOne(Integer feeId, LocalDate issueDate, LocalDate dueDate, boolean reissue) {
        CalculatedMonthlyFee fee = em.find(CalculatedMonthlyFee.class, feeId);
        if (fee == null) {
            throw notFound("Bảng tính tiền " + feeId);
        }
        if (fee.getBillingPeriod().getProperty() != null) {
            em.lock(fee.getBillingPeriod().getProperty(), jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
            em.refresh(fee.getBillingPeriod(), jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        }
        if ("DRAFT".equals(fee.getBillingPeriod().getStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Kỳ tính tiền chưa được duyệt (đang Nháp)");
        }
        if (fee.getBillingPeriod().getProperty() != null) {
            boolean settled = !em.createQuery("""
                    select v.refundId from DepositRefundVoucher v where v.checkout.contract = :contract
                      and v.status = 'REFUNDED' and v.utilityToDate is not null
                    """, Integer.class).setParameter("contract", fee.getContract())
                    .setMaxResults(1).getResultList().isEmpty();
            if (settled) {
                if (!reissue) return null;
                throw new BusinessException(HttpStatus.CONFLICT, "Hợp đồng đã tất toán trả phòng");
            }
        }
        Invoice old = invoiceRepo.findByCalculatedFeeCalculatedFeeId(feeId).orElse(null);
        if (old != null && !(reissue && "CANCELLED".equals(old.getPaymentStatus()))) {
            throw new BusinessException(HttpStatus.CONFLICT, "Bảng tính tiền này đã có hóa đơn");
        }
        LocalDate issue = issueDate == null ? LocalDate.now() : issueDate;
        LocalDate due = dueDate != null ? dueDate : defaultDueDate(issue, fee.getContract().getPaymentDueDay());
        if (due.isBefore(issue)) {
            throw bad("Hạn thanh toán phải sau ngày phát hành");
        }
        Invoice inv = old != null ? invoiceRepo.findByIdForUpdate(old.getInvoiceId()).orElse(old) : new Invoice();
        inv.setInvoiceCode(old != null ? old.getInvoiceCode() : buildCode(fee));
        inv.setCalculatedFee(fee);
        inv.setTenant(fee.getContract().getTenant());
        inv.setIssueDate(issue);
        inv.setDueDate(due);
        inv.setTotalAmount(fee.getTotalCalculatedAmount());
        inv.setPaidAmount(BigDecimal.ZERO);
        inv.setPaymentStatus("UNPAID");
        inv.setShareLink(SHARE_PREFIX + UUID.randomUUID());
        calculator.refreshStatus(inv, LocalDate.now()); // tong <= 0 thi la PAID ngay, khong ket o UNPAID
        inv = invoiceRepo.save(inv);
        invoiceRepo.flush();
        em.refresh(inv);

        addNotification(inv, "SYSTEM_APP", "SENT"); // UC 79: thong bao hoa don moi
        prepaymentService.autoDeduct(inv);          // UC 92: can tru tien du ky truoc
        return inv;
    }

    // ------------------------------------------------------------------ UC126: huy hoa don phat hanh nham

    /** UC126: chỉ hủy hóa đơn chưa phát sinh khoản thu và ghi nhật ký cùng transaction. */
    @Transactional
    public CancelInvoiceResponse cancel(Integer invoiceId, CancelInvoiceRequest req,
                                        Integer actorUserId, String ipAddress) {
        if (req == null || req.reason() == null || req.reason().isBlank()) {
            throw new BusinessException("Vui lòng nhập lý do hủy hóa đơn");
        }
        if (actorUserId == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "Không xác định được người thực hiện");
        }

        Invoice invoice = invoiceRepo.findByIdForUpdate(invoiceId)
                .orElseThrow(() -> BusinessException.notFound("Hóa đơn"));
        if ("CANCELLED".equals(invoice.getPaymentStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Hóa đơn đã được hủy trước đó");
        }

        BigDecimal paidAmount = invoice.getPaidAmount() == null ? BigDecimal.ZERO : invoice.getPaidAmount();
        boolean hasSuccessfulTransaction = paymentTransactionRepo
                .existsByInvoiceInvoiceIdAndStatus(invoiceId, PaymentStatuses.SUCCESS);
        boolean hasPartialCollection = partialPaymentLogRepo
                .existsByInvoiceInvoiceIdAndAmountGreaterThan(invoiceId, BigDecimal.ZERO);
        if (paymentTransactionRepo.existsByInvoiceInvoiceIdAndStatusAndPaymentMethodIn(invoiceId,
                PaymentStatuses.PENDING, PaymentStatuses.PENDING_METHODS)) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "Hóa đơn còn giao dịch chờ xác nhận. Hãy hủy hoặc xác nhận giao dịch chờ trước khi hủy hóa đơn.");
        }
        if (paidAmount.signum() > 0 || hasSuccessfulTransaction || hasPartialCollection) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "Không thể hủy hóa đơn vì đã phát sinh khoản thu. Vui lòng xử lý giao dịch theo quy trình hoàn/đảo tiền.");
        }

        User actor = userRepo.findById(actorUserId)
                .orElseThrow(() -> BusinessException.notFound("Tài khoản người thực hiện"));
        LocalDateTime cancelledAt = LocalDateTime.now();
        invoice.setPaymentStatus("CANCELLED");

        UserActivityLog log = new UserActivityLog();
        log.setUser(actor);
        log.setActionType("CANCEL_INVOICE");
        log.setDescription("Hủy hóa đơn " + invoice.getInvoiceCode() + ". Lý do: " + req.reason().trim());
        log.setIpAddress(ipAddress);
        log.setCreatedAt(cancelledAt);
        activityLogRepo.save(log);
        invoiceRepo.flush();

        return new CancelInvoiceResponse(invoice.getInvoiceId(), invoice.getInvoiceCode(),
                invoice.getPaymentStatus(), req.reason().trim(), cancelledAt);
    }

    // ------------------------------------------------------------------ UC 78: chi tiet & in

    @Transactional(readOnly = true)
    public InvoiceDetail detail(Integer invoiceId) {
        Invoice inv = find(invoiceId);
        CalculatedMonthlyFee f = inv.getCalculatedFee();
        List<FeeLine> items = feeItems(f).stream()
                .map(d -> new FeeLine(d.getItemName(), d.getQuantity(), d.getUnitPrice(), d.getSubtotal()))
                .toList();
        return new InvoiceDetail(toResponse(inv), f.getRentAmount(), f.getElectricAmount(), f.getWaterAmount(),
                f.getServiceAmount(), nz(f.getSurchargeAmount()), nz(f.getDiscountAmount()),
                nz(f.getLatePenaltyAmount()), items);
    }

    @Transactional(readOnly = true)
    public InvoiceStatement statement(Integer invoiceId) {
        return buildStatement(find(invoiceId), false, true);
    }

    @Transactional(readOnly = true)
    public InvoiceStatement statementForTenant(Integer invoiceId, Integer tenantId) {
        return buildStatement(findForTenant(invoiceId, tenantId), false, false);
    }

    @Transactional(readOnly = true)
    public String printableHtml(Integer invoiceId) {
        return InvoiceStatementHtml.render(statement(invoiceId));
    }

    @Transactional(readOnly = true)
    public String printableHtmlForTenant(Integer invoiceId, Integer tenantId) {
        return InvoiceStatementHtml.render(statementForTenant(invoiceId, tenantId));
    }

    private Invoice findForTenant(Integer invoiceId, Integer tenantId) {
        return invoiceRepo.findById(invoiceId)
                .filter(inv -> tenantId.equals(inv.getTenant().getTenantId()))
                .filter(inv -> !"CANCELLED".equals(inv.getPaymentStatus()))
                .orElseThrow(() -> notFound("Hóa đơn"));
    }

    private List<FeeItemDetail> feeItems(CalculatedMonthlyFee fee) {
        return em.createQuery("select d from FeeItemDetail d "
                        + "where d.calculatedFee.calculatedFeeId = :id order by d.detailId", FeeItemDetail.class)
                .setParameter("id", fee.getCalculatedFeeId()).getResultList();
    }

    private InvoiceStatement buildStatement(Invoice inv, boolean shared, boolean staff) {
        CalculatedMonthlyFee fee = inv.getCalculatedFee();
        Property property = fee.getBillingPeriod().getProperty();
        YearMonth month = YearMonth.parse(fee.getBillingPeriod().getMonthYear());
        String period = month.format(STATEMENT_MONTH);
        var mode = fee.getBillingPeriod().getRentBillingMode();
        YearMonth utilityMonth = mode.utilityMonth(month);
        String utilityPeriod = utilityMonth.format(STATEMENT_MONTH);
        List<FeeItemDetail> items = feeItems(fee);
        List<Line> lines = new ArrayList<>();
        if (items.isEmpty()) {
            addStatementAmount(lines, "Tiền phòng", period, fee.getRentAmount());
            addStatementAmount(lines, ELECTRIC, utilityPeriod, fee.getElectricAmount());
            addStatementAmount(lines, WATER, utilityPeriod, fee.getWaterAmount());
            addStatementAmount(lines, "Dịch vụ", period, fee.getServiceAmount());
            addStatementAmount(lines, "Phụ thu", period, fee.getSurchargeAmount());
            addStatementAmount(lines, "Phạt trễ hạn", period, fee.getLatePenaltyAmount());
            addStatementAmount(lines, "Giảm trừ", period, nz(fee.getDiscountAmount()).negate());
        } else {
            var meters = statementMeters(inv, utilityMonth, items);
            for (FeeItemDetail item : items) {
                lines.add(statementLine(item, BillingService.itemPeriod(fee.getBillingPeriod(), item.getItemName()),
                        meters.get(item), shared));
            }
        }
        BigDecimal itemTotal = lines.stream().map(Line::subtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal discount = nz(fee.getDiscountAmount());
        BigDecimal total = inv.getTotalAmount();
        addStatementAmount(lines, "Chênh lệch so với tổng hóa đơn", null, total.subtract(itemTotal));
        // Tạm tính = Tổng + Giảm trừ để Tạm tính − Giảm trừ = Tổng luôn đúng, kể cả khi có dòng chênh lệch
        boolean cancelled = "CANCELLED".equals(inv.getPaymentStatus());
        int scanCount = scanRepo.countByInvoiceInvoiceId(inv.getInvoiceId());
        return new InvoiceStatement(shared ? null : statementLandlord(property), property.getPropertyName(),
                shared ? null : inv.getTenant().getFullName(), shared ? null : blankToNull(inv.getTenant().getPhoneNumber()),
                shared ? null : fee.getRoom().getRoomCode(), shared ? null : fee.getContract().getContractCode(),
                inv.getInvoiceCode(), inv.getIssueDate(), inv.getDueDate(),
                "Tiền phòng tháng " + period + (mode == RentBillingMode.ADVANCE ? " (trả trước)" : ""),
                "Điện nước tháng " + utilityPeriod, List.copyOf(lines),
                total.add(discount), discount, total, VietnameseMoneyWords.read(total),
                calculator.paidOf(inv), calculator.remainingOf(inv), inv.getPaymentStatus(),
                cancelled ? null : receivingAccount(property.getPropertyId()), scanCount > 0, staff ? scanCount : null);
    }

    private static InvoiceStatement.Landlord statementLandlord(Property property) {
        String name = blankToNull(property.getLandlordName());
        String address = blankToNull(property.getLandlordAddress());
        String phone = blankToNull(property.getLandlordPhone());
        return name == null && address == null && phone == null ? null : new InvoiceStatement.Landlord(name, address, phone);
    }

    private InvoiceStatement.ReceivingAccount receivingAccount(Integer propertyId) {
        var active = bankAccounts.findActiveByProperty(propertyId);
        // Ưu tiên tài khoản mặc định, không có thì lấy tài khoản đang dùng đầu tiên (dialog QR cũng chọn như vậy)
        return active.stream().filter(b -> Boolean.TRUE.equals(b.getIsDefault())).findFirst()
                .or(() -> active.stream().findFirst())
                .map(b -> new InvoiceStatement.ReceivingAccount(b.getBankName(), b.getAccountNumber(), b.getAccountHolder(),
                        bankQrUrl(b.getQrImageUrl())))
                .orElse(null);
    }

    private static String bankQrUrl(String url) {
        return url != null && url.startsWith(BankAccountService.QR_URL_PREFIX)
                && url.substring(BankAccountService.QR_URL_PREFIX.length()).matches("[a-zA-Z0-9_.-]+") ? url : null;
    }

    private static void addStatementAmount(List<Line> lines, String name, String period, BigDecimal amount) {
        if (nz(amount).signum() != 0) {
            lines.add(new Line(name, period, null, null, null, null, meterUnit(name), null, amount));
        }
    }

    private static String meterUnit(String name) {
        return switch (name) {
            case ELECTRIC -> "kWh";
            case WATER -> "m³";
            default -> null;
        };
    }

    private static Line statementLine(FeeItemDetail item, String period, MeterReading meter, boolean shared) {
        String name = item.getItemName();
        if (item.getSourceChargeId() != null) {
            if (!name.startsWith(BillingService.ITEM_CONTRACT_CHARGE)) {
                name = BillingService.ITEM_CONTRACT_CHARGE + name;
            }
        } else if (item.getSourceRequestId() != null && !name.startsWith(BillingService.ITEM_REPAIR)) {
            name = BillingService.ITEM_REPAIR + name;
        } else if (name.startsWith("✎ Điều chỉnh")) {
            name = name.substring(2); // dòng do Điều chỉnh tổng tiền tạo ra, không phải khoản một lần
        } else if (name.startsWith("✎ ")) {
            name = "Khoản một lần: " + name.substring(2);
        }
        if (meter == null) {
            return new Line(name, period, null, null, null, item.getQuantity(), meterUnit(name),
                    item.getUnitPrice(), item.getSubtotal());
        }
        boolean electric = ELECTRIC.equals(name);
        String meterRoomCode = shared || meter.getClosingContract() == null ? null : meter.getRoom().getRoomCode();
        return new Line(name, period, meterRoomCode, electric ? meter.getOldElectric() : meter.getOldWater(),
                electric ? meter.getNewElectric() : meter.getNewWater(),
                item.getQuantity(), meterUnit(name), item.getUnitPrice(), item.getSubtotal());
    }

    /**
     * BillingService ghi cặp Điện/Nước của phòng tính tiền trước (nếu có), rồi ghi các cặp chốt
     * của hợp đồng theo readingId. Bảng tính lưu lượng dùng và đơn giá nhưng không lưu readingId.
     */
    private Map<FeeItemDetail, MeterReading> statementMeters(Invoice inv, YearMonth month, List<FeeItemDetail> items) {
        List<FeeItemDetail> utilities = items.stream().filter(i -> i.getSourceRequestId() == null
                && i.getSourceChargeId() == null
                && meterUnit(i.getItemName()) != null).toList();
        if (utilities.isEmpty() || utilities.size() % 2 != 0 || "CANCELLED".equals(inv.getPaymentStatus())) {
            return Map.of();
        }
        CalculatedMonthlyFee fee = inv.getCalculatedFee();
        if (fee.getBillingPeriod().getRentBillingMode() == RentBillingMode.ADVANCE
                && utilities.stream().anyMatch(i -> i.getMeterReadingId() != null)) {
            Map<FeeItemDetail, MeterReading> matches = new HashMap<>();
            for (FeeItemDetail item : utilities) {
                if (item.getMeterReadingId() == null) continue;
                MeterReading meter = em.find(MeterReading.class, item.getMeterReadingId());
                if (meter != null && matchesReading(item, item.getItemName(),
                        ELECTRIC.equals(item.getItemName()) ? meter.getUsedElectric() : meter.getUsedWater())) {
                    matches.put(item, meter);
                }
            }
            return matches;
        }
        List<MeterReading> closing = em.createQuery("select m from MeterReading m join fetch m.room "
                        + "where m.closingContract.contractId = :contract and m.period.startDate between :first and :last "
                        + "order by m.readingId", MeterReading.class)
                .setParameter("contract", fee.getContract().getContractId())
                .setParameter("first", month.atDay(1)).setParameter("last", month.atEndOfMonth()).getResultList();
        int pairs = utilities.size() / 2;
        int regularPairs = pairs - closing.size();
        if (regularPairs < 0 || regularPairs > 1) {
            return Map.of();
        }
        Map<FeeItemDetail, MeterReading> matches = new HashMap<>();
        if (regularPairs == 1) {
            // Chọn kỳ của khu có ngày bắt đầu muộn nhất trong tháng, kể cả khi phòng chưa có chỉ số ở kỳ đó.
            List<MeterReading> regular = em.createQuery("select m from MeterReading m "
                            + "where m.room.roomId = :room and m.closingContract is null "
                            + "and m.period.property.propertyId = :property and m.period.startDate = "
                            + "(select max(p.startDate) from UtilityReadingPeriod p where p.property.propertyId = :property "
                            + "and p.startDate between :first and :last)", MeterReading.class)
                    .setParameter("room", fee.getRoom().getRoomId())
                    .setParameter("property", fee.getBillingPeriod().getProperty().getPropertyId())
                    .setParameter("first", month.atDay(1)).setParameter("last", month.atEndOfMonth()).getResultList();
            if (regular.size() == 1) {
                matchMeterPair(utilities, 0, regular.get(0), matches);
            }
        }
        for (int i = 0; i < closing.size(); i++) {
            matchMeterPair(utilities, i + regularPairs, closing.get(i), matches);
        }
        return matches;
    }

    private static void matchMeterPair(List<FeeItemDetail> items, int index, MeterReading reading,
                                       Map<FeeItemDetail, MeterReading> matches) {
        FeeItemDetail electric = items.get(2 * index);
        FeeItemDetail water = items.get(2 * index + 1);
        if (matchesReading(electric, ELECTRIC, reading.getUsedElectric())
                && matchesReading(water, WATER, reading.getUsedWater())) {
            matches.put(electric, reading);
            matches.put(water, reading);
        }
    }

    private static boolean matchesReading(FeeItemDetail item, String name, Integer used) {
        return name.equals(item.getItemName()) && used != null && item.getQuantity() != null
                && item.getQuantity().compareTo(BigDecimal.valueOf(used)) == 0;
    }

    // ------------------------------------------------------------------ UC 80, 81: gui email & website

    @Transactional
    public NotificationResponse sendEmail(Integer invoiceId) {
        Invoice inv = find(invoiceId);
        String email = inv.getTenant().getEmail();
        if (email == null || email.isBlank()) {
            throw bad("Khách thuê chưa có email");
        }
        return toResponse(addNotification(inv, "EMAIL", dispatchEmail(inv, "INVOICE_ISSUED", "Hóa đơn " + inv.getInvoiceCode(), null)));
    }

    /** Gui hoa don len thong bao website (UC 81); lien ket chia se nam trong hoa don. */
    @Transactional
    public NotificationResponse sendToApp(Integer invoiceId) {
        Invoice inv = find(invoiceId);
        if (inv.getShareLink() == null) {
            inv.setShareLink(SHARE_PREFIX + UUID.randomUUID());
        }
        return toResponse(addNotification(inv, "SYSTEM_APP", "SENT"));
    }

    @Transactional
    public ShareLink shareLink(Integer invoiceId) {
        Invoice invoice = invoiceRepo.findByIdForUpdate(invoiceId).orElseThrow(() -> notFound("Hóa đơn"));
        if ("CANCELLED".equals(invoice.getPaymentStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Không chia sẻ hóa đơn đã hủy");
        }
        if (invoice.getShareLink() == null) {
            invoice.setShareLink(SHARE_PREFIX + UUID.randomUUID());
        }
        return new ShareLink(invoice.getShareLink());
    }

    @Transactional
    public void revokeShareLink(Integer invoiceId) {
        Invoice invoice = invoiceRepo.findByIdForUpdate(invoiceId).orElseThrow(() -> notFound("Hóa đơn"));
        invoice.setShareLink(null);
    }

    @Transactional(readOnly = true)
    public SharedInvoice detailByShareToken(String token) {
        Invoice invoice = invoiceRepo.findByShareLink(SHARE_PREFIX + token)
                .filter(value -> !"CANCELLED".equals(value.getPaymentStatus()))
                .orElseThrow(() -> notFound("Hóa đơn chia sẻ"));
        InvoiceStatement statement = buildStatement(invoice, true, false);
        return new SharedInvoice(statement.invoiceCode(), invoice.getCalculatedFee().getBillingPeriod().getMonthYear(),
                statement.issueDate(), statement.dueDate(), statement.totalAmount(), statement.paidAmount(),
                statement.remainingAmount(), statement.paymentStatus(), statement);
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> notifications(Integer invoiceId) {
        return notificationRepo.findByInvoiceInvoiceIdOrderBySentAtDesc(invoiceId).stream()
                .map(this::toResponse).toList();
    }

    // ------------------------------------------------------------------ UC 82: nhac han / qua han (goi tu scheduler)

    /** Nhac cac hoa don den han sau dung {@code daysBefore} ngay. Tra ve so thong bao da tao. */
    @Transactional
    public int sendDueReminders(int daysBefore, LocalDate today) {
        LocalDate target = today.plusDays(daysBefore);
        LocalDateTime startOfDay = today.atStartOfDay();
        int count = 0;
        for (Invoice inv : invoiceRepo.findDueBetween(target, target)) {
            if (!notificationRepo.existsByInvoiceInvoiceIdAndStatusAndSentAtAfter(
                    inv.getInvoiceId(), ST_REMINDER, startOfDay.minusSeconds(1))) {
                addNotification(inv, "SYSTEM_APP", ST_REMINDER);
                count++;
            }
        }
        return count;
    }

    /** Chuyen hoa don qua han sang OVERDUE va thong bao (toi da 1 lan / 7 ngay / hoa don). */
    @Transactional
    public int markOverdueAndNotify(LocalDate today) {
        LocalDateTime weekAgo = today.minusDays(6).atStartOfDay();
        int count = 0;
        for (Invoice inv : invoiceRepo.findPastDue(today)) {
            calculator.refreshStatus(inv, today);
            if (!"OVERDUE".equals(inv.getPaymentStatus())) {
                continue;
            }
            if (!notificationRepo.existsByInvoiceInvoiceIdAndStatusAndSentAtAfter(
                    inv.getInvoiceId(), ST_OVERDUE, weekAgo)) {
                addNotification(inv, "SYSTEM_APP", ST_OVERDUE);
                count++;
            }
        }
        return count;
    }

    // ------------------------------------------------------------------ UC 83: dieu chinh + thong bao

    @Transactional
    public InvoiceResponse adjustTotal(Integer invoiceId, AdjustInvoiceRequest req) {
        return adjustTotal(invoiceId, req, null, null);
    }

    @Transactional
    public InvoiceResponse adjustTotal(Integer invoiceId, AdjustInvoiceRequest req, Integer actorUserId, String ipAddress) {
        Invoice inv = invoiceRepo.findByIdForUpdate(invoiceId)
                .orElseThrow(() -> notFound("Hóa đơn " + invoiceId));
        if (req.reason() == null || req.reason().isBlank()) {
            throw bad("Phải nhập lý do điều chỉnh hóa đơn");
        }
        if (req.newTotalAmount() == null || req.newTotalAmount().signum() < 0) {
            throw bad("newTotalAmount không hợp lệ");
        }
        if ("CANCELLED".equals(inv.getPaymentStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Hóa đơn đã hủy");
        }
        calculator.setTotalAndSync(em, inv, req.newTotalAmount(), req.reason(), LocalDate.now());
        addNotification(inv, "SYSTEM_APP", ST_ADJUSTED);
        String email = inv.getTenant().getEmail();
        if (email != null && !email.isBlank()) {
            addNotification(inv, "EMAIL", dispatchEmail(inv, ST_ADJUSTED, "Hóa đơn " + inv.getInvoiceCode()
                    + " đã được điều chỉnh", "Lý do: " + req.reason().trim()));
        }
        writeActivity(actorUserId, "UPDATE_INVOICE", "Điều chỉnh hóa đơn " + inv.getInvoiceCode()
                + ". Lý do: " + req.reason().trim(), ipAddress);
        return toResponse(inv);
    }

    /** Gui xac nhan da nhan tien (UC 90): thong bao website + email neu co. */
    @Transactional
    public void notifyPaymentConfirmed(Invoice inv, String note) {
        addNotification(inv, "SYSTEM_APP", "PAYMENT_CONFIRMED");
        String email = inv.getTenant().getEmail();
        if (email != null && !email.isBlank()) {
            addNotification(inv, "EMAIL", dispatchEmail(inv, "PAYMENT_CONFIRMED", "Xác nhận thanh toán hóa đơn " + inv.getInvoiceCode(), note));
        }
    }

    // ------------------------------------------------------------------ UC 84: tra cuu

    @Transactional(readOnly = true)
    public InvoiceResponse get(Integer invoiceId) {
        return toResponse(find(invoiceId));
    }

    @Transactional(readOnly = true)
    public List<InvoiceResponse> search(String code, String roomCode, String monthYear, Integer propertyId,
                                        Integer tenantId, String status) {
        String c = blankToNull(code);
        String rc = blankToNull(roomCode);
        return new DynamicQuery("select i from Invoice i where 1 = 1")
                .and("lower(i.invoiceCode) like :code", "code", c == null ? null : "%" + c.toLowerCase() + "%")
                .and("lower(i.calculatedFee.room.roomCode) like :roomCode", "roomCode",
                        rc == null ? null : "%" + rc.toLowerCase() + "%")
                .and("i.calculatedFee.billingPeriod.monthYear = :monthYear", "monthYear", blankToNull(monthYear))
                .and("i.calculatedFee.room.property.propertyId = :propertyId", "propertyId", propertyId)
                .and("i.tenant.tenantId = :tenantId", "tenantId", tenantId)
                .and("i.paymentStatus = :status", "status", blankToNull(status))
                .orderBy("i.issueDate desc, i.invoiceId desc")
                .list(em, Invoice.class).stream().map(this::toResponse).toList();
    }

    /** Hoa don khach can thanh toan (chua tra het), han som nhat truoc. */
    @Transactional(readOnly = true)
    public List<InvoiceResponse> payable(Integer tenantId) {
        return invoiceRepo.findByTenantTenantIdAndPaymentStatusInOrderByDueDateAsc(
                tenantId, List.of("UNPAID", "PARTIALLY_PAID", "OVERDUE")).stream().map(this::toResponse).toList();
    }

    // ------------------------------------------------------------------ UC 76: tong hop tien phai thu

    /** Tong hop theo thang cho toan khu. */
    @Transactional(readOnly = true)
    public List<MonthSummary> summaryByMonth(Integer propertyId) {
        List<MonthSummary> out = new ArrayList<>();
        for (Object[] row : invoiceRepo.summarizeByMonth(propertyId)) {
            BigDecimal total = nz((BigDecimal) row[2]);
            BigDecimal paid = nz((BigDecimal) row[3]);
            out.add(new MonthSummary((String) row[0], (Long) row[1], total, paid, total.subtract(paid)));
        }
        return out;
    }

    /** Bang tong hop chi tiet tung phong cua mot thang. */
    @Transactional(readOnly = true)
    public MonthDetailSummary summaryOfMonth(Integer propertyId, String monthYear) {
        List<RoomSummaryLine> rooms = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal paid = BigDecimal.ZERO;
        for (Invoice i : invoiceRepo.findByPropertyAndMonth(propertyId, monthYear)) {
            BigDecimal p = calculator.paidOf(i);
            rooms.add(new RoomSummaryLine(i.getCalculatedFee().getRoom().getRoomId(),
                    i.getCalculatedFee().getRoom().getRoomCode(), i.getInvoiceCode(), i.getTotalAmount(), p,
                    i.getTotalAmount().subtract(p), i.getPaymentStatus()));
            total = total.add(i.getTotalAmount());
            paid = paid.add(p);
        }
        return new MonthDetailSummary(monthYear, total, paid, total.subtract(paid), rooms);
    }

    // ------------------------------------------------------------------ helpers

    /** Gui email (neu co gateway). Tra ve trang thai ghi vao bang thong bao. */
    private String dispatchEmail(Invoice inv, String templateCode, String subject, String extraNote) {
        InvoiceMailGateway gw = mailGateway.getIfAvailable();
        if (gw == null) {
            return "PENDING";
        }
        try {
            String link = "";
            if (inv.getShareLink() != null && !publicBaseUrl.isBlank()) {
                // trang xem hóa đơn của giao diện (#/share/<token>), không phải đường dẫn JSON của API
                String url = publicBaseUrl.strip().replaceFirst("/+$", "") + "/#/share/"
                        + inv.getShareLink().substring(SHARE_PREFIX.length());
                link = "<p><a href=\"" + esc(url) + "\">Xem hóa đơn</a></p>";
            }
            var template = notificationTemplates.findActive(templateCode, "EMAIL").orElse(null);
            var params = Map.of("invoice", inv.getInvoiceCode(),
                    "dueDate", String.valueOf(inv.getDueDate()), "amount", inv.getTotalAmount().toPlainString(),
                    "note", extraNote == null ? "" : extraNote);
            String text = template == null
                    ? "Hóa đơn {{invoice}} - tổng {{amount}}, hạn thanh toán {{dueDate}}."
                    : template.getContent();
            String configuredSubject = template != null && template.getSubject() != null && !template.getSubject().isBlank()
                    ? template.getSubject() : subject;
            String body = "<p>" + esc(NotificationSender.render(text, params)).replace("\n", "<br>") + "</p>"
                    + (template == null && extraNote != null ? "<p>" + esc(extraNote) + "</p>" : "") + link;
            gw.send(inv.getTenant().getEmail(), NotificationSender.render(configuredSubject, params), body);
            return "SENT";
        } catch (RuntimeException ex) {
            return "FAILED";
        }
    }

    InvoiceNotification addNotification(Invoice inv, String channel, String status) {
        String saved = status;
        if ("SYSTEM_APP".equals(channel) && !notifyOnWebsite(inv, status) && "SENT".equals(status)) {
            saved = "FAILED"; // khách chưa có tài khoản app: không ghi "đã gửi" khi không ai nhận được (giao diện hiểu FAILED = chưa gửi được)
        }
        InvoiceNotification n = new InvoiceNotification();
        n.setInvoice(inv);
        n.setChannel(channel);
        n.setSentAt(LocalDateTime.now());
        n.setStatus(saved);
        return notificationRepo.save(n);
    }

    private boolean notifyOnWebsite(Invoice invoice, String status) {
        String code = "SENT".equals(status) ? "INVOICE_ISSUED" : status;
        String title = switch (status) {
            case ST_REMINDER -> "Hóa đơn sắp đến hạn";
            case ST_OVERDUE -> "Hóa đơn quá hạn";
            case ST_ADJUSTED -> "Hóa đơn đã được điều chỉnh";
            case "PAYMENT_CONFIRMED" -> "Đã ghi nhận thanh toán";
            default -> "Hóa đơn mới";
        };
        return webNotifications.notifyTenant(invoice.getTenant().getTenantId(), code, title,
                "Hóa đơn {{invoice}}, hạn thanh toán {{dueDate}}.",
                Map.of("invoice", invoice.getInvoiceCode(), "dueDate", String.valueOf(invoice.getDueDate())),
                "INVOICE", invoice.getInvoiceId());
    }

    private static LocalDate defaultDueDate(LocalDate issue, Integer dueDay) {
        int day = dueDay == null ? 5 : dueDay;
        YearMonth ym = YearMonth.from(issue);
        LocalDate d = ym.atDay(Math.min(day, ym.lengthOfMonth()));
        if (d.isBefore(issue)) {
            YearMonth next = ym.plusMonths(1);
            d = next.atDay(Math.min(day, next.lengthOfMonth()));
        }
        return d;
    }

    private String buildCode(CalculatedMonthlyFee fee) {
        String ym = fee.getBillingPeriod().getMonthYear().replace("-", "");
        return "INV-" + ym + "-" + fee.getRoom().getRoomCode() + "-" + fee.getCalculatedFeeId();
    }

    private Invoice find(Integer id) {
        return invoiceRepo.findById(id).orElseThrow(() -> notFound("Hóa đơn " + id));
    }

    InvoiceResponse toResponse(Invoice i) {
        CalculatedMonthlyFee f = i.getCalculatedFee();
        BigDecimal paid = calculator.paidOf(i);
        return new InvoiceResponse(i.getInvoiceId(), i.getInvoiceCode(), f.getCalculatedFeeId(),
                i.getTenant().getTenantId(), i.getTenant().getFullName(), f.getRoom().getRoomId(),
                f.getRoom().getRoomCode(), f.getBillingPeriod().getMonthYear(), i.getIssueDate(),
                i.getDueDate(), i.getTotalAmount(), paid, calculator.remainingOf(i),
                i.getPaymentStatus(), i.getShareLink(), i.getPdfUrl());
    }

    private NotificationResponse toResponse(InvoiceNotification n) {
        return new NotificationResponse(n.getNotificationId(), n.getInvoice().getInvoiceId(), n.getChannel(),
                n.getSentAt(), n.getStatus());
    }

    private void writeActivity(Integer actorUserId, String actionType, String description, String ipAddress) {
        if (actorUserId == null) return;
        User actor = userRepo.findById(actorUserId)
                .orElseThrow(() -> BusinessException.notFound("Tài khoản người thao tác"));
        UserActivityLog log = new UserActivityLog();
        log.setUser(actor);
        log.setActionType(actionType);
        log.setDescription(description);
        log.setIpAddress(ipAddress);
        log.setCreatedAt(LocalDateTime.now());
        activityLogRepo.save(log);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String esc(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static BusinessException bad(String msg) {
        return new BusinessException(HttpStatus.BAD_REQUEST, msg);
    }

    private static BusinessException notFound(String what) {
        return new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy " + what);
    }
}
