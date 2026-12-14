package com.group7.minihouse.phi.service;

import com.group7.minihouse.chi.service.TenantService;
import com.group7.minihouse.shared.dto.PageResponse;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.ShortStayGuest;
import com.group7.minihouse.shared.entity.User;
import com.group7.minihouse.shared.entity.UserNotification;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.security.CurrentUser;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Khách lưu trú ngắn hạn (dưới 30 ngày) và việc nhắc người thuê tự đăng ký tạm trú.
 * Chủ trọ có việc GỬI thông báo lưu trú cho khách ghé; việc đăng ký tạm trú là của người thuê (điều khoản trong hợp đồng).
 */
@Service
public class ShortStayService {
    /** Từ 30 ngày trở lên là tạm trú: phải thêm làm người ở cùng, không ghi là khách ghé. */
    static final int MAX_NIGHTS = 29;
    private static final Set<String> LIVE = Set.of("ACTIVE", "EXPIRING_SOON", "EXPIRED");
    private static final Set<String> STAFF = Set.of("LANDLORD", "MANAGER", "CASHIER");

    private final EntityManager em;
    private final ActivityLogService audit;
    private final Clock clock;

    public ShortStayService(EntityManager em, ActivityLogService audit, Clock clock) {
        this.em = em;
        this.audit = audit;
        this.clock = clock;
    }

    public record CreateRequest(Integer contractId, String fullName, String identityNumber, String phoneNumber,
                                LocalDate arrivalDate, LocalDate departureDate) {}
    public record NoticeRequest(LocalDate notifiedOn, String note) {}
    public record CancelRequest(String reason) {}
    public record ReminderState(LocalDate remindedOn) {}

    public record GuestResponse(Integer guestId, Integer roomId, String roomCode, Integer contractId,
                                String contractCode, Integer tenantId, String tenantName, String fullName, String identityNumber,
                                String phoneNumber, LocalDate arrivalDate, LocalDate departureDate, int nights,
                                String source, String status, LocalDate notifiedOn, String notifiedNote,
                                boolean needsNotice, LocalDateTime createdAt, LocalDateTime cancelledAt) {
        static GuestResponse from(ShortStayGuest g, LocalDate today) {
            String status = g.getCancelledAt() != null ? "CANCELLED"
                    : g.getDepartureDate().isBefore(today) ? "ENDED"
                    : g.getArrivalDate().isAfter(today) ? "UPCOMING" : "STAYING";
            int nights = (int) ChronoUnit.DAYS.between(g.getArrivalDate(), g.getDepartureDate());
            boolean needsNotice = g.getCancelledAt() == null && g.getNotifiedOn() == null;
            RentalContract c = g.getContract();
            return new GuestResponse(g.getGuestId(), g.getRoom().getRoomId(), g.getRoom().getRoomCode(), c.getContractId(),
                    c.getContractCode(), c.getTenant().getTenantId(), c.getTenant().getFullName(),
                    g.getFullName(), g.getIdentityNumber(),
                    g.getPhoneNumber(), g.getArrivalDate(), g.getDepartureDate(), nights, g.getSource(), status,
                    g.getNotifiedOn(), g.getNotifiedNote(), needsNotice, g.getCreatedAt(), g.getCancelledAt());
        }
    }

    // ------------------------------------------------------------------ nhân viên

    @Transactional
    public GuestResponse createByStaff(CreateRequest req, AuthUser user, String ip) {
        Integer actor = requireStaff(user);
        if (req == null || req.contractId() == null) {
            throw bad("Chọn hợp đồng của phòng có khách ghé");
        }
        RentalContract contract = liveContract(req.contractId());
        LocalDate today = LocalDate.now(clock);
        ShortStayGuest g = build(req, contract, "STAFF", today.minusDays(7), today.plusDays(60));
        g.setCreatedByUser(actor);
        return save(g, actor, ip, today);
    }

    @Transactional(readOnly = true)
    public PageResponse<GuestResponse> search(Integer propertyId, Integer contractId, String filter, int page, int size) {
        LocalDate today = LocalDate.now(clock);
        String f = filter == null ? "ALL" : filter.trim().toUpperCase();
        String where = " where g.cancelledAt is null"
                + (propertyId == null ? "" : " and g.room.property.propertyId = :pid")
                + (contractId == null ? "" : " and g.contract.contractId = :cid")
                + switch (f) {
                    case "ACTIVE" -> " and g.departureDate >= :today";
                    case "PENDING_NOTICE" -> " and g.notifiedOn is null and g.departureDate >= :recent";
                    case "ALL" -> "";
                    default -> throw bad("Bộ lọc khách lưu trú không hợp lệ");
                };
        int s = size < 1 ? 20 : Math.min(size, 100);
        var data = em.createQuery("select g from ShortStayGuest g join fetch g.room join fetch g.contract c join fetch c.tenant"
                + where + " order by g.arrivalDate desc, g.guestId desc", ShortStayGuest.class);
        var count = em.createQuery("select count(g) from ShortStayGuest g" + where, Long.class);
        for (var q : List.of(data, count)) {
            if (propertyId != null) q.setParameter("pid", propertyId);
            if (contractId != null) q.setParameter("cid", contractId);
            if ("ACTIVE".equals(f)) q.setParameter("today", today);
            if ("PENDING_NOTICE".equals(f)) q.setParameter("recent", today.minusDays(30));
        }
        int p = Math.max(page, 0);
        data.setFirstResult(p * s).setMaxResults(s);
        var rows = data.getResultList().stream().map(g -> GuestResponse.from(g, today)).toList();
        return new PageResponse<>(new PageImpl<>(rows, PageRequest.of(p, s), count.getSingleResult()));
    }

    @Transactional
    public GuestResponse markNotified(Integer id, NoticeRequest req, AuthUser user, String ip) {
        Integer actor = requireStaff(user);
        ShortStayGuest g = lock(id);
        if (g.getCancelledAt() != null) {
            throw conflict("Lượt lưu trú này đã hủy");
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate on = req == null ? null : req.notifiedOn();
        if (on != null && on.isAfter(today)) {
            throw bad("Ngày thông báo không được ở tương lai");
        }
        String note = trimmed(req == null ? null : req.note());
        if (note != null && note.length() > 255) {
            throw bad("Ghi chú tối đa 255 ký tự");
        }
        g.setNotifiedOn(on);
        g.setNotifiedNote(on == null ? null : note);
        g.setNotifiedBy(on == null ? null : actor);
        audit.log(actor, on == null ? "UNDO_STAY_NOTICE" : "MARK_STAY_NOTICE",
                "Thông báo lưu trú cho khách " + g.getFullName() + " (phòng " + g.getRoom().getRoomCode() + ")"
                        + (on == null ? ": hoàn tác" : " ngày " + on), ip);
        return GuestResponse.from(g, today);
    }

    @Transactional
    public GuestResponse cancelByStaff(Integer id, CancelRequest req, AuthUser user, String ip) {
        Integer actor = requireStaff(user);
        return cancel(lock(id), req, actor, "Nhân viên", ip);
    }

    // ------------------------------------------------------------------ người thuê

    @Transactional
    public GuestResponse createByTenant(CreateRequest req, AuthUser user, String ip) {
        Integer tenantId = CurrentUser.requireTenantId(user);
        if (req == null) {
            throw bad("Nhập thông tin khách ghé");
        }
        RentalContract contract;
        if (req.contractId() != null) {
            contract = liveContract(req.contractId());
            if (!contract.getTenant().getTenantId().equals(tenantId)) {
                throw BusinessException.notFound("Hợp đồng");
            }
        } else {
            var mine = em.createQuery("select c from RentalContract c where c.tenant.tenantId = :t and c.status in :st"
                    + " order by c.contractId desc", RentalContract.class)
                    .setParameter("t", tenantId).setParameter("st", LIVE).getResultList();
            if (mine.isEmpty()) {
                throw conflict("Bạn chưa có hợp đồng đang thuê để báo khách ghé");
            }
            if (mine.size() > 1) {
                throw bad("Bạn đang thuê nhiều phòng, hãy chọn phòng có khách ghé");
            }
            contract = mine.get(0);
        }
        LocalDate today = LocalDate.now(clock);
        ShortStayGuest g = build(req, contract, "TENANT", today, today.plusDays(60));
        g.setCreatedByTenant(tenantId);
        Integer actor = user == null ? null : user.userId();
        return save(g, actor, ip, today);
    }

    @Transactional(readOnly = true)
    public List<GuestResponse> listOfTenant(AuthUser user) {
        Integer tenantId = CurrentUser.requireTenantId(user);
        LocalDate today = LocalDate.now(clock);
        return em.createQuery("select g from ShortStayGuest g join fetch g.room join fetch g.contract c join fetch c.tenant"
                + " where c.tenant.tenantId = :t and g.cancelledAt is null order by g.arrivalDate desc, g.guestId desc",
                ShortStayGuest.class).setParameter("t", tenantId).setMaxResults(100).getResultList().stream()
                .map(g -> GuestResponse.from(g, today)).toList();
    }

    @Transactional
    public GuestResponse cancelByTenant(Integer id, CancelRequest req, AuthUser user, String ip) {
        Integer tenantId = CurrentUser.requireTenantId(user);
        ShortStayGuest g = lock(id);
        if (!g.getContract().getTenant().getTenantId().equals(tenantId)) {
            throw BusinessException.notFound("Khách lưu trú");
        }
        if (g.getNotifiedOn() != null) {
            throw conflict("Chủ trọ đã thông báo lưu trú cho khách này, hãy báo chủ trọ nếu cần hủy");
        }
        return cancel(g, req, user.userId(), "Người thuê", ip);
    }

    // ------------------------------------------------------------------ nhắc đăng ký tạm trú

    @Transactional(readOnly = true)
    public ReminderState reminderState(Integer contractId) {
        return new ReminderState(contract(contractId).getResidenceRemindedOn());
    }

    /** Nhắc người thuê tự đăng ký tạm trú (hợp đồng cũ chưa có điều khoản): gửi thông báo trong ứng dụng và ghi ngày. */
    @Transactional
    public ReminderState remind(Integer contractId, AuthUser user, String ip) {
        Integer actor = requireStaff(user);
        RentalContract c = contract(contractId);
        em.lock(c, LockModeType.PESSIMISTIC_WRITE);
        LocalDate today = LocalDate.now(clock);
        if (c.getResidenceRemindedOn() != null && ChronoUnit.DAYS.between(c.getResidenceRemindedOn(), today) < 3) {
            throw conflict("Đã nhắc người thuê gần đây (" + c.getResidenceRemindedOn() + "), hãy nhắc lại sau ít nhất 3 ngày");
        }
        c.setResidenceRemindedOn(today);
        User tenantUser = em.createQuery("select u from User u where u.phoneNumber = :p", User.class)
                .setParameter("p", c.getTenant().getPhoneNumber().trim()).getResultList().stream().findFirst().orElse(null);
        if (tenantUser != null) {
            UserNotification n = new UserNotification();
            n.setUser(tenantUser);
            n.setTitle("Nhắc đăng ký tạm trú");
            n.setContent("Theo Luật Cư trú và hợp đồng thuê, bạn cần tự đăng ký tạm trú với công an nơi ở trong 30 ngày kể từ "
                    + "ngày đến ở, rồi báo lại cho chủ trọ.");
            n.setReferenceType("CONTRACT");
            n.setReferenceId(c.getContractId());
            n.setIsRead(false);
            n.setCreatedAt(LocalDateTime.now(clock));
            em.persist(n);
        }
        audit.log(actor, "REMIND_TEMP_RESIDENCE", "Nhắc đăng ký tạm trú hợp đồng " + c.getContractCode()
                + (tenantUser == null ? " (khách chưa có tài khoản, hãy nhắc trực tiếp)" : ""), ip);
        return new ReminderState(today);
    }

    // ------------------------------------------------------------------ nội bộ

    private ShortStayGuest build(CreateRequest req, RentalContract contract, String source, LocalDate earliest,
                                 LocalDate latest) {
        String name = trimmed(req.fullName());
        if (name == null || name.length() < 2 || name.length() > 100) {
            throw bad("Họ tên khách phải từ 2 đến 100 ký tự");
        }
        if (!TenantService.isValidIdentity(req.identityNumber())) {
            throw bad("Số CCCD của khách phải gồm 12 chữ số (CMND cũ 9 chữ số), không có chữ hay dấu cách");
        }
        String phone = trimmed(req.phoneNumber());
        if (phone != null && !phone.matches("[0-9+ ]{8,20}")) {
            throw bad("Số điện thoại khách không hợp lệ");
        }
        LocalDate arrival = req.arrivalDate();
        LocalDate departure = req.departureDate();
        if (arrival == null || departure == null) {
            throw bad("Nhập ngày khách đến và ngày khách đi");
        }
        if (departure.isBefore(arrival)) {
            throw bad("Ngày đi không được trước ngày đến");
        }
        if (arrival.isBefore(earliest) || arrival.isAfter(latest)) {
            throw bad("Ngày đến phải từ " + earliest + " đến " + latest);
        }
        long nights = ChronoUnit.DAYS.between(arrival, departure);
        if (nights > MAX_NIGHTS) {
            throw bad("Khách ở từ 30 ngày trở lên là tạm trú: hãy thêm họ vào mục Người ở cùng thay vì ghi khách ghé");
        }
        ShortStayGuest g = new ShortStayGuest();
        g.setRoom(contract.getRoom());
        g.setContract(contract);
        g.setFullName(name);
        g.setIdentityNumber(req.identityNumber().trim());
        g.setPhoneNumber(phone);
        g.setArrivalDate(arrival);
        g.setDepartureDate(departure);
        g.setSource(source);
        g.setCreatedAt(LocalDateTime.now(clock));
        return g;
    }

    private GuestResponse save(ShortStayGuest g, Integer actor, String ip, LocalDate today) {
        em.persist(g);
        audit.log(actor, "CREATE_SHORT_STAY", "Ghi khách lưu trú " + g.getFullName() + " phòng " + g.getRoom().getRoomCode()
                + " từ " + g.getArrivalDate() + " đến " + g.getDepartureDate() + " (" + g.getSource() + ")", ip);
        return GuestResponse.from(g, today);
    }

    private GuestResponse cancel(ShortStayGuest g, CancelRequest req, Integer actor, String who, String ip) {
        if (g.getCancelledAt() != null) {
            throw conflict("Lượt lưu trú này đã hủy");
        }
        String reason = trimmed(req == null ? null : req.reason());
        if (reason != null && reason.length() > 255) {
            throw bad("Lý do tối đa 255 ký tự");
        }
        g.setCancelledAt(LocalDateTime.now(clock));
        g.setCancelReason(reason);
        audit.log(actor, "CANCEL_SHORT_STAY", who + " hủy lượt lưu trú của " + g.getFullName() + " phòng "
                + g.getRoom().getRoomCode(), ip);
        return GuestResponse.from(g, LocalDate.now(clock));
    }

    private RentalContract liveContract(Integer id) {
        RentalContract c = contract(id);
        if (!LIVE.contains(c.getStatus())) {
            throw conflict("Chỉ ghi khách ghé cho hợp đồng đang thuê");
        }
        return c;
    }

    private RentalContract contract(Integer id) {
        RentalContract c = em.find(RentalContract.class, id);
        if (c == null) {
            throw BusinessException.notFound("Hợp đồng");
        }
        return c;
    }

    private ShortStayGuest lock(Integer id) {
        ShortStayGuest g = em.find(ShortStayGuest.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (g == null) {
            throw BusinessException.notFound("Khách lưu trú");
        }
        return g;
    }

    private static Integer requireStaff(AuthUser user) {
        if (user == null || STAFF.stream().noneMatch(user::hasRole)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "Không đủ quyền thực hiện thao tác này");
        }
        return user.userId();
    }

    private static String trimmed(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static BusinessException bad(String message) {
        return new BusinessException(message);
    }

    private static BusinessException conflict(String message) {
        return new BusinessException(HttpStatus.CONFLICT, message);
    }
}
