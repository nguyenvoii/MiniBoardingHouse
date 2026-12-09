package com.group7.minihouse.chi.service;

import com.group7.minihouse.chi.dto.BookingRequestDTO;
import com.group7.minihouse.chi.repository.BookingRequestRepository;
import com.group7.minihouse.chi.repository.RoomRepository;
import com.group7.minihouse.chi.repository.TenantRepository;
import com.group7.minihouse.shared.entity.BookingRequest;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.exception.BusinessException;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
@Transactional
public class BookingRequestService {

    private final BookingRequestRepository bookingRequestRepository;
    private final RoomRepository roomRepository;
    private final TenantRepository tenantRepository;
    private final EntityManager em;

    public BookingRequestService(BookingRequestRepository bookingRequestRepository,
                                 RoomRepository roomRepository,
                                 TenantRepository tenantRepository, EntityManager em) {
        this.bookingRequestRepository = bookingRequestRepository;
        this.roomRepository = roomRepository;
        this.tenantRepository = tenantRepository;
        this.em = em;
    }

    @Transactional(readOnly = true)
    public List<BookingRequestDTO.Response> getAll(String status) {
        List<BookingRequest> list = (status != null && !status.isBlank())
                ? bookingRequestRepository.findByStatusOrderByCreatedAtDesc(status.toUpperCase())
                : bookingRequestRepository.findAllByOrderByCreatedAtDesc();
        return list.stream().map(this::toResponse).collect(Collectors.toList());
    }

    public record AvailableRoom(Integer roomId, String roomCode, Integer maxOccupants) {}

    @Transactional(readOnly = true)
    public List<AvailableRoom> availableRooms() {
        LocalDateTime now = LocalDateTime.now();
        return em.createQuery("select r from Room r where r.status = 'VACANT' and not exists "
                        + "(select 1 from RentalContract c where c.room = r and c.status in :statuses)", Room.class)
                .setParameter("statuses", RoomContractOccupancy.STATUSES).getResultList().stream()
                .filter(room -> room.activeHold(now) == null)
                .map(room -> new AvailableRoom(room.getRoomId(), room.getRoomCode(), room.getMaxOccupants()))
                .toList();
    }

    public BookingRequestDTO.Response requestAsTenant(Integer tenantId, Integer roomId,
                                                       java.time.LocalDate startDate, Integer occupants) {
        if (roomId == null || startDate == null || occupants == null) {
            throw new BusinessException("Chọn phòng, ngày thuê và số người ở");
        }
        BookingRequestDTO.CreateRequest req = new BookingRequestDTO.CreateRequest();
        req.setTenantId(tenantId);
        req.setRoomId(roomId);
        req.setExpectedStartDate(startDate);
        req.setOccupantsCount(occupants);
        return create(req);
    }

    public BookingRequestDTO.Response create(BookingRequestDTO.CreateRequest req) {
        if (req.getRoomId() == null) throw new BusinessException("Chưa chọn phòng");
        if (req.getTenantId() == null) throw new BusinessException("Chưa chọn khách thuê");
        if (req.getExpectedStartDate() == null) throw new BusinessException("Chưa chọn ngày dự kiến dọn vào");

        if (req.getOccupantsCount() != null && req.getOccupantsCount() < 1) {
            throw new BusinessException("Số người ở phải từ 1 trở lên");
        }
        if (req.getDepositPaid() != null && req.getDepositPaid().signum() < 0) {
            throw new BusinessException("Tiền đặt cọc không được âm");
        }

        Room room = lockRoom(req.getRoomId());
        requireBookable(room, LocalDateTime.now());
        requireNoCompetingDeposit(room, null, req.getDepositPaid());
        Tenant tenant = tenantRepository.findById(req.getTenantId())
                .orElseThrow(() -> BusinessException.notFound("Khách thuê"));
        if (req.getOccupantsCount() != null && room.getMaxOccupants() != null
                && req.getOccupantsCount() > room.getMaxOccupants()) {
            throw new BusinessException("Phòng chỉ cho tối đa " + room.getMaxOccupants() + " người ở");
        }

        BookingRequest b = new BookingRequest();
        b.setRoom(room);
        b.setTenant(tenant);
        b.setExpectedStartDate(req.getExpectedStartDate());
        b.setOccupantsCount(req.getOccupantsCount() != null ? req.getOccupantsCount() : 1);
        b.setDepositPaid(req.getDepositPaid() != null ? req.getDepositPaid() : BigDecimal.ZERO);
        b.setStatus("PENDING");
        b.setCreatedAt(LocalDateTime.now());

        return toResponse(bookingRequestRepository.save(b));
    }

    // UC 37: Khách thuê tự gửi yêu cầu giữ chỗ trực tuyến
    public BookingRequestDTO.Response createPublicRequest(BookingRequestDTO.PublicCreateRequest req) {
        if (req.getRoomId() == null) throw new BusinessException("Vui lòng chọn phòng cần đặt");
        if (req.getFullName() == null || req.getFullName().isBlank()) throw new BusinessException("Vui lòng nhập họ và tên");
        if (req.getPhoneNumber() == null || req.getPhoneNumber().isBlank()) throw new BusinessException("Vui lòng nhập số điện thoại");
        if (req.getExpectedStartDate() == null) throw new BusinessException("Vui lòng chọn ngày dự kiến dọn vào ở");

        Room room = lockRoom(req.getRoomId());
        requireBookable(room, LocalDateTime.now());
        if (req.getExpectedStartDate().isBefore(java.time.LocalDate.now())) {
            throw new BusinessException("Ngày dự kiến thuê không được trước hôm nay");
        }
        if (req.getFullName().trim().length() > 100 || !req.getPhoneNumber().trim().matches("[+]?[0-9]{8,19}")) {
            throw new BusinessException("Kiểm tra họ tên và số điện thoại của khách");
        }
        int occupants = req.getOccupantsCount() == null ? 1 : req.getOccupantsCount();
        if (occupants < 1 || (room.getMaxOccupants() != null && occupants > room.getMaxOccupants())) {
            throw new BusinessException("Số người ở vượt giới hạn của phòng hoặc nhỏ hơn 1");
        }
        if (req.getDepositPaid() != null && req.getDepositPaid().signum() < 0) {
            throw new BusinessException("Tiền đặt cọc không được âm");
        }
        requireNoCompetingDeposit(room, null, req.getDepositPaid());
        Tenant tenant = tenantRepository.findByPhoneNumber(req.getPhoneNumber().trim()).orElse(null);
        if (tenant == null && req.getIdentityNumber() != null && !req.getIdentityNumber().isBlank()) {
            tenant = tenantRepository.findByIdentityNumber(req.getIdentityNumber().trim()).orElse(null);
        }

        if (tenant == null) {
            tenant = new Tenant();
            tenant.setFullName(req.getFullName().trim());
            tenant.setPhoneNumber(req.getPhoneNumber().trim());
            tenant.setEmail(req.getEmail());
            tenant.setIdentityNumber(req.getIdentityNumber() != null && !req.getIdentityNumber().isBlank()
                    ? req.getIdentityNumber().trim()
                    : ("TEMP-" + System.currentTimeMillis()));
            tenant.setIsVerified(false);
            tenant.setCreatedAt(LocalDateTime.now());
            tenant = tenantRepository.save(tenant);
        }

        BookingRequest b = new BookingRequest();
        b.setRoom(room);
        b.setTenant(tenant);
        b.setExpectedStartDate(req.getExpectedStartDate());
        b.setOccupantsCount(req.getOccupantsCount() != null ? req.getOccupantsCount() : 1);
        b.setDepositPaid(req.getDepositPaid() != null ? req.getDepositPaid() : BigDecimal.ZERO);
        b.setStatus("PENDING");
        b.setCreatedAt(LocalDateTime.now());

        return toResponse(bookingRequestRepository.save(b));
    }

    public void submitGuest(Integer roomId, String name, String phone, java.time.LocalDate start, Integer people) {
        String fullName = name == null ? "" : name.trim();
        String number = phone == null ? "" : phone.trim();
        if (roomId == null || fullName.isEmpty() || fullName.length() > 100
                || !number.matches("[+]?[0-9]{8,19}") || start == null
                || start.isBefore(java.time.LocalDate.now()) || people == null || people < 1) {
            throw new BusinessException("Kiểm tra phòng, họ tên, số điện thoại, ngày thuê và số người");
        }
        Room room = lockRoom(roomId);
        requireBookable(room, LocalDateTime.now());
        if (people > room.getMaxOccupants()) throw new BusinessException("Số người vượt sức chứa của phòng");
        if (bookingRequestRepository.existsByRoom_RoomIdAndGuestPhoneAndExpectedStartDateAndStatus(roomId, number, start, "PENDING")) {
            return;
        }
        BookingRequest booking = new BookingRequest();
        booking.setRoom(room);
        booking.setGuestName(fullName);
        booking.setGuestPhone(number);
        booking.setExpectedStartDate(start);
        booking.setOccupantsCount(people);
        booking.setDepositPaid(BigDecimal.ZERO);
        booking.setStatus("PENDING");
        booking.setCreatedAt(LocalDateTime.now());
        bookingRequestRepository.save(booking);
    }

    public BookingRequestDTO.Response approve(Integer bookingId, LocalDateTime holdUntil) {
        BookingRequest booking = bookingRequestRepository.findById(bookingId)
                .orElseThrow(() -> BusinessException.notFound("Yêu cầu đặt phòng"));
        LocalDateTime now = LocalDateTime.now();
        if (holdUntil == null || !holdUntil.isAfter(now)) throw new BusinessException("Chọn thời điểm hết hạn trong tương lai");
        requireStatus(booking, "duyệt", "PENDING");
        Room room = lockRoom(booking.getRoom().getRoomId());
        requireBookable(room, now);
        if (booking.getTenant() == null) {
            Tenant tenant = tenantRepository.findByPhoneNumber(booking.getGuestPhone()).orElseGet(() -> {
                Tenant guest = new Tenant();
                guest.setFullName(booking.getGuestName());
                guest.setPhoneNumber(booking.getGuestPhone());
                guest.setIdentityNumber("GUEST-" + booking.getBookingId());
                guest.setIsVerified(false);
                guest.setCreatedAt(now);
                return tenantRepository.save(guest);
            });
            booking.setTenant(tenant);
        }
        booking.setHoldUntil(holdUntil);
        booking.setStatus("APPROVED");
        room.setHeldBooking(booking);
        return toResponse(bookingRequestRepository.save(booking));
    }

    public BookingRequestDTO.Response approve(Integer bookingId) {
        BookingRequest b = bookingRequestRepository.findById(bookingId)
                .orElseThrow(() -> BusinessException.notFound("Yêu cầu đặt phòng"));
        requireStatus(b, "duyệt", "PENDING");
        if (b.getGuestPhone() != null && b.getTenant() == null) throw new BusinessException("Yêu cầu của khách cần thời điểm hết hạn giữ chỗ");
        Room room = lockRoom(b.getRoom().getRoomId());
        requireBookable(room, LocalDateTime.now());
        b.setStatus("APPROVED");
        return toResponse(bookingRequestRepository.save(b));
    }

    public BookingRequestDTO.Response reject(Integer bookingId, String reason) {
        return reject(bookingId, reason, null, null);
    }

    /** Chủ trọ từ chối: nếu đã nhận cọc thì phải hoàn lại, hoặc hoàn kèm khoản tương đương (Điều 328 Bộ luật Dân sự). */
    public BookingRequestDTO.Response reject(Integer bookingId, String reason, String outcome, String outcomeNote) {
        BookingRequest b = bookingRequestRepository.findById(bookingId)
                .orElseThrow(() -> BusinessException.notFound("Yêu cầu đặt phòng"));
        requireStatus(b, "từ chối", "PENDING");
        applyDepositOutcome(b, outcome, outcomeNote, java.util.Set.of("REFUNDED", "REFUNDED_WITH_PENALTY"),
                "Chủ trọ từ chối thì phải hoàn lại tiền cọc");
        b.setStatus("REJECTED");
        b.setRejectionReason(reason != null && !reason.isBlank() ? reason : "Không đủ điều kiện");
        return toResponse(bookingRequestRepository.save(b));
    }

    public BookingRequestDTO.Response updateDeposit(Integer bookingId, BigDecimal depositAmount) {
        BookingRequest b = bookingRequestRepository.findById(bookingId)
                .orElseThrow(() -> BusinessException.notFound("Yêu cầu đặt phòng"));
        requireStatus(b, "cập nhật tiền cọc", "PENDING", "APPROVED");
        if (b.getGuestPhone() != null && b.getTenant() == null) {
            throw new BusinessException("Duyệt yêu cầu của khách trước khi ghi nhận cọc");
        }
        if (depositAmount != null) {
            if (depositAmount.signum() < 0) {
                throw new BusinessException("Tiền đặt cọc không được âm");
            }
            requireNoCompetingDeposit(b.getRoom(), b.getBookingId(), depositAmount);
            b.setDepositPaid(depositAmount);
        }
        return toResponse(bookingRequestRepository.save(b));
    }

    public BookingRequestDTO.Response cancel(Integer bookingId) {
        return cancel(bookingId, null, null);
    }

    /** Hủy yêu cầu: khách bỏ thì thường mất cọc, chủ trọ hủy thì hoàn cọc (kèm khoản tương đương nếu hai bên không thỏa thuận khác). */
    public BookingRequestDTO.Response cancel(Integer bookingId, String outcome, String outcomeNote) {
        BookingRequest b = bookingRequestRepository.findById(bookingId)
                .orElseThrow(() -> BusinessException.notFound("Yêu cầu đặt phòng"));
        requireStatus(b, "hủy", "PENDING", "APPROVED");
        applyDepositOutcome(b, outcome, outcomeNote,
                java.util.Set.of("REFUNDED", "FORFEITED", "REFUNDED_WITH_PENALTY"), "Hủy yêu cầu thì cần xử lý tiền cọc");
        b.setStatus("CANCELLED");
        return toResponse(bookingRequestRepository.save(b));
    }

    /**
     * Một phòng chỉ nên nhận cọc của một người tại một thời điểm: nếu nhận cọc của người thứ hai mà chủ trọ phải từ
     * chối thì có thể phải hoàn cọc và trả thêm khoản tương đương (Điều 328 Bộ luật Dân sự).
     */
    private void requireNoCompetingDeposit(Room room, Integer bookingId, BigDecimal deposit) {
        if (deposit == null || deposit.signum() <= 0 || room == null) {
            return;
        }
        if (bookingRequestRepository.countOtherActive(room.getRoomId(), bookingId == null ? -1 : bookingId) > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "Phòng " + room.getRoomCode() + " đang có yêu cầu giữ chỗ khác "
                    + "chưa xử lý nên chưa nhận cọc thêm được. Hãy duyệt hoặc từ chối yêu cầu trước ở màn Phòng, mục Yêu cầu thuê phòng, "
                    + "rồi nhận cọc của người được chọn.");
        }
    }

    private static void applyDepositOutcome(BookingRequest b, String outcome, String note, java.util.Set<String> allowed,
                                            String why) {
        BigDecimal paid = b.getDepositPaid() == null ? BigDecimal.ZERO : b.getDepositPaid();
        if (paid.signum() <= 0) {
            return; // chưa nhận cọc thì không có gì để xử lý
        }
        if (outcome == null || !allowed.contains(outcome)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "Yêu cầu này đã nhận cọc " + paid.toBigInteger()
                    + " ₫. " + why + ": hãy chọn Hoàn lại cọc"
                    + (allowed.contains("FORFEITED") ? ", Tịch thu cọc (khách bỏ)" : "")
                    + " hoặc Hoàn cọc kèm khoản tương đương (chủ trọ từ chối).");
        }
        String text = note == null ? null : note.trim();
        if (text != null && text.length() > 255) {
            throw new BusinessException("Ghi chú xử lý cọc tối đa 255 ký tự. Hãy viết ngắn lại.");
        }
        b.setDepositOutcome(outcome);
        b.setDepositOutcomeNote(text == null || text.isEmpty() ? null : text);
        b.setDepositOutcomeAt(LocalDateTime.now());
    }

    private Room lockRoom(Integer roomId) {
        return roomRepository.lockForBooking(roomId).orElseThrow(() -> BusinessException.notFound("Phòng"));
    }

    private void requireBookable(Room room, LocalDateTime now) {
        if (RoomContractOccupancy.hasContract(em, room.getRoomId())) {
            throw new BusinessException(HttpStatus.CONFLICT, RoomContractOccupancy.OCCUPIED_MESSAGE);
        }
        if (!"VACANT".equals(room.getStatus()) || room.activeHold(now) != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "Phòng không trống hoặc đang được giữ chỗ");
        }
    }

    /** Chỉ cho phép chuyển trạng thái khi yêu cầu đang ở một trong các trạng thái hợp lệ. */
    private static void requireStatus(BookingRequest b, String action, String... allowed) {
        for (String a : allowed) {
            if (a.equals(b.getStatus())) {
                return;
            }
        }
        throw new BusinessException(HttpStatus.CONFLICT,
                "Không thể " + action + " yêu cầu đang ở trạng thái " + b.getStatus());
    }

    private BookingRequestDTO.Response toResponse(BookingRequest b) {
        BookingRequestDTO.Response r = new BookingRequestDTO.Response();
        r.setBookingId(b.getBookingId());
        if (b.getRoom() != null) {
            r.setRoomId(b.getRoom().getRoomId());
            r.setRoomCode(b.getRoom().getRoomCode());
        }
        if (b.getTenant() != null) {
            r.setTenantId(b.getTenant().getTenantId());
            r.setTenantName(b.getTenant().getFullName());
            r.setTenantPhone(b.getTenant().getPhoneNumber());
        }
        r.setExpectedStartDate(b.getExpectedStartDate());
        r.setOccupantsCount(b.getOccupantsCount());
        r.setDepositPaid(b.getDepositPaid());
        r.setStatus(b.getStatus());
        r.setRejectionReason(b.getRejectionReason());
        r.setDepositOutcome(b.getDepositOutcome());
        r.setDepositOutcomeNote(b.getDepositOutcomeNote());
        r.setDepositOutcomeAt(b.getDepositOutcomeAt());
        r.setCreatedAt(b.getCreatedAt());
        if (b.getTenant() == null) {
            r.setTenantName(b.getGuestName());
            r.setTenantPhone(b.getGuestPhone());
        }
        r.setHoldUntil(b.getHoldUntil());
        return r;
    }
}
