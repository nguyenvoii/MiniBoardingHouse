package com.group7.minihouse.viet.service;

import com.group7.minihouse.phi.repository.FeeItemRepository;
import com.group7.minihouse.phi.service.BillingService;
import com.group7.minihouse.shared.dto.PageResponse;
import com.group7.minihouse.shared.entity.Invoice;
import com.group7.minihouse.shared.entity.MaintenanceLog;
import com.group7.minihouse.shared.entity.MaintenanceRequest;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.entity.User;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.storage.FileStorage;
import com.group7.minihouse.viet.dto.MaintenanceDtos;
import com.group7.minihouse.viet.dto.MaintenanceDtos.AssignRequest;
import com.group7.minihouse.viet.dto.MaintenanceDtos.CreateMaintenanceRequest;
import com.group7.minihouse.viet.dto.MaintenanceDtos.InvoiceAdjustmentRequest;
import com.group7.minihouse.viet.dto.MaintenanceDtos.InvoiceAdjustmentResponse;
import com.group7.minihouse.viet.dto.MaintenanceDtos.MaintenanceResponse;
import com.group7.minihouse.viet.dto.MaintenanceDtos.RatingRequest;
import com.group7.minihouse.viet.dto.MaintenanceDtos.ResolveRequest;
import com.group7.minihouse.viet.dto.MaintenanceDtos.SetChargeRequest;
import com.group7.minihouse.viet.repository.IncidentCategoryRepository;
import com.group7.minihouse.viet.repository.MaintenanceLogRepository;
import com.group7.minihouse.viet.repository.MaintenanceRequestRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * UC110-115: su co / yeu cau sua chua. Luong: OPEN -> ASSIGNED (phan cong) -> IN_PROGRESS -> RESOLVED
 * (nhap chi phi, ghi chu) -> CLOSED (xac nhan hoan tat). Nguoi thue danh gia (1-5 sao) sau khi RESOLVED/CLOSED.
 * UC110 (mat dien/nuoc) va UC111 (kiem tra cong to) la cac nhom su co (category) do UC113 quan ly.
 * UC111 co them buoc dieu chinh hoa don: sau khi su co xu ly xong, nhan vien giam tien hoa don bi tinh sai.
 */
@Service
public class MaintenanceService {

    static final Set<String> STATUSES = Set.of("OPEN", "ASSIGNED", "IN_PROGRESS", "RESOLVED", "CLOSED", "REJECTED");
    static final Set<String> PRIORITIES = Set.of("LOW", "NORMAL", "URGENT");
    private static final Set<String> CHARGE_TARGETS = Set.of("LANDLORD", "TENANT", "UNDECIDED");

    public static final String PHOTO_ROUTE = "/api/auth/maintenance-photos";
    private static final String PHOTO_FOLDER = "maintenance";

    @PersistenceContext
    private EntityManager em;

    private final MaintenanceRequestRepository requestRepository;
    private final MaintenanceLogRepository logRepository;
    private final IncidentCategoryRepository categoryRepository;
    private final TenantRoomResolver tenantRoomResolver;
    private final NotificationSender notificationSender;
    private final FileStorage storage;
    private final RepairPriceService repairPrices;
    private final FeeItemRepository feeItems;
    private final BillingService billingService;
    private final Clock clock;

    public MaintenanceService(MaintenanceRequestRepository requestRepository, MaintenanceLogRepository logRepository,
                              IncidentCategoryRepository categoryRepository, TenantRoomResolver tenantRoomResolver,
                              NotificationSender notificationSender, FileStorage storage, RepairPriceService repairPrices,
                              FeeItemRepository feeItems, BillingService billingService, Clock clock) {
        this.requestRepository = requestRepository;
        this.logRepository = logRepository;
        this.categoryRepository = categoryRepository;
        this.tenantRoomResolver = tenantRoomResolver;
        this.notificationSender = notificationSender;
        this.storage = storage;
        this.repairPrices = repairPrices;
        this.feeItems = feeItems;
        this.billingService = billingService;
        this.clock = clock;
    }

    /** tenantFromToken != null: nguoi thue tu gui (phong suy ra tu hop dong); null: nhan vien ghi nhan ho. */
    @Transactional
    public MaintenanceResponse create(CreateMaintenanceRequest req, Integer tenantFromToken) {
        return create(req, tenantFromToken, null);
    }

    @Transactional
    public MaintenanceResponse create(CreateMaintenanceRequest req, Integer tenantFromToken, byte[] photo) {
        if (req == null) {
            throw new BusinessException("Thiếu nội dung yêu cầu");
        }
        String category = VietSupport.requireText(req.category(), "nhóm sự cố").toUpperCase(Locale.ROOT);
        String priority = VietSupport.enumOrNull(req.priority(), PRIORITIES, "mức độ");
        if (categoryRepository.findActive(category, "INCIDENT").isEmpty()) {
            throw new BusinessException("Nhóm sự cố \"" + category + "\" không tồn tại hoặc đã tắt");
        }
        var pricedItems = repairPrices.snapshot(category, req.items());
        String description = VietSupport.blankToNull(req.description());
        if (description == null) {
            if (pricedItems.isEmpty()) throw new BusinessException("Nhập mô tả sự cố");
            description = String.join(", ", pricedItems.stream().map(RepairPriceService.PricedItem::name).toList());
        }
        Room room;
        Tenant tenant = null;
        if (tenantFromToken != null) {
            room = tenantRoomResolver.resolveRoom(tenantFromToken, req.roomId());
            tenant = em.getReference(Tenant.class, tenantFromToken);
        } else {
            if (req.roomId() == null) {
                throw new BusinessException("Chọn phòng cần sửa chữa");
            }
            room = em.find(Room.class, req.roomId());
            if (room == null) {
                throw BusinessException.notFound("Phòng");
            }
            if (req.tenantId() != null) {
                tenant = em.find(Tenant.class, req.tenantId());
                if (tenant == null) {
                    throw BusinessException.notFound("Khách thuê");
                }
            }
        }
        MaintenanceRequest r = new MaintenanceRequest();
        r.setRoom(room);
        r.setTenant(tenant);
        r.setCategory(category);
        r.setPricedItems(MaintenanceDtos.storePricedItems(pricedItems));
        r.setDescription(description);
        String photoUrl = VietSupport.blankToNull(req.issuePhotoUrl());
        if (photo != null) {
            String name = storage.saveImage(PHOTO_FOLDER, photo, 5L * 1024 * 1024);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        storage.delete(PHOTO_FOLDER, name);
                    }
                }
            });
            photoUrl = PHOTO_ROUTE + "/" + name;
        } else if (photoUrl != null && photoUrl.regionMatches(true, 0, PHOTO_ROUTE + "/", 0, PHOTO_ROUTE.length() + 1)) {
            throw new BusinessException("Hãy tải tệp ảnh lên cùng yêu cầu");
        }
        r.setIssuePhotoUrl(photoUrl);
        r.setPriority(priority == null ? "NORMAL" : priority);
        r.setStatus("OPEN");
        r.setCreatedAt(LocalDateTime.now());
        return MaintenanceResponse.from(requestRepository.save(r), null, false);
    }

    @Transactional(readOnly = true)
    public Path photo(String name, Integer tenantId) {
        MaintenanceRequest request = requestRepository.findFirstByIssuePhotoUrl(PHOTO_ROUTE + "/" + name)
                .orElseThrow(() -> BusinessException.notFound("Ảnh sự cố"));
        if (tenantId != null && (request.getTenant() == null || !tenantId.equals(request.getTenant().getTenantId()))) {
            throw BusinessException.notFound("Ảnh sự cố");
        }
        return storage.find(PHOTO_FOLDER, name).orElseThrow(() -> BusinessException.notFound("Ảnh sự cố"));
    }

    @Transactional(readOnly = true)
    public PageResponse<MaintenanceResponse> search(String status, String priority, String category, Integer roomId,
                                                    int page, int size) {
        String st = VietSupport.enumOrNull(status, STATUSES, "status");
        String pr = VietSupport.enumOrNull(priority, PRIORITIES, "mức độ");
        String cat = VietSupport.blankToNull(category);
        return new PageResponse<>(requestRepository
                .search(st, pr, cat == null ? null : cat.toUpperCase(), roomId,
                        VietSupport.page(page, size, Sort.by(Sort.Direction.DESC, "createdAt")))
                .map(r -> response(r, latestLog(r.getRequestId()))));
    }

    @Transactional(readOnly = true)
    public MaintenanceResponse get(Integer id) {
        MaintenanceRequest r = find(id);
        return response(r, latestLog(id));
    }

    @Transactional(readOnly = true)
    public List<MaintenanceResponse> mine(Integer tenantId) {
        return requestRepository.findByTenant_TenantIdOrderByCreatedAtDesc(tenantId).stream()
                .map(r -> response(r, latestLog(r.getRequestId()))).toList();
    }

    /** UC114: phan cong nhan vien xu ly. Co the phan cong lai khi chua RESOLVED. */
    @Transactional
    public MaintenanceResponse assign(Integer id, AssignRequest req) {
        MaintenanceRequest r = findForUpdate(id);
        if ("REJECTED".equals(r.getStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Không thể phân công yêu cầu đã từ chối");
        }
        if (Set.of("RESOLVED", "CLOSED").contains(r.getStatus())) {
            throw new BusinessException("Sự cố đã xử lý xong, không thể phân công");
        }
        if (req == null || req.staffId() == null) {
            throw new BusinessException("Thiếu staffId");
        }
        User staff = em.find(User.class, req.staffId());
        if (staff == null) {
            throw BusinessException.notFound("Nhân viên");
        }
        // L12: chi phan cong cho nhan vien dang hoat dong (khong phai nguoi thue, khong phai tai khoan da khoa)
        if (!"ACTIVE".equals(staff.getStatus()) || em.createQuery("select ur.role.roleCode from UserRole ur "
                + "where ur.user.userId = :u and ur.role.roleCode in ('LANDLORD','MANAGER','CASHIER','METER_READER')")
                .setParameter("u", staff.getUserId()).getResultList().isEmpty()) {
            throw new BusinessException("Chỉ phân công cho nhân viên đang hoạt động");
        }
        MaintenanceLog log = logRepository.findFirstByRequest_RequestIdOrderByMaintenanceLogIdDesc(id)
                .orElseGet(MaintenanceLog::new);
        log.setRequest(r);
        log.setAssignedStaff(staff);
        logRepository.save(log);
        if ("OPEN".equals(r.getStatus())) {
            r.setStatus("ASSIGNED");
            requestRepository.save(r);
        }
        return response(r, log);
    }

    /** UC114: bat dau xu ly. */
    @Transactional
    public MaintenanceResponse start(Integer id) {
        MaintenanceRequest r = findForUpdate(id);
        if (!"ASSIGNED".equals(r.getStatus())) {
            throw new BusinessException("Chỉ bắt đầu xử lý được sự cố đã phân công (ASSIGNED)");
        }
        r.setStatus("IN_PROGRESS");
        return response(requestRepository.save(r), latestLog(id));
    }

    /** UC114: cap nhat chi phi va ket qua xu ly -> RESOLVED. */
    @Transactional
    public MaintenanceResponse resolve(Integer id, ResolveRequest req) {
        MaintenanceRequest r = findForUpdate(id);
        if (!Set.of("ASSIGNED", "IN_PROGRESS").contains(r.getStatus())) {
            throw new BusinessException("Chỉ hoàn tất được sự cố đang ASSIGNED hoặc IN_PROGRESS");
        }
        BigDecimal cost = req == null || req.repairCost() == null ? BigDecimal.ZERO : req.repairCost();
        if (cost.signum() < 0) {
            throw new BusinessException("Chi phí sửa chữa không được âm");
        }
        VietSupport.validateMoneyPrecision(cost, "Chi phí sửa chữa");
        MaintenanceLog log = logRepository.findFirstByRequest_RequestIdOrderByMaintenanceLogIdDesc(id)
                .orElseThrow(() -> new BusinessException("Chưa phân công nhân viên xử lý"));
        log.setRepairCost(cost);
        log.setResolutionNotes(req == null ? null : VietSupport.blankToNull(req.resolutionNotes()));
        log.setCompletedAt(LocalDateTime.now());
        logRepository.save(log);
        r.setStatus("RESOLVED");
        if ("UNDECIDED".equals(r.getChargeTo())) {
            r.setChargeTo(defaultChargeTo(r));
        }
        requestRepository.save(r);
        return response(r, log);
    }

    /** UC114: chu tro/quan ly xac nhan hoan tat -> CLOSED. */
    @Transactional
    public MaintenanceResponse close(Integer id) {
        MaintenanceRequest r = findForUpdate(id);
        if (!"RESOLVED".equals(r.getStatus())) {
            throw new BusinessException("Chỉ đóng được sự cố đã RESOLVED");
        }
        r.setStatus("CLOSED");
        return response(requestRepository.save(r), latestLog(id));
    }

    @Transactional
    public MaintenanceResponse reject(Integer id, String reason, Integer actorId) {
        MaintenanceRequest request = findForUpdate(id);
        if (!Set.of("OPEN", "ASSIGNED").contains(request.getStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Chỉ từ chối được yêu cầu mới hoặc đã phân công");
        }
        String note = VietSupport.blankToNull(reason);
        if (note == null || note.length() < 10 || note.length() > 255) {
            throw new BusinessException("Lý do từ chối phải từ 10 đến 255 ký tự");
        }
        request.setStatus("REJECTED");
        request.setRejectReason(note);
        return response(request, latestLog(id));
    }

    @Transactional
    public MaintenanceResponse setCharge(Integer id, SetChargeRequest req, Integer actorId) {
        MaintenanceRequest request = findForUpdate(id);
        if (!Set.of("OPEN", "ASSIGNED", "IN_PROGRESS", "RESOLVED", "CLOSED").contains(request.getStatus())
                || request.getChargeConfirmedAt() != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "Không thể đổi bên chịu phí ở trạng thái hiện tại");
        }
        String chargeTo = req == null ? null : req.chargeTo();
        if (chargeTo == null || !CHARGE_TARGETS.contains(chargeTo)) {
            throw new BusinessException("Bên chịu phí phải là LANDLORD, TENANT hoặc UNDECIDED");
        }
        String reason = VietSupport.blankToNull(req.reason());
        if (!chargeTo.equals(defaultChargeTo(request)) && (reason == null || reason.length() < 10)) {
            throw new BusinessException("Lý do đổi bên chịu phí phải có ít nhất 10 ký tự");
        }
        if (reason != null && reason.length() > 255) {
            throw new BusinessException("Lý do đổi bên chịu phí tối đa 255 ký tự");
        }
        request.setChargeTo(chargeTo);
        request.setChargeReason(reason);
        return response(request, latestLog(id));
    }

    @Transactional
    public MaintenanceResponse confirmCharge(Integer id, Integer actorId) {
        MaintenanceRequest request = find(id);
        em.lock(request.getRoom().getProperty(), LockModeType.PESSIMISTIC_WRITE);
        em.refresh(request, LockModeType.PESSIMISTIC_WRITE);
        if (request.getChargeConfirmedAt() != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "Khoản sửa chữa đã được xác nhận");
        }
        if (!"TENANT".equals(request.getChargeTo()) || !Set.of("RESOLVED", "CLOSED").contains(request.getStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Chỉ xác nhận khoản khách chịu sau khi sửa chữa xong");
        }
        MaintenanceLog log = latestLog(id);
        if (log == null || log.getRepairCost() == null || log.getRepairCost().signum() <= 0) {
            throw new BusinessException("Chi phí sửa chữa phải lớn hơn 0");
        }
        if (actorId == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "Không xác định được người xác nhận");
        }
        request.setChargeConfirmedBy(em.getReference(User.class, actorId));
        request.setChargeConfirmedAt(LocalDateTime.now(clock));
        billingService.addRepairCharge(id, actorId);
        if (!billingService.willBeCharged(id)) {
            // Rollback xác nhận: không có hợp đồng đúng khách + phòng để thu, nếu im lặng khoản sẽ không bao giờ lên hóa đơn
            throw new BusinessException(HttpStatus.CONFLICT,
                    "Không có hợp đồng đang hiệu lực của đúng khách và phòng này để tính khoản sửa chữa");
        }
        return response(request, log);
    }

    private static String defaultChargeTo(MaintenanceRequest request) {
        var payers = MaintenanceDtos.readPricedItems(request.getPricedItems()).stream()
                .map(RepairPriceService.PricedItem::payer).distinct().toList();
        if (payers.equals(List.of("TENANT")) || payers.equals(List.of("LANDLORD"))) {
            return payers.get(0);
        }
        return "UNDECIDED";
    }

    private MaintenanceResponse response(MaintenanceRequest request, MaintenanceLog log) {
        return MaintenanceResponse.from(request, log, feeItems.existsBySourceRequestId(request.getRequestId()));
    }

    /**
     * UC111: dieu chinh (giam) tien hoa don sau khi kiem tra cong to/dong ho nuoc. Chi lam khi su co da
     * RESOLVED/CLOSED, hoa don phai cua dung phong, chua PAID/CANCELLED, so tien giam khong qua so con no.
     * Ghi lai vao ghi chu xu ly cua su co va thong bao cho khach thue.
     */
    @Transactional
    public InvoiceAdjustmentResponse adjustInvoice(Integer id, InvoiceAdjustmentRequest req) {
        MaintenanceRequest r = find(id);
        if (!Set.of("RESOLVED", "CLOSED").contains(r.getStatus())) {
            throw new BusinessException("Chỉ điều chỉnh hóa đơn sau khi sự cố đã được xử lý xong (RESOLVED/CLOSED)");
        }
        if (req == null || req.invoiceId() == null) {
            throw new BusinessException("Thiếu invoiceId");
        }
        BigDecimal reduce = req.reduceAmount();
        if (reduce == null || reduce.signum() <= 0) {
            throw new BusinessException("Số tiền giảm phải lớn hơn 0");
        }
        if (reduce.stripTrailingZeros().scale() > 2) {
            throw new BusinessException("Số tiền giảm chỉ được có tối đa 2 chữ số thập phân");
        }
        String reason = VietSupport.requireText(req.reason(), "ly do dieu chinh");
        Invoice inv = em.find(Invoice.class, req.invoiceId(), jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        if (inv == null) {
            throw BusinessException.notFound("Hóa đơn");
        }
        if (!inv.getCalculatedFee().getRoom().getRoomId().equals(r.getRoom().getRoomId())) {
            throw new BusinessException("Hóa đơn không thuộc phòng của sự cố này");
        }
        if (r.getTenant() != null
                && (inv.getTenant() == null || !r.getTenant().getTenantId().equals(inv.getTenant().getTenantId()))) {
            throw new BusinessException("Hóa đơn không thuộc khách thuê của sự cố này");
        }
        if (Set.of("PAID", "CANCELLED").contains(inv.getPaymentStatus())) {
            throw new BusinessException("Không điều chỉnh được hóa đơn đã thanh toán hoặc đã hủy");
        }
        BigDecimal paid = VietSupport.nz(inv.getPaidAmount());
        BigDecimal oldTotal = VietSupport.nz(inv.getTotalAmount());
        BigDecimal remaining = oldTotal.subtract(paid);
        if (reduce.compareTo(remaining) > 0) {
            throw new BusinessException("Số tiền giảm vượt quá số còn nợ của hóa đơn (" + remaining + ")");
        }
        BigDecimal newTotal = oldTotal.subtract(reduce);
        // M14/M16: tong + dong chi tiet + trang thai di qua mot noi duy nhat (InvoiceBalanceCalculator)
        new com.group7.minihouse.toan.service.InvoiceBalanceCalculator()
                .setTotalAndSync(em, inv, newTotal, reason, java.time.LocalDate.now());
        MaintenanceLog log = logRepository.findFirstByRequest_RequestIdOrderByMaintenanceLogIdDesc(id)
                .orElseThrow(() -> new BusinessException("Sự cố chưa có nhật ký xử lý"));
        String note = "[Điều chỉnh hóa đơn " + inv.getInvoiceCode() + ": giam " + reduce + ", ly do: " + reason + "]";
        String old = log.getResolutionNotes();
        log.setResolutionNotes(old == null || old.isBlank() ? note : old + " " + note);
        logRepository.save(log);
        if (inv.getTenant() != null) {
            notificationSender.notifyTenant(inv.getTenant().getTenantId(), "INVOICE_ADJUSTED",
                    "Hóa đơn được điều chỉnh",
                    "Hóa đơn {{invoice}} đã được giảm {{amount}} đ sau khi kiểm tra. Lý do: {{reason}}",
                    Map.of("invoice", inv.getInvoiceCode(), "amount", reduce.toPlainString(), "reason", reason),
                    "INVOICE", inv.getInvoiceId());
        }
        return new InvoiceAdjustmentResponse(id, inv.getInvoiceId(), inv.getInvoiceCode(), oldTotal, newTotal, paid,
                newTotal.subtract(paid), inv.getPaymentStatus());
    }

    /** UC115: nguoi thue danh gia chat luong xu ly (chi su co cua chinh minh, 1 lan). */
    @Transactional
    public MaintenanceResponse rate(Integer id, Integer tenantId, RatingRequest req) {
        MaintenanceRequest r = find(id);
        if (r.getTenant() == null || !r.getTenant().getTenantId().equals(tenantId)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "Chỉ được đánh giá sự cố do chính bạn gửi");
        }
        if (!Set.of("RESOLVED", "CLOSED").contains(r.getStatus())) {
            throw new BusinessException("Chỉ đánh giá được sau khi sự cố đã xử lý xong");
        }
        if (req == null || req.rating() == null || req.rating() < 1 || req.rating() > 5) {
            throw new BusinessException("Điểm đánh giá phải từ 1 đến 5");
        }
        MaintenanceLog log = logRepository.findFirstByRequest_RequestIdOrderByMaintenanceLogIdDesc(id)
                .orElseThrow(() -> new BusinessException("Sự cố chưa có kết quả xử lý"));
        if (log.getTenantRating() != null) {
            throw new BusinessException("Bạn đã đánh giá sự cố này rồi");
        }
        log.setTenantRating(req.rating());
        logRepository.save(log);
        return response(r, log);
    }

    private MaintenanceLog latestLog(Integer requestId) {
        return logRepository.findFirstByRequest_RequestIdOrderByMaintenanceLogIdDesc(requestId).orElse(null);
    }

    private MaintenanceRequest find(Integer id) {
        return requestRepository.findById(id).orElseThrow(() -> BusinessException.notFound("Yêu cầu sửa chữa"));
    }

    private MaintenanceRequest findForUpdate(Integer id) {
        return requestRepository.findByIdForUpdate(id)
                .orElseThrow(() -> BusinessException.notFound("Yêu cầu sửa chữa"));
    }
}
