package com.group7.minihouse.phi.service;

import com.group7.minihouse.phi.dto.ContractDtos.AdjustRequest;
import com.group7.minihouse.phi.dto.ContractDtos.AdjustmentResponse;
import com.group7.minihouse.phi.dto.ContractDtos.ContractDetail;
import com.group7.minihouse.phi.dto.ContractDtos.ContractResponse;
import com.group7.minihouse.phi.dto.ContractDtos.ContractSearch;
import com.group7.minihouse.phi.dto.ContractDtos.CreateContractRequest;
import com.group7.minihouse.phi.dto.ContractDtos.PaymentTermsRequest;
import com.group7.minihouse.phi.dto.ContractDtos.PricingRequest;
import com.group7.minihouse.phi.dto.ContractDtos.TerminateRequest;
import com.group7.minihouse.phi.dto.ContractDtos.TransferRequest;
import com.group7.minihouse.phi.dto.ContractDtos.UtilityTermsRequest;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.ChangeRequestResponse;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.SignatureResponse;
import com.group7.minihouse.phi.repository.ContractAddendumRepository;
import com.group7.minihouse.phi.repository.ContractAdjustmentRepository;
import com.group7.minihouse.phi.repository.ContractChangeRequestRepository;
import com.group7.minihouse.phi.repository.ContractSignatureRepository;
import com.group7.minihouse.phi.repository.ContractVersionRepository;
import com.group7.minihouse.phi.repository.RentalContractRepository;
import com.group7.minihouse.phi.repository.TenantReadRepository;
import com.group7.minihouse.phi.repository.UserRepository;
import com.group7.minihouse.shared.dto.PageResponse;
import com.group7.minihouse.shared.entity.ContractAdjustment;
import com.group7.minihouse.shared.entity.ContractChangeRequest;
import com.group7.minihouse.shared.entity.ContractSignature;
import com.group7.minihouse.shared.entity.ContractTemplate;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.entity.User;
import com.group7.minihouse.shared.entity.UserNotification;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.export.TableExporter;
import com.group7.minihouse.shared.storage.FileStorage;
import com.group7.minihouse.shared.util.DepositLedger;
import com.group7.minihouse.toan.dto.MeterDtos.MoveOutRequest;
import com.group7.minihouse.toan.service.MeterReadingService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * UC41-51: hợp đồng thuê phòng, từ bản nháp đến khi hết hạn hoặc thanh lý.
 * Phong va khach thue la bang cua Chi nen doc/ghi qua EntityManager (Chi chua co service).
 * Moi thay doi quan trong ghi 1 dong contract_adjustments de tra cuoc lich su (UC47).
 */
@Service
public class ContractService {

    public static final String SIGNATURE_FOLDER = "signatures";
    public static final String SIGNATURE_URL_PREFIX = "/api/contracts/signatures/";
    public static final String PAPER_SIGNATURE_FOLDER = "contract-paper-signatures";
    static final long SIGNATURE_MAX_BYTES = 1024 * 1024;
    static final Set<String> LIVE = Set.of("ACTIVE", "EXPIRING_SOON");
    /** Khách còn chiếm phòng: hợp đồng hết hạn (EXPIRED) mà chưa trả phòng/chấm dứt vẫn phải kết thúc được. */
    private static final Set<String> OCCUPYING = Set.of("ACTIVE", "EXPIRING_SOON", "EXPIRED");
    private static final Set<String> STATUSES = ContractLifecycle.ALLOWED.keySet();
    private static final Map<String, String> SEARCH_SORTS = Map.of(
            "createdAt", "createdAt", "startDate", "startDate", "endDate", "endDate",
            "roomCode", "room.roomCode", "rent", "monthlyRentPrice");
    private static final Set<String> EDITABLE = Set.of("DRAFT", "CHANGE_REQUESTED");
    private static final Set<String> PAYMENT_METHODS = Set.of("CASH", "TRANSFER", "BOTH");
    private static final DateTimeFormatter CODE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final RentalContractRepository repo;
    private final ContractAdjustmentRepository adjustmentRepo;
    private final TenantReadRepository tenantRepo;
    private final UserRepository userRepo;
    private final EntityManager em;
    private final FileStorage fileStorage;
    private final TableExporter exporter;
    private final MeterReadingService meterService;
    private final ActivityLogService activityLogService;
    private final ContractEndService endService;
    private final DepositService depositService;
    private final ContractVersionRepository versions;
    private final ContractSignatureRepository signatures;
    private final ContractChangeRequestRepository changeRequests;
    private final ContractAddendumRepository addenda;

    public ContractService(RentalContractRepository repo, ContractAdjustmentRepository adjustmentRepo,
                           TenantReadRepository tenantRepo, UserRepository userRepo, EntityManager em,
                           FileStorage fileStorage, TableExporter exporter, MeterReadingService meterService,
                           ActivityLogService activityLogService, ContractEndService endService,
                           DepositService depositService, ContractVersionRepository versions,
                           ContractSignatureRepository signatures, ContractChangeRequestRepository changeRequests,
                           ContractAddendumRepository addenda) {
        this.endService = endService;
        this.depositService = depositService;
        this.repo = repo;
        this.adjustmentRepo = adjustmentRepo;
        this.tenantRepo = tenantRepo;
        this.userRepo = userRepo;
        this.em = em;
        this.fileStorage = fileStorage;
        this.exporter = exporter;
        this.meterService = meterService;
        this.activityLogService = activityLogService;
        this.versions = versions;
        this.signatures = signatures;
        this.changeRequests = changeRequests;
        this.addenda = addenda;
    }

    // ------------------------------------------------------------------ UC41: lap hop dong

    @Transactional
    public ContractResponse create(CreateContractRequest req, Integer actorId, String ip) {
        if (req == null || req.roomId() == null || req.tenantId() == null
                || req.startDate() == null || req.endDate() == null) {
            throw bad("Cần roomId, tenantId, startDate, endDate");
        }
        if (!req.endDate().isAfter(req.startDate())) {
            throw bad("Ngày kết thúc phải sau ngày bắt đầu");
        }
        Room room = room(req.roomId());
        em.refresh(room, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        var hold = room.activeHold(LocalDateTime.now());
        if (hold != null && !hold.getBookingId().equals(req.bookingId())) {
            throw conflict("Phòng đang được giữ chỗ. Hãy chọn đúng yêu cầu giữ chỗ khi lập hợp đồng.");
        }
        Tenant tenant = tenant(req.tenantId());
        if (!"VACANT".equals(room.getStatus())) {
            throw conflict("Phòng " + room.getRoomCode() + " không ở trạng thái trống (VACANT)");
        }
        if (repo.countLiveByRoom(room.getRoomId(), 0) > 0) {
            throw conflict("Phòng đã có hợp đồng đang giữ chỗ hoặc còn ghi nhận khách ở");
        }
        ContractTemplate template = req.templateId() == null ? defaultTemplate() : requireTemplate(req.templateId());
        var missing = ContractCompleteness.missingBeforeDrafting(room, tenant, template);
        if (!missing.isEmpty()) throw bad("Chưa đủ thông tin để lập hợp đồng: " + String.join(", ", missing));
        BigDecimal rent = req.monthlyRentPrice() != null ? req.monthlyRentPrice() : room.getBaseRentPrice();
        BigDecimal deposit = req.depositAmount() != null ? req.depositAmount() : room.getDepositAmount();
        int cycle = req.paymentCycleMonths() != null ? req.paymentCycleMonths() : 1;
        int dueDay = req.paymentDueDay() != null ? req.paymentDueDay() : 5;
        requireMonthlyCycle(req.paymentCycleMonths());
        checkPricing(rent, deposit, cycle, dueDay);
        if (req.lateFeePerDay() != null && req.lateFeePerDay().signum() < 0) {
            throw bad("Tiền phạt trễ hạn mỗi ngày không được âm");
        }

        RentalContract c = new RentalContract();
        c.setContractCode(newCode(room, req.startDate()));
        c.setRoom(room);
        c.setTenant(tenant);
        c.setTemplate(template);
        c.setStartDate(req.startDate());
        c.setEndDate(req.endDate());
        c.setMonthlyRentPrice(rent);
        c.setDepositAmount(deposit);
        c.setPaymentCycleMonths(cycle);
        c.setPaymentDueDay(dueDay);
        c.setPaymentMethod(checkedPaymentMethod(req.paymentMethod()));
        c.setElectricTerms(room.getProperty().getDefaultElectricTerms()); // mặc định của khu trọ, sửa được ở bản nháp
        c.setWaterTerms(room.getProperty().getDefaultWaterTerms());
        c.setLateFeePerDay(req.lateFeePerDay() != null ? req.lateFeePerDay() : BigDecimal.ZERO);
        c.setStatus("DRAFT");
        c.setCreatedAt(LocalDateTime.now());
        RentalContract saved = repo.save(c);
        audit(actorId, "CREATE_CONTRACT", "Lap hop dong " + saved.getContractCode(), ip);
        if (req.bookingId() != null) {
            linkBooking(req.bookingId(), saved, actorId, ip);
        }
        saved.setPdfContractUrl("/api/contracts/" + saved.getContractId() + "/pdf");
        return toResponse(saved);
    }

    /** Danh sách thông tin còn thiếu để lập hợp đồng cho khách và phòng này (rỗng là đủ). */
    @Transactional(readOnly = true)
    public List<String> preflight(Integer roomId, Integer tenantId) {
        ContractTemplate template = em.createQuery("select t from ContractTemplate t where t.isDefault = true order by t.templateId asc",
                ContractTemplate.class).setMaxResults(1).getResultList().stream().findFirst().orElse(null);
        return ContractCompleteness.missingBeforeDrafting(room(roomId), tenant(tenantId), template);
    }

    private ContractTemplate defaultTemplate() {
        return em.createQuery("select t from ContractTemplate t where t.isDefault = true order by t.templateId asc",
                        ContractTemplate.class)
                .setMaxResults(1)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getResultList().stream().findFirst().orElse(null);
    }

    private ContractTemplate requireTemplate(Integer templateId) {
        ContractTemplate template = em.find(ContractTemplate.class, templateId, LockModeType.PESSIMISTIC_WRITE);
        if (template == null) {
            throw BusinessException.notFound("Mẫu hợp đồng " + templateId);
        }
        return template;
    }

    /**
     * M5: noi yeu cau giu cho (Tiep nhan) voi hop dong: phai la yeu cau APPROVED cua dung khach va phong. Tien giu cho
     * da nhan (deposit_paid) thanh phieu thu coc cua hop dong (toi da bang tien coc), yeu cau duoc dong lai de khong
     * dung lai lan hai (bang khong co trang thai rieng nen dung CANCELLED kem ghi chu ma hop dong).
     */
    private void linkBooking(Integer bookingId, RentalContract c, Integer actorId, String ip) {
        com.group7.minihouse.shared.entity.BookingRequest b =
                em.find(com.group7.minihouse.shared.entity.BookingRequest.class, bookingId);
        if (b == null) {
            throw BusinessException.notFound("Yêu cầu giữ chỗ " + bookingId);
        }
        if (!"APPROVED".equals(b.getStatus())) {
            throw conflict("Chỉ lập hợp đồng từ yêu cầu giữ chỗ đã duyệt (hiện là " + b.getStatus() + ")");
        }
        if (!b.getRoom().getRoomId().equals(c.getRoom().getRoomId())
                || !b.getTenant().getTenantId().equals(c.getTenant().getTenantId())) {
            throw bad("Yêu cầu giữ chỗ không thuộc phòng và khách đã chọn");
        }
        if (b.getHoldUntil() != null && !b.getHoldUntil().isAfter(LocalDateTime.now())) {
            throw conflict("Yêu cầu giữ chỗ đã hết hạn");
        }
        BigDecimal held = b.getDepositPaid() == null ? BigDecimal.ZERO : b.getDepositPaid();
        BigDecimal toCollect = held.min(c.getDepositAmount());
        if (toCollect.signum() > 0) {
            depositService.collect(c.getContractId(), toCollect, actorId, ip);
        }
        b.setStatus("CANCELLED");
        b.setRejectionReason("Đã lập hợp đồng " + c.getContractCode());
    }

    // ------------------------------------------------------------------ UC47: tra cuu

    @Transactional(readOnly = true)
    public PageResponse<ContractResponse> search(ContractSearch filter) {
        boolean allStatuses = filter.status() == null || filter.status().isBlank();
        Set<String> statuses = allStatuses ? STATUSES
                : Set.copyOf(Arrays.stream(filter.status().split(",", -1)).map(String::trim).toList());
        if (!STATUSES.containsAll(statuses)) {
            throw bad("Trạng thái hợp đồng không hợp lệ");
        }
        Integer days = filter.endingWithinDays();
        if (days != null && (days < 1 || days > 365)) {
            throw bad("Số ngày sắp hết hạn phải từ 1 đến 365");
        }
        LocalDate today = days == null ? null : LocalDate.now();
        LocalDate startFrom = searchDate(filter.startFrom(), "Ngày bắt đầu từ");
        LocalDate startTo = searchDate(filter.startTo(), "Ngày bắt đầu đến");
        LocalDate endFrom = searchDate(filter.endFrom(), "Ngày kết thúc từ");
        LocalDate endTo = searchDate(filter.endTo(), "Ngày kết thúc đến");
        if ((startFrom != null && startTo != null && startFrom.isAfter(startTo))
                || (endFrom != null && endTo != null && endFrom.isAfter(endTo))) {
            throw bad("Ngày từ phải trước hoặc bằng ngày đến");
        }
        if (filter.rentMin() != null && filter.rentMax() != null && filter.rentMin().compareTo(filter.rentMax()) > 0) {
            throw bad("Giá thuê thấp nhất phải nhỏ hơn hoặc bằng giá thuê cao nhất");
        }
        String paymentMethod = switch (filter.paymentMethod() == null ? "" : filter.paymentMethod().trim()) {
            case "" -> null;
            case "CASH", "BOTH", "TRANSFER" -> filter.paymentMethod().trim();
            case "BANK_TRANSFER" -> "TRANSFER";
            default -> throw bad("Phương thức thanh toán chỉ nhận CASH, BANK_TRANSFER hoặc BOTH");
        };
        String sort = SEARCH_SORTS.get(filter.sort());
        if (sort == null) throw bad("Tiêu chí sắp xếp hợp đồng không hợp lệ");
        Sort.Direction direction = switch (filter.dir()) {
            case "asc" -> Sort.Direction.ASC;
            case "desc" -> Sort.Direction.DESC;
            default -> throw bad("Chiều sắp xếp chỉ nhận asc hoặc desc");
        };
        int size = filter.size() < 1 ? 20 : Math.min(filter.size(), 100);
        PageRequest pageable = PageRequest.of(Math.min(Math.max(filter.page(), 0), 100_000), size,
                Sort.by(direction, sort).and(Sort.by(Sort.Direction.DESC, "contractId")));
        var result = repo.search(filter.propertyId(), likePattern(filter.keyword()), allStatuses, statuses,
                ContractLifecycle.OCCUPYING_ALL, today, today == null ? null : today.plusDays(days),
                startFrom, startTo, endFrom, endTo, filter.rentMin(), filter.rentMax(), paymentMethod, pageable);
        return new PageResponse<>(result.map(row -> {
            var signatureViews = Stream.of(row.getTenantSignature(), row.getLandlordSignature())
                    .filter(Objects::nonNull)
                    .sorted(Comparator.comparing(ContractSignature::getSignedAt).thenComparing(ContractSignature::getSignatureId))
                    .map(SignatureResponse::from).toList();
            return toResponse(row.getRentalContract(), row.getVersionNo(), signatureViews, row.getOpenRequest());
        }));
    }

    private static LocalDate searchDate(String text, String label) {
        if (text == null || text.isBlank()) return null;
        if (text.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") && !text.startsWith("0000")) {
            try {
                return LocalDate.parse(text);
            } catch (DateTimeParseException ignored) {
                // Dùng cùng thông báo cho cả ngày không tồn tại và sai định dạng.
            }
        }
        throw bad(label + " phải là ngày hợp lệ theo định dạng yyyy-MM-dd");
    }

    @Transactional(readOnly = true)
    public ContractDetail detail(Integer id) {
        return detail(load(id));
    }

    private ContractDetail detail(RentalContract c) {
        List<AdjustmentResponse> adj = adjustmentRepo
                .findByContractContractIdOrderByAdjustedAtDescAdjustmentIdDesc(c.getContractId()).stream()
                .map(ContractService::toResponse).toList();
        return new ContractDetail(toResponse(c), adj);
    }

    /** Hop dong cua chinh nguoi thue (UC37). */
    @Transactional(readOnly = true)
    public List<ContractResponse> mine(Integer tenantId) {
        var contracts = repo.findByTenantTenantIdOrderByStartDateDesc(tenantId).stream()
                .filter(c -> !"DRAFT".equals(c.getStatus())).toList();
        var workflow = workflowDetails(contracts);
        return contracts.stream().map(c -> toResponse(c, workflow)).toList();
    }

    /** Nguoi thue chi duoc xem hop dong cua minh (dung cho /api/me/contracts/{id}). */
    @Transactional(readOnly = true)
    public ContractDetail detailOfTenant(Integer id, Integer tenantId) {
        return detail(loadOfTenant(id, tenantId));
    }

    // ------------------------------------------------------------------ UC42-44: dieu khoan

    @Transactional
    public ContractResponse updatePricing(Integer id, PricingRequest req, Integer actorId, String ip) {
        RentalContract c = lock(id);
        requireEditable(c);
        applyPricing(c, req, actorId);
        audit(actorId, "UPDATE_CONTRACT_PRICING", "Sua gia/coc/chu ky hop dong " + c.getContractCode(), ip);
        return toResponse(c);
    }

    void applyPricing(RentalContract c, PricingRequest req, Integer actorId) {
        if (req == null) {
            throw bad("Thiếu thông tin giá hợp đồng");
        }
        BigDecimal rent = req.monthlyRentPrice() != null ? req.monthlyRentPrice() : c.getMonthlyRentPrice();
        BigDecimal deposit = req.depositAmount() != null ? req.depositAmount() : c.getDepositAmount();
        int cycle = req.paymentCycleMonths() != null ? req.paymentCycleMonths() : c.getPaymentCycleMonths();
        int dueDay = req.paymentDueDay() != null ? req.paymentDueDay() : c.getPaymentDueDay();
        requireMonthlyCycle(req.paymentCycleMonths());
        checkPricing(rent, deposit, cycle, dueDay);
        if (rent.compareTo(c.getMonthlyRentPrice()) != 0) {
            record(c, "PRICE_CHANGE", c.getMonthlyRentPrice().toPlainString(), rent.toPlainString(), actorId);
        }
        if (deposit.compareTo(c.getDepositAmount()) < 0) {
            // M2: ha coc xuong duoi so da thu thi khach mat phan chenh khi hoan coc; phai hoan phan do truoc
            BigDecimal collected = DepositLedger.collected(em, c.getContractId());
            if (deposit.compareTo(collected) < 0) {
                throw conflict("Đã thu cọc " + collected.toBigInteger() + ", không thể sửa tiền cọc xuống "
                        + deposit.toBigInteger() + " (thấp hơn số đã thu). Hoàn phần chênh lệch cho khách trước");
            }
        }
        if (deposit.compareTo(c.getDepositAmount()) != 0) {
            record(c, "DEPOSIT_CHANGE", c.getDepositAmount().toPlainString(), deposit.toPlainString(), actorId);
        }
        if (cycle != c.getPaymentCycleMonths() || dueDay != c.getPaymentDueDay()) {
            record(c, "PAYMENT_SCHEDULE", c.getPaymentCycleMonths() + " thang/lan, ngay " + c.getPaymentDueDay(),
                    cycle + " thang/lan, ngay " + dueDay, actorId);
        }
        c.setMonthlyRentPrice(rent);
        c.setDepositAmount(deposit);
        c.setPaymentCycleMonths(cycle);
        c.setPaymentDueDay(dueDay);
    }

    @Transactional
    public ContractResponse updatePaymentTerms(Integer id, PaymentTermsRequest req, Integer actorId, String ip) {
        RentalContract c = lock(id);
        requireEditable(c);
        applyPaymentTerms(c, req, actorId);
        audit(actorId, "UPDATE_CONTRACT_TERMS", "Sua dieu khoan thanh toan hop dong " + c.getContractCode(), ip);
        return toResponse(c);
    }

    void applyPaymentTerms(RentalContract c, PaymentTermsRequest req, Integer actorId) {
        if (req == null) {
            throw bad("Thiếu điều khoản thanh toán");
        }
        String paymentMethod = checkedPaymentMethod(req.paymentMethod());
        Integer oldTemplateId = c.getTemplate() == null ? null : c.getTemplate().getTemplateId();
        ContractTemplate template = req.templateId() != null && !req.templateId().equals(oldTemplateId)
                ? requireTemplate(req.templateId()) : null;
        if (req.lateFeePerDay() != null) {
            if (req.lateFeePerDay().signum() < 0) {
                throw bad("Tiền phạt trễ hạn mỗi ngày không được âm");
            }
            record(c, "PAYMENT_TERMS", str(c.getLateFeePerDay()), req.lateFeePerDay().toPlainString(), actorId);
            c.setLateFeePerDay(req.lateFeePerDay());
        }
        if (req.depositRefundConditions() != null) {
            c.setDepositRefundConditions(req.depositRefundConditions().trim());
        }
        if (paymentMethod != null && !paymentMethod.equals(c.getPaymentMethod())) {
            record(c, "PAYMENT_TERMS", c.getPaymentMethod(), paymentMethod, actorId);
            c.setPaymentMethod(paymentMethod);
        }
        if (template != null) {
            record(c, "TEMPLATE_CHANGE", oldTemplateId == null ? null : oldTemplateId.toString(),
                    template.getTemplateId().toString(), actorId);
            c.setTemplate(template);
        }
    }

    static String checkedPaymentMethod(String value) {
        if (value == null) return null;
        String method = value.trim();
        if (!PAYMENT_METHODS.contains(method)) {
            throw bad("Phương thức thanh toán chỉ nhận CASH, TRANSFER hoặc BOTH");
        }
        return method;
    }

    @Transactional
    public ContractResponse updateUtilityTerms(Integer id, UtilityTermsRequest req, Integer actorId, String ip) {
        RentalContract c = lock(id);
        requireEditable(c);
        applyUtilityTerms(c, req, actorId);
        audit(actorId, "UPDATE_CONTRACT_UTILITY", "Sua dieu khoan dien nuoc hop dong " + c.getContractCode(), ip);
        return toResponse(c);
    }

    void applyUtilityTerms(RentalContract c, UtilityTermsRequest req, Integer actorId) {
        if (req == null) {
            throw bad("Thiếu điều khoản hợp đồng");
        }
        if (req.electricTerms() != null) {
            String terms = checkedUtilityTerms(req.electricTerms());
            record(c, "UTILITY_TERMS", c.getElectricTerms(), terms, actorId);
            c.setElectricTerms(terms);
        }
        if (req.waterTerms() != null) {
            String terms = checkedUtilityTerms(req.waterTerms());
            record(c, "WATER_TERMS", c.getWaterTerms(), terms, actorId);
            c.setWaterTerms(terms);
        }
        if (req.serviceTerms() != null) {
            String terms = checkedUtilityTerms(req.serviceTerms());
            record(c, "SERVICE_TERMS", c.getServiceTerms(), terms, actorId);
            c.setServiceTerms(terms);
        }
    }

    private static String checkedUtilityTerms(String value) {
        String terms = value.trim();
        if (terms.length() > 255) {
            throw bad("Điều khoản không được dài quá 255 ký tự");
        }
        return terms.isEmpty() ? null : terms;
    }

    // ------------------------------------------------------------------ UC45: PDF

    /** Thu ngân chỉ in hợp đồng đang chờ ký (ký tại quầy); các trạng thái khác chỉ chủ trọ và quản lý được tải. */
    @Transactional(readOnly = true)
    public void requirePrintableForCashier(Integer id) {
        String status = load(id).getStatus();
        if (!"PENDING_TENANT_SIGN".equals(status) && !"PENDING_LANDLORD_SIGN".equals(status)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "Thu ngân chỉ in được hợp đồng đang chờ ký");
        }
    }

    /** Tao noi dung PDF theo mau (khong luu file; moi lan tai se dung lai du lieu moi nhat). */
    @Transactional(readOnly = true) // SRS 13#11: GET khong ghi DB; pdf_contract_url duoc dat luc lap hop dong
    public byte[] pdf(Integer id, Integer actorId) {
        List<String> lines = pdfLines(load(id));
        return exporter.toTextPdf(lines.get(0), lines.subList(1, lines.size()));
    }

    List<String> pdfLines(RentalContract c) {
        Tenant t = c.getTenant();
        Room room = c.getRoom();
        var property = room.getProperty();
        LocalDate handover = c.getHandoverDate() == null ? c.getStartDate() : c.getHandoverDate();
        List<String> l = new ArrayList<>();
        l.add("HỢP ĐỒNG THUÊ PHÒNG TRỌ");
        l.add("Số hợp đồng: " + c.getContractCode());
        l.add("");
        l.add("Họ tên bên cho thuê: " + (property == null ? "" : nz(property.getLandlordName())));
        l.add("Địa chỉ bên cho thuê: " + (property == null ? "" : nz(property.getLandlordAddress())));
        l.add("CCCD bên cho thuê: " + (property == null ? "" : nz(property.getLandlordIdentityNumber())));
        if (property != null && property.getLandlordPhone() != null) {
            l.add("Số điện thoại bên cho thuê: " + property.getLandlordPhone());
        }
        l.add("Họ tên bên thuê: " + nz(t.getFullName()));
        l.add("CCCD bên thuê: " + nz(t.getIdentityNumber()));
        l.add("Địa chỉ thường trú bên thuê: " + nz(t.getPermanentAddress()));
        l.add("Số điện thoại bên thuê: " + nz(t.getPhoneNumber()));
        l.add("");
        l.add("Địa chỉ nhà: " + (property == null ? "" : nz(property.getAddress())));
        l.add("Số phòng: " + nz(room.getRoomCode()));
        l.add("Diện tích phòng: " + (room.getAreaSqm() == null ? "" : room.getAreaSqm().toPlainString() + " m²"));
        l.add("Số người ở tối đa: " + (room.getMaxOccupants() == null ? "" : room.getMaxOccupants()));
        l.add("Thiết bị đi kèm:");
        for (var item : room.getFurnishings()) {
            l.add(item.getItemName() + (item.getQuantity() == null ? "" : " (số lượng: " + item.getQuantity() + ")"));
        }
        l.add("");
        l.add("Thời hạn thuê: từ " + ContractText.date(c.getStartDate()) + " đến " + ContractText.date(c.getEndDate()));
        l.add("Ngày bàn giao: " + ContractText.date(handover));
        l.add("Hợp đồng có hiệu lực kể từ khi đủ chữ ký của hai bên.");
        l.add("Giá thuê: " + ContractText.money(c.getMonthlyRentPrice(), 0) + " đồng/tháng");
        l.add("Tiền cọc: " + ContractText.money(c.getDepositAmount(), 0) + " đồng");
        l.add("Chu kỳ thanh toán: " + c.getPaymentCycleMonths() + " tháng/lần");
        l.add("Ngày đóng tiền hằng tháng: ngày " + c.getPaymentDueDay());
        l.add("Phương thức thanh toán: " + ContractText.paymentMethod(c.getPaymentMethod(), ""));
        l.add("Phạt trễ hạn: " + ContractText.money(c.getLateFeePerDay(), 0) + " đồng/ngày");
        l.add("Điều khoản điện: " + nz(c.getElectricTerms()));
        l.add("Điều khoản nước: " + nz(c.getWaterTerms()));
        if (c.getServiceTerms() != null) l.add("Điều khoản dịch vụ chung: " + c.getServiceTerms());
        if (c.getDepositRefundConditions() != null) l.add("Điều kiện hoàn cọc: " + c.getDepositRefundConditions());
        l.add("");
        l.add("Nội quy:");
        if (property != null && property.getHouseRules() != null) {
            l.addAll(Arrays.asList(property.getHouseRules().split("\\R")));
        }
        l.add("");
        l.add("Quyền, nghĩa vụ và cam kết của các bên (mẫu hợp đồng):");
        if (c.getTemplate() != null && c.getTemplate().getTermsContent() != null) {
            l.addAll(Arrays.asList(c.getTemplate().getTermsContent().split("\\R")));
        }
        l.add("");
        l.add("Trạng thái chữ ký bên thuê: " + (c.getDigitalSignatureUrl() == null ? "Chưa ký" : "Đã ký"));
        l.add("Bên thuê (ký, ghi rõ họ tên)\n \n \n______________________________\n \n"
                + "Bên cho thuê (ký, ghi rõ họ tên)\n \n \n______________________________");
        return l;
    }

    // ------------------------------------------------------------------ UC46: gui + ky

    /** Gui thong bao trong ung dung cho tai khoan cua khach thue (tim theo so dien thoai); khong co tai khoan thi bao ro. */
    @Transactional
    public String send(Integer id, Integer actorId, String ip) {
        RentalContract c = load(id);
        requireLive(c);
        User user = userRepo.findByPhoneNumber(c.getTenant().getPhoneNumber().trim()).orElse(null);
        return send(c, user, actorId, ip);
    }

    String send(RentalContract c, User user, Integer actorId, String ip) {
        audit(actorId, "SEND_CONTRACT", "Gửi hợp đồng " + c.getContractCode() + " cho khách thuê", ip);
        if (user == null) {
            return "Khách thuê chưa có tài khoản, hãy cấp tài khoản (UC10) hoặc đưa bản PDF trực tiếp";
        }
        UserNotification n = new UserNotification();
        n.setUser(user);
        n.setTitle("Hợp đồng chờ ký");
        n.setContent("Vui lòng xem và ký hợp đồng " + c.getContractCode());
        n.setReferenceType("CONTRACT");
        n.setReferenceId(c.getContractId());
        n.setIsRead(false);
        n.setCreatedAt(LocalDateTime.now());
        em.persist(n);
        return "Đã gửi thông báo cho khách thuê";
    }

    /** Luu anh chu ky; chi ky 1 lan (ky lai phai cham dut hop dong va lap moi). */
    @Transactional
    public ContractResponse sign(Integer id, byte[] image, String method, Integer actorId, String ip) {
        boolean paper = isPaperMethod(method);
        RentalContract c = liveContract(id);
        if (c.getDigitalSignatureUrl() != null) {
            throw conflict("Hợp đồng đã được ký");
        }
        var awaiting = latestTenantSignature(id)
                .filter(signature -> isAwaitingTenantImage(signature) || (!paper && "LEGACY".equals(signature.getMethod())));
        if (paper && awaiting.isEmpty()) {
            throw conflict("Hợp đồng không ở trạng thái chờ bổ sung ảnh chữ ký khách thuê");
        }
        String url = paper ? savePaperSignature(image) : saveSignature(image);
        awaiting.ifPresent(signature -> {
            signature.setSignatureUrl(url);
            if (paper || !"LEGACY".equals(signature.getMethod())) {
                signature.setMethod(paper ? "PAPER" : "IN_PERSON");
                signature.setWitnessUser(actorId == null ? null : em.getReference(User.class, actorId));
                signature.setSignedAt(LocalDateTime.now());
                signature.setIp(ip);
            }
        });
        setTenantSignatureUrl(c, paper ? paperSignatureUrl(id, awaiting.orElseThrow().getVersionNo(), "TENANT") : url,
                actorId, ip);
        return toResponse(c);
    }

    @Transactional
    public ContractResponse sign(Integer id, byte[] image, Integer actorId, String ip) {
        return sign(id, image, "PAD", actorId, ip);
    }

    static boolean isPaperMethod(String method) {
        if ("PAPER".equals(method)) {
            return true;
        }
        if (method == null || "PAD".equals(method)) {
            return false;
        }
        throw bad("Phương thức ký phải là PAPER hoặc PAD");
    }

    void setTenantSignatureUrl(RentalContract c, String url, Integer actorId, String ip) {
        c.setDigitalSignatureUrl(url);
        record(c, "SIGNED", null, c.getDigitalSignatureUrl(), actorId);
        audit(actorId, "SIGN_CONTRACT", "Ký hợp đồng " + c.getContractCode(), ip);
    }

    String saveSignature(byte[] image) {
        String name = fileStorage.saveImage(SIGNATURE_FOLDER, image, SIGNATURE_MAX_BYTES);
        deleteSignatureOnRollback(SIGNATURE_FOLDER, name);
        return SIGNATURE_URL_PREFIX + name;
    }

    String savePaperSignature(byte[] image) {
        String name = fileStorage.saveSignedScan(PAPER_SIGNATURE_FOLDER, image);
        deleteSignatureOnRollback(PAPER_SIGNATURE_FOLDER, name);
        // Chữ ký giấy giữ tên tệp nội bộ. API tìm tệp theo hợp đồng, phiên bản và bên ký.
        return name;
    }

    @Transactional(readOnly = true)
    public Path paperSignature(Integer id, Integer versionNo, String party) {
        return signatures.findByContractContractIdAndVersionNoAndAddendumIdIsNullAndParty(id, versionNo, party)
                .filter(signature -> "PAPER".equals(signature.getMethod()))
                .map(ContractSignature::getSignatureUrl)
                .flatMap(name -> fileStorage.find(PAPER_SIGNATURE_FOLDER, name))
                .orElseThrow(() -> BusinessException.notFound("Ảnh hợp đồng ký giấy"));
    }

    static String paperSignatureUrl(Integer id, Integer versionNo, String party) {
        return "/api/contracts/" + id + "/versions/" + versionNo + "/paper-signatures/" + party;
    }

    private void deleteSignatureOnRollback(String folder, String name) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        fileStorage.delete(folder, name);
                    }
                }
            });
        }
    }

    /** Nguoi thue chi duoc ky hop dong cua minh. */
    @Transactional
    public ContractResponse signByTenant(Integer id, Integer tenantId, byte[] image, Integer actorId, String ip) {
        return uploadLegacyTenantSignature(lockOfTenant(id, tenantId), image, actorId, ip);
    }

    ContractResponse uploadLegacyTenantSignature(RentalContract c, byte[] image, Integer actorId, String ip) {
        requireLive(c);
        if (c.getDigitalSignatureUrl() != null) {
            throw conflict("Hợp đồng đã được ký");
        }
        var signature = latestTenantSignature(c.getContractId())
                .filter(ContractService::isAwaitingTenantImage)
                .orElseThrow(() -> conflict("Hợp đồng không ở trạng thái chờ khách thuê ký"));
        String url = saveSignature(image);
        signature.setSignatureUrl(url);
        signature.setSignerUser(actorId == null ? null : em.getReference(User.class, actorId));
        if (!"LEGACY".equals(signature.getMethod())) {
            signature.setMethod("REMOTE");
            signature.setSignedAt(LocalDateTime.now());
            signature.setIp(ip);
        }
        setTenantSignatureUrl(c, url, actorId, ip);
        return toResponse(c);
    }

    private Optional<ContractSignature> latestTenantSignature(Integer id) {
        return signatures.findFirstByContractContractIdAndPartyAndAddendumIdIsNullOrderByVersionNoDesc(id, "TENANT");
    }

    private static boolean isAwaitingTenantImage(ContractSignature signature) {
        return signature.getSignatureUrl() == null
                && ("LEGACY".equals(signature.getMethod()) || signature.getSignerUser() == null);
    }

    // ------------------------------------------------------------------ UC49: điều chỉnh hợp đồng

    @Transactional
    public ContractResponse adjust(Integer id, AdjustRequest req, Integer actorId, String ip) {
        RentalContract c = lock(id);
        if (req == null || req.monthlyRentPrice() == null && req.tenantId() == null) {
            requireLive(c);
            throw bad("Cần monthlyRentPrice hoặc tenantId");
        }
        if (req.monthlyRentPrice() == null) {
            requireLive(c);
        } else {
            requireEditable(c);
            if (req.tenantId() != null) {
                requireLive(c);
            }
            if (req.monthlyRentPrice().signum() <= 0) {
                throw bad("Giá thuê phải lớn hơn 0");
            }
            if (req.monthlyRentPrice().compareTo(c.getMonthlyRentPrice()) != 0) {
                record(c, "PRICE_CHANGE", c.getMonthlyRentPrice().toPlainString(),
                        req.monthlyRentPrice().toPlainString(), actorId);
                c.setMonthlyRentPrice(req.monthlyRentPrice());
            }
        }
        if (req.tenantId() != null && !req.tenantId().equals(c.getTenant().getTenantId())) {
            Tenant newTenant = tenant(req.tenantId());
            cancelPendingAddendaOnTenantChange(c, actorId);
            record(c, "TENANT_CHANGE", String.valueOf(c.getTenant().getTenantId()),
                    String.valueOf(newTenant.getTenantId()), actorId);
            c.setTenant(newTenant);
            resetTempResidence(c, LocalDate.now());
            c.setDigitalSignatureUrl(null);
            latestTenantSignature(id).ifPresent(signature -> {
                signature.setSignatureUrl(null);
                signature.setSignerUser(null);
                signature.setWitnessUser(null);
            });
        }
        audit(actorId, "ADJUST_CONTRACT", "Dieu chinh hop dong " + c.getContractCode(), ip);
        return toResponse(c);
    }

    private void cancelPendingAddendaOnTenantChange(RentalContract c, Integer actorId) {
        for (var addendum : addenda.findPendingByContractId(c.getContractId())) {
            record(c, "ADDENDUM_CANCELLED", addendum.getStatus(),
                    "Hủy phụ lục số " + addendum.getAddendumNo() + " do đổi người đứng tên", actorId);
            addendum.setStatus("CANCELLED");
        }
    }

    // ------------------------------------------------------------------ UC50: chuyen phong

    @Transactional
    public ContractResponse transferRoom(Integer id, TransferRequest req, Integer actorId, String ip) {
        RentalContract c = liveContract(id);
        if (req == null || req.newRoomId() == null) {
            throw bad("Cần newRoomId");
        }
        Room oldRoom = c.getRoom();
        if (oldRoom.getRoomId().equals(req.newRoomId())) {
            throw bad("Phòng mới trùng phòng hiện tại");
        }
        Room newRoom = room(req.newRoomId());
        em.refresh(newRoom, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        if (newRoom.activeHold(LocalDateTime.now()) != null) {
            throw conflict("Phòng đang được giữ chỗ");
        }
        if (!"VACANT".equals(newRoom.getStatus()) || repo.countLiveByRoom(newRoom.getRoomId(), 0) > 0) {
            throw conflict("Phòng " + newRoom.getRoomCode() + " không trống");
        }
        boolean closing = req.periodId() != null || req.closingElectric() != null || req.closingWater() != null;
        if (closing && (req.periodId() == null || req.closingElectric() == null || req.closingWater() == null)) {
            throw bad("Chốt chỉ số cần đủ periodId, closingElectric, closingWater");
        }
        if (closing) {
            var reused = meterService.closeExistingRegularReading(req.periodId(), oldRoom.getRoomId(),
                    req.closingElectric(), req.closingWater(), actorId, c);
            if (reused.isEmpty()) {
                var finalReading = meterService.recordMoveOut(new MoveOutRequest(oldRoom.getRoomId(), req.periodId(),
                        req.closingElectric(), req.closingWater(), actorId, null, null));
                em.find(com.group7.minihouse.shared.entity.MeterReading.class, finalReading.readingId())
                        .setClosingContract(c);
                meterService.confirmReading(finalReading.readingId());
            }
        }
        List<?> residents = em.createQuery(
                "select r from RoomResident r where r.room.roomId = :room and r.isActive = true")
                .setParameter("room", oldRoom.getRoomId()).getResultList();
        LocalDate moveIn = LocalDate.now();
        boolean newAddress = !java.util.Objects.equals(
                oldRoom.getProperty() == null ? null : oldRoom.getProperty().getPropertyId(),
                newRoom.getProperty() == null ? null : newRoom.getProperty().getPropertyId());
        for (Object o : residents) {
            var resident = (com.group7.minihouse.shared.entity.RoomResident) o;
            resident.setRoom(newRoom);
            if (newAddress) {
                resident.setTempResidenceMoveInOn(moveIn);
                resident.setTempResidenceRegisteredOn(null);
                resident.setTempResidenceExempt(null);
                resident.setTempResidenceNote(null);
            }
        }
        record(c, "ROOM_TRANSFER", oldRoom.getRoomCode(), newRoom.getRoomCode(), actorId);
        c.setRoom(newRoom);
        if (newAddress) {
            resetTempResidence(c, moveIn);
        }
        oldRoom.setStatus("VACANT");
        newRoom.setStatus("RENTED");
        audit(actorId, "TRANSFER_ROOM", "Chuyen hop dong " + c.getContractCode() + " tu phong "
                + oldRoom.getRoomCode() + " sang " + newRoom.getRoomCode(), ip);
        return toResponse(c);
    }

    private static void resetTempResidence(RentalContract contract, LocalDate moveInOn) {
        contract.setTempResidenceMoveInOn(moveInOn);
        contract.setTempResidenceRegisteredOn(null);
        contract.setTempResidenceExempt(null);
        contract.setTempResidenceNote(null);
    }

    // ------------------------------------------------------------------ UC51: cham dut

    @Transactional
    public ContractResponse terminate(Integer id, TerminateRequest req, Integer actorId, String ip) {
        RentalContract c = lock(id);
        if (!OCCUPYING.contains(c.getStatus())) {
            throw conflict("Hợp đồng ở trạng thái " + c.getStatus() + ", không còn hiệu lực để thao tác");
        }
        String reason = req == null || req.reason() == null ? "" : req.reason().trim();
        if (reason.length() < 10) {
            throw bad("Cần lý do chấm dứt hợp đồng (ít nhất 10 ký tự)");
        }
        if (reason.length() > 255) {
            throw bad("Lý do tối đa 255 ký tự");
        }
        // Chấm dứt sớm là việc hiếm và không hoàn tác: phải gõ lại đúng mã phòng, và không được còn nợ.
        // Khách trả phòng bình thường thì dùng quy trình Trả phòng (kiểm tra phòng, quyết toán, hoàn cọc).
        String confirm = req == null || req.confirmRoomCode() == null ? "" : req.confirmRoomCode().trim();
        if (!confirm.equalsIgnoreCase(c.getRoom().getRoomCode())) {
            throw bad("Gõ lại đúng mã phòng " + c.getRoom().getRoomCode() + " để xác nhận chấm dứt");
        }
        Object owed = em.createQuery("select coalesce(sum(i.remainingAmount), 0) from Invoice i "
                        + "where i.calculatedFee.contract.contractId = :id and i.paymentStatus not in ('PAID', 'CANCELLED')")
                .setParameter("id", id).getSingleResult();
        if (owed instanceof java.math.BigDecimal debt && debt.signum() > 0) {
            throw bad("Hợp đồng còn nợ " + debt.toBigInteger() + " đồng. Thu đủ hoặc dùng mục Trả phòng để quyết toán với tiền cọc");
        }
        // Đang có yêu cầu trả phòng chưa xong thì phải xử lý nó (đường chuẩn), không chấm dứt chồng lên
        if (!em.createQuery("select r.checkoutId from CheckoutRequest r where r.contract.contractId = :id "
                        + "and r.status in ('PENDING', 'INSPECTING')").setParameter("id", id)
                .getResultList().isEmpty()) {
            throw conflict("Hợp đồng đang có yêu cầu trả phòng chưa xử lý: hoàn tất thanh lý ở mục Trả phòng hoặc hủy yêu cầu đó trước");
        }
        // Đã thu cọc thì không để cọc treo trong sổ: khách trả phòng bình thường -> Trả phòng (hoàn cọc);
        // chấm dứt sớm mà giữ lại cọc thì phải xác nhận "tịch thu" và được ghi vào lịch sử hợp đồng.
        BigDecimal heldDeposit = DepositLedger.collected(em, c.getContractId());
        boolean forfeit = heldDeposit.signum() > 0;
        if (forfeit && !Boolean.TRUE.equals(req.forfeitDeposit())) {
            throw conflict("Hợp đồng đã thu cọc " + heldDeposit.toBigInteger() + " đồng. Khách trả phòng bình thường thì dùng "
                    + "mục Trả phòng để quyết toán và hoàn cọc; nếu chấm dứt sớm và giữ lại cọc thì xác nhận tịch thu cọc");
        }
        Integer finalE = req.finalElectricMeter();
        Integer finalW = req.finalWaterMeter();
        if (finalE != null || finalW != null) {
            if (finalE == null || finalW == null || finalE < 0 || finalW < 0) {
                throw bad("Chỉ số điện và nước cuối phải đi cùng nhau và không âm");
            }
            meterService.validateFinalReading(c.getRoom().getRoomId(), LocalDate.now(), finalE, finalW);
        }
        // Lịch sử TERMINATED, lịch sử ở, gỡ người ở, chốt chỉ số do ContractEndListener làm (cùng đường với Trả phòng)
        endService.end(c, LocalDate.now(), reason, actorId, finalE, finalW);
        if (forfeit) {
            record(c, "DEPOSIT_FORFEITED", heldDeposit.toPlainString(), "Tịch thu cọc khi chấm dứt sớm", actorId);
        }
        audit(actorId, "TERMINATE_CONTRACT", "Cham dut hop dong " + c.getContractCode() + ": " + reason, ip);
        return toResponse(c);
    }

    // ------------------------------------------------------------------ noi bo

    @Transactional(readOnly = true)
    public List<Integer> occupiedRoomIds() {
        return repo.findOccupiedRoomIds(ContractLifecycle.OCCUPYING_ALL);
    }

    RentalContract load(Integer id) {
        return repo.findById(id).orElseThrow(() -> BusinessException.notFound("Hợp đồng " + id));
    }

    RentalContract loadOfTenant(Integer id, Integer tenantId) {
        return requireTenantAccess(load(id), tenantId);
    }

    /** Hop dong con hieu luc (ACTIVE/EXPIRING_SOON); het han hoac da cham dut thi khong sua duoc. */
    private RentalContract liveContract(Integer id) {
        RentalContract c = lock(id);
        requireLive(c);
        return c;
    }

    RentalContract lock(Integer id) {
        RentalContract c = load(id);
        em.refresh(c, LockModeType.PESSIMISTIC_WRITE);
        return c;
    }

    RentalContract lockOfTenant(Integer id, Integer tenantId) {
        return requireTenantAccess(lock(id), tenantId);
    }

    private static RentalContract requireTenantAccess(RentalContract c, Integer tenantId) {
        if ("DRAFT".equals(c.getStatus()) || !c.getTenant().getTenantId().equals(tenantId)) {
            throw BusinessException.notFound("Hợp đồng " + c.getContractId());
        }
        return c;
    }

    private static void requireLive(RentalContract c) {
        if (!LIVE.contains(c.getStatus())) {
            throw conflict("Hợp đồng ở trạng thái " + c.getStatus() + ", không còn hiệu lực để thao tác");
        }
    }

    private static void requireEditable(RentalContract c) {
        if (!EDITABLE.contains(c.getStatus())) {
            throw conflict("Hợp đồng đã khóa, dùng phụ lục để thay đổi");
        }
    }

    private Room room(Integer id) {
        Room r = em.find(Room.class, id);
        if (r == null) {
            throw BusinessException.notFound("Phòng " + id);
        }
        return r;
    }

    private Tenant tenant(Integer id) {
        return tenantRepo.findById(id).orElseThrow(() -> BusinessException.notFound("Khách thuê " + id));
    }

    void record(RentalContract c, String type, String oldValue, String newValue, Integer actorId) {
        ContractAdjustment a = new ContractAdjustment();
        a.setContract(c);
        a.setAdjustmentType(type);
        a.setOldValue(limit(oldValue));
        a.setNewValue(limit(newValue));
        a.setAdjustedAt(LocalDateTime.now());
        if (actorId != null) {
            a.setAdjustedBy(em.getReference(User.class, actorId));
        }
        em.persist(a);
    }

    private String newCode(Room room, LocalDate start) {
        String base = "HD" + start.format(CODE_DATE) + "-" + room.getRoomCode().replaceAll("[^A-Za-z0-9]", "");
        String code = base;
        int n = 1;
        while (repo.existsByContractCode(code)) {
            code = base + "-" + (++n);
        }
        return code;
    }

    // Hóa đơn luôn lập theo tháng (BillingService không đọc chu kỳ), nên không nhận chu kỳ khác để khỏi ghi vào hợp đồng điều không thực hiện.
    private static void requireMonthlyCycle(Integer requested) {
        if (requested != null && requested != 1) {
            throw bad("Hệ thống hiện chỉ lập hóa đơn hàng tháng nên chu kỳ thanh toán phải là 1 tháng");
        }
    }

    private static void checkPricing(BigDecimal rent, BigDecimal deposit, int cycle, int dueDay) {
        if (rent == null || rent.signum() <= 0) {
            throw bad("Giá thuê phải lớn hơn 0");
        }
        if (deposit == null || deposit.signum() < 0) {
            throw bad("Tiền cọc không được âm");
        }
        if (cycle < 1 || cycle > 12) {
            throw bad("Chu kỳ thanh toán từ 1 đến 12 tháng");
        }
        if (dueDay < 1 || dueDay > 28) {
            throw bad("Ngày hạn thanh toán từ 1 đến 28");
        }
    }

    void audit(Integer actorId, String action, String description, String ip) {
        if (actorId != null) {
            activityLogService.log(actorId, action, description, ip);
        }
    }

    private static String likePattern(String keyword) {
        String k = keyword == null ? "" : keyword.trim().toLowerCase();
        if (k.isEmpty()) {
            return "%";
        }
        return "%" + k.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_").replace("[", "\\[") + "%";
    }

    private static String limit(String s) {
        return s == null ? null : s.length() > 255 ? s.substring(0, 255) : s;
    }

    private static String str(BigDecimal v) {
        return v == null ? null : v.toPlainString();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static BusinessException bad(String m) {
        return new BusinessException(HttpStatus.BAD_REQUEST, m);
    }

    private static BusinessException conflict(String m) {
        return new BusinessException(HttpStatus.CONFLICT, m);
    }

    private record WorkflowDetails(Map<Integer, Integer> versions, Map<Integer, List<SignatureResponse>> signatures,
                                   Map<Integer, ContractChangeRequest> changeRequests) {}

    ContractResponse toResponse(RentalContract c) {
        return toResponse(c, workflowDetails(List.of(c)));
    }

    private WorkflowDetails workflowDetails(List<RentalContract> contracts) {
        var ids = contracts.stream().filter(c -> !"DRAFT".equals(c.getStatus()))
                .map(RentalContract::getContractId).toList();
        if (ids.isEmpty()) {
            return new WorkflowDetails(Map.of(), Map.of(), Map.of());
        }
        Map<Integer, Integer> versionNumbers = new HashMap<>();
        for (var version : versions.findLatestNumbers(ids)) {
            versionNumbers.put(version.getContractId(), version.getVersionNo());
        }
        Map<Integer, List<SignatureResponse>> signatureViews = new HashMap<>();
        for (var signature : signatures.findLatestContractSignatures(ids)) {
            signatureViews.computeIfAbsent(signature.getContract().getContractId(), id -> new ArrayList<>())
                    .add(SignatureResponse.from(signature));
        }
        Map<Integer, ContractChangeRequest> openRequests = new HashMap<>();
        for (var request : changeRequests.findByContractContractIdInAndStatusOrderByRequestIdDesc(ids, "OPEN")) {
            openRequests.putIfAbsent(request.getContract().getContractId(), request);
        }
        return new WorkflowDetails(versionNumbers, signatureViews, openRequests);
    }

    private static ContractResponse toResponse(RentalContract c, WorkflowDetails workflow) {
        Integer id = c.getContractId();
        return toResponse(c, workflow.versions().get(id), List.copyOf(workflow.signatures().getOrDefault(id, List.of())),
                workflow.changeRequests().get(id));
    }

    private static ContractResponse toResponse(RentalContract c, Integer version, List<SignatureResponse> signatures,
                                               ContractChangeRequest request) {
        var open = request == null ? null : new ChangeRequestResponse(request.getRequestId(), request.getVersionNo(),
                request.getClauseText(), request.getReason(), request.getCreatedAt());
        return new ContractResponse(c.getContractId(), c.getContractCode(), c.getRoom().getRoomId(),
                c.getRoom().getRoomCode(), c.getTenant().getTenantId(), c.getTenant().getFullName(),
                c.getTemplate() == null ? null : c.getTemplate().getTemplateId(), c.getStartDate(), c.getEndDate(),
                c.getMonthlyRentPrice(), c.getDepositAmount(), c.getPaymentCycleMonths(), c.getPaymentDueDay(),
                c.getPaymentMethod(), c.getLateFeePerDay(), c.getElectricTerms(), c.getWaterTerms(), c.getServiceTerms(),
                c.getDepositRefundConditions(),
                c.getDigitalSignatureUrl(), c.getPdfContractUrl(), c.getStatus(), c.getCreatedAt(),
                version, signatures, open);
    }

    static AdjustmentResponse toResponse(ContractAdjustment a) {
        return new AdjustmentResponse(a.getAdjustmentId(), a.getAdjustmentType(), a.getOldValue(), a.getNewValue(),
                a.getAdjustedBy() == null ? null : a.getAdjustedBy().getUserId(), a.getAdjustedAt());
    }
}
