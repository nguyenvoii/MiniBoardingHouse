package com.group7.minihouse.chi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.group7.minihouse.phi.service.ActivityLogService;
import com.group7.minihouse.chi.dto.BookingRequestDTO;
import com.group7.minihouse.chi.dto.CheckinInspectionDTO;
import com.group7.minihouse.chi.dto.ContractTemplateDTO;
import com.group7.minihouse.chi.dto.RoomDTO;
import com.group7.minihouse.chi.dto.RoomFurnishingDTO;
import com.group7.minihouse.chi.dto.RoomMediaDTO;
import com.group7.minihouse.chi.dto.TenantVehicleDTO;
import com.group7.minihouse.chi.repository.BookingRequestRepository;
import com.group7.minihouse.chi.repository.CheckinInspectionRepository;
import com.group7.minihouse.chi.repository.ContractTemplateRepository;
import com.group7.minihouse.chi.repository.PropertyFloorRepository;
import com.group7.minihouse.chi.repository.RoomEquipmentRequestRepository;
import com.group7.minihouse.chi.repository.RoomMediaRepository;
import com.group7.minihouse.chi.repository.RoomRepository;
import com.group7.minihouse.chi.repository.TenantIdCardRepository;
import com.group7.minihouse.chi.repository.TenantRepository;
import com.group7.minihouse.chi.repository.TenantVehicleRepository;
import com.group7.minihouse.chi.repository.RoomResidentRepository;
import com.group7.minihouse.shared.entity.BookingRequest;
import com.group7.minihouse.shared.entity.ContractTemplate;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.PropertyFloor;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.RoomEquipmentRequest;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.storage.FileStorage;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;

/** Kiểm tra các lỗi đã sửa khi rà soát code của Chi (dữ liệu vào sai phải bị từ chối bằng lỗi 4xx, không thành lỗi 500). */
class ChiServicesTest {

    private static final Set<String> OCCUPYING_CONTRACT_STATUSES = Set.of("DRAFT", "PENDING_TENANT_SIGN",
            "CHANGE_REQUESTED", "PENDING_LANDLORD_SIGN", "ACTIVE", "EXPIRING_SOON", "EXPIRED");

    // ------------------------------------------------------------------ helpers

    private static TypedQuery<Long> longQuery(EntityManager em, long result) {
        @SuppressWarnings("unchecked")
        TypedQuery<Long> q = mock(TypedQuery.class);
        when(q.setParameter(anyString(), any())).thenReturn(q);
        when(q.getSingleResult()).thenReturn(result);
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(q);
        return q;
    }

    private static Room room(int id) {
        Room r = new Room();
        r.setRoomId(id);
        r.setRoomCode("P" + id);
        r.setMaxOccupants(2);
        return r;
    }

    private static Tenant tenant(int id) {
        Tenant t = new Tenant();
        t.setTenantId(id);
        t.setFullName("Khach " + id);
        return t;
    }

    // ------------------------------------------------------------------ TenantService: xe

    private TenantService tenantService(TenantVehicleRepository vehicles, TenantRepository tenants) {
        return new TenantService(tenants, mock(TenantIdCardRepository.class), vehicles,
                mock(RoomResidentRepository.class), mock(RoomRepository.class),
                mock(com.group7.minihouse.chi.repository.ResidentStayHistoryRepository.class));
    }

    /** M9: PUT chi gui ho ten khong duoc xoa trang cac truong con lai. */
    @Test
    void updateTenantKeepsFieldsThatWereNotSent() {
        TenantRepository tenants = mock(TenantRepository.class);
        com.group7.minihouse.shared.entity.Tenant t = new com.group7.minihouse.shared.entity.Tenant();
        t.setTenantId(1);
        t.setFullName("A");
        t.setPhoneNumber("0900000001");
        t.setIdentityNumber("0123456789");
        t.setEmail("a@x.vn");
        t.setPermanentAddress("Ha Noi");
        t.setOccupation("SV");
        org.mockito.Mockito.when(tenants.findById(1)).thenReturn(java.util.Optional.of(t));
        org.mockito.Mockito.when(tenants.save(org.mockito.ArgumentMatchers.any())).thenAnswer(i -> i.getArgument(0));
        com.group7.minihouse.chi.dto.TenantDTO.CreateRequest req = new com.group7.minihouse.chi.dto.TenantDTO.CreateRequest();
        req.setFullName("Nguyen Van A");
        tenantService(mock(TenantVehicleRepository.class), tenants).updateTenant(1, req);
        assertEquals("Nguyen Van A", t.getFullName());
        assertEquals("a@x.vn", t.getEmail());
        assertEquals("Ha Noi", t.getPermanentAddress());
        assertEquals("SV", t.getOccupation());
    }

    private static TenantVehicleDTO.CreateRequest vehicleReq(String plate, String type) {
        TenantVehicleDTO.CreateRequest r = new TenantVehicleDTO.CreateRequest();
        r.setTenantId(1);
        r.setLicensePlate(plate);
        r.setVehicleType(type);
        return r;
    }

    @Test
    void addVehicleRejectsUnknownTypeInsteadOfBreakingDbCheck() {
        TenantService s = tenantService(mock(TenantVehicleRepository.class), mock(TenantRepository.class));
        assertThrows(BusinessException.class, () -> s.addVehicle(vehicleReq("59A1-1", "Tàu thủy")));
    }

    @Test
    void addVehicleRejectsBlankPlate() {
        TenantService s = tenantService(mock(TenantVehicleRepository.class), mock(TenantRepository.class));
        assertThrows(BusinessException.class, () -> s.addVehicle(vehicleReq("  ", "MOTORBIKE")));
    }

    @Test
    void addVehicleDuplicatePlateIsConflict() {
        TenantVehicleRepository vehicles = mock(TenantVehicleRepository.class);
        TenantRepository tenants = mock(TenantRepository.class);
        when(tenants.findById(1)).thenReturn(Optional.of(tenant(1)));
        when(vehicles.existsByLicensePlateIgnoreCase("59A1-1")).thenReturn(true);
        BusinessException e = assertThrows(BusinessException.class,
                () -> tenantService(vehicles, tenants).addVehicle(vehicleReq("59a1-1", "MOTORBIKE")));
        assertEquals(HttpStatus.CONFLICT, e.getStatus());
    }

    @Test
    void vehicleTypeDefaultsAndAcceptsVietnameseNames() {
        assertEquals("MOTORBIKE", TenantService.normalizeVehicleType(null));
        assertEquals("MOTORBIKE", TenantService.normalizeVehicleType("Xe máy"));
        assertEquals("ELECTRIC_BIKE", TenantService.normalizeVehicleType("xe điện"));
        assertEquals("CAR", TenantService.normalizeVehicleType("car"));
    }

    // ------------------------------------------------------------------ RoomService: trạng thái

    private RoomService roomService(RoomRepository rooms, EntityManager em) {
        return new RoomService(rooms, mock(PropertyFloorRepository.class), em, mock(RoomFurnishingService.class), mock(ActivityLogService.class));
    }

    @Test
    void roomStatusMustBeKnownValue() {
        RoomService s = roomService(mock(RoomRepository.class), mock(EntityManager.class));
        assertThrows(BusinessException.class, () -> s.updateRoomStatus(1, "BROKEN"));
        assertThrows(BusinessException.class, () -> s.updateRoomStatus(1, null));
    }

    @Test
    void cannotChangeStatusOfRoomWithActiveContract() {
        RoomRepository rooms = mock(RoomRepository.class);
        EntityManager em = mock(EntityManager.class);
        when(rooms.findById(1)).thenReturn(Optional.of(room(1)));
        longQuery(em, 1L);
        assertThrows(BusinessException.class, () -> roomService(rooms, em).updateRoomStatus(1, "VACANT"));
    }

    @Test
    void cannotChangeStatusOfVacantRoomReservedByContract() {
        RoomRepository rooms = mock(RoomRepository.class);
        EntityManager em = mock(EntityManager.class);
        Room r = room(1);
        r.setStatus("VACANT");
        when(rooms.findById(1)).thenReturn(Optional.of(r));
        var query = longQuery(em, 1L);
        var service = roomService(rooms, em);

        for (String status : List.of("RENTED", "REPAIRING")) {
            var error = assertThrows(BusinessException.class, () -> service.updateRoomStatus(1, status));
            assertEquals(HttpStatus.CONFLICT, error.getStatus());
            assertTrue(error.getMessage().contains("hợp đồng chờ ký"));
        }
        assertEquals("VACANT", service.updateRoomStatus(1, "VACANT").getStatus());
        assertEquals("VACANT", r.getStatus());
        verify(query, times(3)).setParameter("statuses", OCCUPYING_CONTRACT_STATUSES);
        verify(rooms, never()).save(any(Room.class));
    }

    @Test
    void cannotMarkRentedWithoutContract() {
        RoomRepository rooms = mock(RoomRepository.class);
        EntityManager em = mock(EntityManager.class);
        when(rooms.findById(1)).thenReturn(Optional.of(room(1)));
        longQuery(em, 0L);
        assertThrows(BusinessException.class, () -> roomService(rooms, em).updateRoomStatus(1, "RENTED"));
    }

    @Test
    void roomWithoutContractCanGoToRepairing() {
        RoomRepository rooms = mock(RoomRepository.class);
        EntityManager em = mock(EntityManager.class);
        Room r = room(1);
        when(rooms.findById(1)).thenReturn(Optional.of(r));
        when(rooms.save(any(Room.class))).thenAnswer(i -> i.getArgument(0));
        longQuery(em, 0L);
        RoomDTO dto = roomService(rooms, em).updateRoomStatus(1, "repairing");
        assertEquals("REPAIRING", dto.getStatus());
    }

    @Test
    void cleaningConfirmationMakesRoomAvailableButRejectsOccupiedRooms() {
        RoomRepository rooms = mock(RoomRepository.class);
        EntityManager em = mock(EntityManager.class);
        Room room = room(1);
        when(rooms.findById(1)).thenReturn(Optional.of(room));
        when(rooms.save(any(Room.class))).thenAnswer(i -> i.getArgument(0));
        longQuery(em, 0L);
        RoomService service = roomService(rooms, em);

        room.setStatus("RENTED");
        assertThrows(BusinessException.class, () -> service.confirmCleanedAndAvailable(1));
        room.setStatus("CLEANING");
        assertEquals("VACANT", service.confirmCleanedAndAvailable(1).getStatus());
    }

    @Test
    void createRoomValidatesInputBeforeTouchingDb() {
        RoomService s = roomService(mock(RoomRepository.class), mock(EntityManager.class));
        RoomDTO d = new RoomDTO();
        assertThrows(BusinessException.class, () -> s.createRoom(d, null, null)); // thiếu tầng
        d.setFloorId(1);
        assertThrows(BusinessException.class, () -> s.createRoom(d, null, null)); // thiếu mã phòng
    }

    @Test
    void suggestCodeContinuesFloorNumberingAndStartsNewFloorAtHundreds() {
        RoomRepository rooms = mock(RoomRepository.class);
        PropertyFloorRepository floors = mock(PropertyFloorRepository.class);
        Property property = new Property();
        property.setPropertyId(1);
        PropertyFloor f1 = new PropertyFloor();
        f1.setFloorId(1);
        f1.setFloorNumber(1);
        f1.setProperty(property);
        PropertyFloor f2 = new PropertyFloor();
        f2.setFloorId(2);
        f2.setFloorNumber(2);
        f2.setProperty(property);
        when(floors.findById(1)).thenReturn(Optional.of(f1));
        when(floors.findById(2)).thenReturn(Optional.of(f2));
        Room r101 = new Room();
        r101.setRoomCode("H101");
        Room r108 = new Room();
        r108.setRoomCode("H108");
        Room junk = new Room();
        junk.setRoomCode("test - 307");
        when(rooms.findByFloor_FloorId(1)).thenReturn(List.of(r101, r108, junk));
        when(rooms.findByFloor_FloorId(2)).thenReturn(List.of(junk));
        when(rooms.findByProperty_PropertyId(1)).thenReturn(List.of(r101, r108, junk));
        RoomService service = new RoomService(rooms, floors, mock(EntityManager.class), mock(RoomFurnishingService.class), mock(ActivityLogService.class));

        assertEquals("H109", service.suggestCode(1));   // tiếp số lớn nhất của tầng, giữ tiền tố khu, bỏ qua mã lạ "test - 307"
        assertEquals("H201", service.suggestCode(2));   // tầng trống: số tầng x 100 + 1
        when(rooms.existsByProperty_PropertyIdAndRoomCode(1, "H201")).thenReturn(true);
        assertEquals("H202", service.suggestCode(2));   // mã đã bị tầng khác dùng thì bỏ qua
    }

    @Test
    void updateRoomRejectsInvalidNumbersBeforeSaving() {
        RoomRepository rooms = mock(RoomRepository.class);
        when(rooms.findById(1)).thenReturn(Optional.of(room(1)));
        RoomService service = roomService(rooms, mock(EntityManager.class));
        RoomDTO patch = new RoomDTO();
        patch.setAreaSqm(new BigDecimal("-100"));
        assertThrows(BusinessException.class, () -> service.updateRoom(1, patch));
        patch.setAreaSqm(null);
        patch.setBaseRentPrice(BigDecimal.TEN);
        assertThrows(BusinessException.class, () -> service.updateRoom(1, patch));
        patch.setBaseRentPrice(null);
        patch.setDepositAmount(new BigDecimal("-100"));
        assertThrows(BusinessException.class, () -> service.updateRoom(1, patch));
        patch.setDepositAmount(null);
        patch.setMaxOccupants(0);
        assertThrows(BusinessException.class, () -> service.updateRoom(1, patch));
        verify(rooms, never()).save(any());
    }

    @Test
    void createRoomAppliesStandardFurnishingsOnlyWhenRequested() {
        RoomRepository rooms = mock(RoomRepository.class);
        PropertyFloorRepository floors = mock(PropertyFloorRepository.class);
        RoomFurnishingService furnishings = mock(RoomFurnishingService.class);
        Property property = new Property();
        property.setPropertyId(1);
        PropertyFloor floor = new PropertyFloor();
        floor.setFloorId(2);
        floor.setProperty(property);
        when(floors.findById(2)).thenReturn(Optional.of(floor));
        when(rooms.save(any(Room.class))).thenAnswer(i -> {
            Room saved = i.getArgument(0);
            saved.setRoomId(24);
            return saved;
        });
        ActivityLogService activityLogs = mock(ActivityLogService.class);
        RoomService service = new RoomService(rooms, floors, mock(EntityManager.class), furnishings, activityLogs);
        RoomDTO request = new RoomDTO();
        request.setPropertyId(1);
        request.setFloorId(2);
        request.setRoomCode("P24");
        request.setAreaSqm(new BigDecimal("20.25"));
        request.setMaxOccupants(3);
        request.setBaseRentPrice(BigDecimal.TEN);
        request.setDepositAmount(BigDecimal.ZERO);
        assertThrows(BusinessException.class, () -> service.createRoom(request, 5, "ip"));
        verify(rooms, never()).save(any());

        request.setBaseRentPrice(BigDecimal.ZERO);
        assertEquals("VACANT", service.createRoom(request, 5, "ip").getStatus());
        verify(furnishings, never()).applyStandardFurnishings(anyInt());

        when(furnishings.applyStandardFurnishings(24)).thenReturn(List.of(new RoomFurnishingDTO()));
        request.setApplyStandardFurnishings(true);
        assertEquals(24, service.createRoom(request, 5, "ip").getRoomId());
        verify(activityLogs).log(eq(5), eq("CREATE_ROOM"), contains("kèm bộ nội thất chuẩn"), eq("ip"));
        verify(furnishings).applyStandardFurnishings(24);
    }

    // ------------------------------------------------------------------ BookingRequestService: luồng trạng thái

    private BookingRequestService bookingService(BookingRequestRepository repo) {
        when(repo.save(any(BookingRequest.class))).thenAnswer(i -> i.getArgument(0));
        Room room = room(1);
        room.setStatus("VACANT");
        RoomRepository rooms = mock(RoomRepository.class);
        when(rooms.lockForBooking(1)).thenReturn(Optional.of(room));
        EntityManager em = mock(EntityManager.class);
        longQuery(em, 0L);
        return new BookingRequestService(repo, rooms, mock(TenantRepository.class), em);
    }

    private static BookingRequest booking(String status) {
        BookingRequest b = new BookingRequest();
        b.setBookingId(1);
        b.setStatus(status);
        return b;
    }

    @Test
    void bookingCanOnlyBeApprovedWhilePending() {
        BookingRequestRepository repo = mock(BookingRequestRepository.class);
        when(repo.findById(1)).thenReturn(Optional.of(booking("REJECTED")));
        BusinessException e = assertThrows(BusinessException.class, () -> bookingService(repo).approve(1));
        assertEquals(HttpStatus.CONFLICT, e.getStatus());
    }

    @Test
    void pendingBookingCanBeApprovedThenCancelled() {
        BookingRequestRepository repo = mock(BookingRequestRepository.class);
        BookingRequest b = booking("PENDING");
        b.setRoom(room(1));
        when(repo.findById(1)).thenReturn(Optional.of(b));
        BookingRequestService s = bookingService(repo);
        assertEquals("APPROVED", s.approve(1).getStatus());
        assertEquals("CANCELLED", s.cancel(1).getStatus());
        assertThrows(BusinessException.class, () -> s.cancel(1)); // đã hủy thì không hủy lại
    }

    @Test
    void huyHoacTuChoiGiuChoDaNhanCocPhaiChonCachXuLyCoc() {
        BookingRequestRepository repo = mock(BookingRequestRepository.class);
        BookingRequest b = booking("APPROVED");
        b.setRoom(room(1));
        b.setDepositPaid(new BigDecimal("2000000"));
        when(repo.findById(1)).thenReturn(Optional.of(b));
        BookingRequestService s = bookingService(repo);

        BusinessException missing = assertThrows(BusinessException.class, () -> s.cancel(1, null, null));
        assertEquals(HttpStatus.BAD_REQUEST, missing.getStatus());
        assertTrue(missing.getMessage().contains("đã nhận cọc 2000000"), missing.getMessage());
        assertEquals("APPROVED", b.getStatus()); // chưa chọn thì chưa đổi gì

        var cancelled = s.cancel(1, "FORFEITED", "  Khách bỏ  ");
        assertEquals("CANCELLED", cancelled.getStatus());
        assertEquals("FORFEITED", cancelled.getDepositOutcome());
        assertEquals("Khách bỏ", cancelled.getDepositOutcomeNote());
    }

    @Test
    void chuTroTuChoiKhongDuocTichThuCocCuaKhach() {
        BookingRequestRepository repo = mock(BookingRequestRepository.class);
        BookingRequest b = booking("PENDING");
        b.setRoom(room(1));
        b.setDepositPaid(new BigDecimal("1000000"));
        when(repo.findById(1)).thenReturn(Optional.of(b));
        BookingRequestService s = bookingService(repo);

        assertThrows(BusinessException.class, () -> s.reject(1, "Đủ người", "FORFEITED", null));
        assertEquals("PENDING", b.getStatus());
        assertEquals("REJECTED", s.reject(1, "Đủ người", "REFUNDED_WITH_PENALTY", null).getStatus());
    }

    @Test
    void chuaNhanCocThiHuyKhongCanChonCachXuLy() {
        BookingRequestRepository repo = mock(BookingRequestRepository.class);
        BookingRequest b = booking("PENDING");
        b.setRoom(room(1));
        when(repo.findById(1)).thenReturn(Optional.of(b));
        assertEquals("CANCELLED", bookingService(repo).cancel(1, null, null).getStatus());
    }

    @Test
    void khongNhanCocKhiPhongDaCoYeuCauGiuChoKhac() {
        BookingRequestRepository repo = mock(BookingRequestRepository.class);
        BookingRequest b = booking("PENDING");
        b.setRoom(room(1));
        when(repo.findById(1)).thenReturn(Optional.of(b));
        when(repo.countOtherActive(eq(1), eq(1))).thenReturn(1L);
        BookingRequestService s = bookingService(repo);

        BusinessException e = assertThrows(BusinessException.class, () -> s.updateDeposit(1, new BigDecimal("500000")));
        assertEquals(HttpStatus.CONFLICT, e.getStatus());
        assertTrue(e.getMessage().contains("duyệt hoặc từ chối"), e.getMessage()); // có hướng dẫn cách xử lý
        s.updateDeposit(1, BigDecimal.ZERO); // đặt về 0 thì không bị chặn
    }

    @Test
    void bookingRejectsOverCapacityAndNegativeDeposit() {
        BookingRequestRepository repo = mock(BookingRequestRepository.class);
        RoomRepository rooms = mock(RoomRepository.class);
        TenantRepository tenants = mock(TenantRepository.class);
        Room r = room(1); // tối đa 2 người
        r.setStatus("VACANT");
        when(rooms.lockForBooking(1)).thenReturn(Optional.of(r));
        when(tenants.findById(1)).thenReturn(Optional.of(tenant(1)));
        EntityManager em = mock(EntityManager.class);
        longQuery(em, 0L);
        BookingRequestService s = new BookingRequestService(repo, rooms, tenants, em);

        BookingRequestDTO.CreateRequest req = new BookingRequestDTO.CreateRequest();
        req.setRoomId(1);
        req.setTenantId(1);
        req.setExpectedStartDate(java.time.LocalDate.now().plusDays(3));
        req.setOccupantsCount(5);
        assertThrows(BusinessException.class, () -> s.create(req));
        req.setOccupantsCount(1);
        req.setDepositPaid(new java.math.BigDecimal("-1"));
        assertThrows(BusinessException.class, () -> s.create(req));
    }

    @Test
    void availableRoomsExcludeRoomsReservedByContractsAndBookings() {
        EntityManager em = mock(EntityManager.class);
        @SuppressWarnings("unchecked")
        TypedQuery<Room> query = mock(TypedQuery.class);
        when(em.createQuery(contains("not exists (select 1 from RentalContract c where c.room = r "
                + "and c.status in :statuses)"), eq(Room.class))).thenReturn(query);
        when(query.setParameter("statuses", OCCUPYING_CONTRACT_STATUSES)).thenReturn(query);
        Room free = room(1);
        free.setStatus("VACANT");
        Room held = room(2);
        held.setStatus("VACANT");
        BookingRequest hold = booking("APPROVED");
        hold.setHoldUntil(LocalDateTime.now().plusDays(1));
        held.setHeldBooking(hold);
        when(query.getResultList()).thenReturn(List.of(free, held));
        var service = new BookingRequestService(mock(BookingRequestRepository.class), mock(RoomRepository.class),
                mock(TenantRepository.class), em);

        assertEquals(List.of(new BookingRequestService.AvailableRoom(1, "P1", 2)), service.availableRooms());
    }

    @Test
    void bookingWritePathsRejectVacantRoomReservedByContract() {
        BookingRequestRepository bookings = mock(BookingRequestRepository.class);
        RoomRepository rooms = mock(RoomRepository.class);
        TenantRepository tenants = mock(TenantRepository.class);
        EntityManager em = mock(EntityManager.class);
        Room r = room(1);
        r.setStatus("VACANT");
        when(rooms.lockForBooking(1)).thenReturn(Optional.of(r));
        when(tenants.findById(1)).thenReturn(Optional.of(tenant(1)));
        var query = longQuery(em, 1L);
        BookingRequest pending = booking("PENDING");
        pending.setRoom(r);
        when(bookings.findById(1)).thenReturn(Optional.of(pending));
        var service = new BookingRequestService(bookings, rooms, tenants, em);

        LocalDate start = LocalDate.now().plusDays(3);
        var staffRequest = new BookingRequestDTO.CreateRequest();
        staffRequest.setRoomId(1);
        staffRequest.setTenantId(1);
        staffRequest.setExpectedStartDate(start);
        var publicRequest = new BookingRequestDTO.PublicCreateRequest();
        publicRequest.setRoomId(1);
        publicRequest.setFullName("Nguyễn Văn An");
        publicRequest.setPhoneNumber("0900000001");
        publicRequest.setExpectedStartDate(start);
        List<Executable> bookingActions = List.of(
                () -> service.create(staffRequest),
                () -> service.requestAsTenant(1, 1, start, 1),
                () -> service.createPublicRequest(publicRequest),
                () -> service.submitGuest(1, "Nguyễn Văn An", "0900000001", start, 1),
                () -> service.approve(1, LocalDateTime.now().plusDays(1)),
                () -> service.approve(1));

        for (Executable action : bookingActions) {
            var error = assertThrows(BusinessException.class, action);
            assertEquals(HttpStatus.CONFLICT, error.getStatus());
            assertTrue(error.getMessage().contains("hợp đồng chờ ký"));
        }
        assertEquals("PENDING", pending.getStatus());
        assertNull(r.activeHold(LocalDateTime.now()));
        verify(rooms, times(6)).lockForBooking(1);
        verify(query, times(6)).setParameter("statuses", OCCUPYING_CONTRACT_STATUSES);
        verify(bookings, never()).save(any(BookingRequest.class));
    }

    // ------------------------------------------------------------------ RoomEquipmentRequestService

    @Test
    void equipmentStatusMustBeValidAndFlowFromPending() {
        RoomEquipmentRequestRepository repo = mock(RoomEquipmentRequestRepository.class);
        RoomEquipmentRequest e = new RoomEquipmentRequest();
        e.setStatus("REJECTED");
        when(repo.findById(1)).thenReturn(Optional.of(e));
        RoomEquipmentRequestService s = new RoomEquipmentRequestService(repo, mock(RoomRepository.class),
                mock(TenantRepository.class));
        assertThrows(BusinessException.class, () -> s.updateStatus(1, "DONE"));
        assertThrows(BusinessException.class, () -> s.updateStatus(1, null));
        assertThrows(BusinessException.class, () -> s.approve(1)); // đã từ chối thì không duyệt được
    }

    // ------------------------------------------------------------------ CheckinInspectionService

    private static CheckinInspectionDTO.CreateRequest checkinReq(Integer contractId) {
        CheckinInspectionDTO.CreateRequest r = new CheckinInspectionDTO.CreateRequest();
        r.setRoomId(1);
        r.setTenantId(1);
        r.setContractId(contractId);
        r.setInitialElectricMeter(120);
        r.setInitialWaterMeter(15);
        r.setFurnishingsCondition("Đã kiểm tra phòng và đồ đạc");
        return r;
    }

    private static RentalContract contract(int id, Room r, Tenant t) {
        RentalContract c = new RentalContract();
        c.setContractId(id);
        c.setContractCode("HD" + id);
        c.setRoom(r);
        c.setTenant(t);
        c.setStatus("ACTIVE");
        c.setStartDate(LocalDate.of(2026, 1, 1));
        return c;
    }

    private static RoomMeterReferenceService meterReferences(RoomMeterReferenceService.Meter electric,
                                                              RoomMeterReferenceService.Meter water) {
        RoomMeterReferenceService references = mock(RoomMeterReferenceService.class);
        when(references.forRoom(any(Room.class), any())).thenReturn(new RoomMeterReferenceService.RoomMeters(electric, water));
        return references;
    }

    private static CheckinInspectionService checkinService(CheckinInspectionRepository repo, RoomRepository rooms, EntityManager em) {
        var initial = new RoomMeterReferenceService.Meter(0, null, "INITIAL");
        return new CheckinInspectionService(repo, rooms, em, meterReferences(initial, initial));
    }

    @Test
    void checkinRejectsContractOfAnotherRoom() {
        CheckinInspectionRepository repo = mock(CheckinInspectionRepository.class);
        RoomRepository rooms = mock(RoomRepository.class);
        EntityManager em = mock(EntityManager.class);
        when(rooms.findById(1)).thenReturn(Optional.of(room(1)));
        when(em.find(Tenant.class, 1)).thenReturn(tenant(1));
        when(em.find(RentalContract.class, 9)).thenReturn(contract(9, room(2), tenant(1)));
        CheckinInspectionService s = checkinService(repo, rooms, em);
        assertThrows(BusinessException.class, () -> s.create(checkinReq(9)));
        verify(repo, never()).save(any());
    }

    @Test
    void checkinRejectsTerminatedContract() {
        CheckinInspectionRepository repo = mock(CheckinInspectionRepository.class);
        RoomRepository rooms = mock(RoomRepository.class);
        EntityManager em = mock(EntityManager.class);
        Room r = room(1);
        Tenant t = tenant(1);
        RentalContract c = contract(9, r, t);
        c.setStatus("TERMINATED");
        when(rooms.findById(1)).thenReturn(Optional.of(r));
        when(em.find(Tenant.class, 1)).thenReturn(t);
        when(em.find(RentalContract.class, 9)).thenReturn(c);
        assertThrows(BusinessException.class, () -> checkinService(repo, rooms, em).create(checkinReq(9)));
        verify(repo, never()).save(any());
    }

    @Test
    void checkinRejectsSecondReportForSameContract() {
        CheckinInspectionRepository repo = mock(CheckinInspectionRepository.class);
        RoomRepository rooms = mock(RoomRepository.class);
        EntityManager em = mock(EntityManager.class);
        Room r = room(1);
        Tenant t = tenant(1);
        when(rooms.findById(1)).thenReturn(Optional.of(r));
        when(em.find(Tenant.class, 1)).thenReturn(t);
        when(em.find(RentalContract.class, 9)).thenReturn(contract(9, r, t));
        when(repo.existsByContract_ContractIdAndRoom_RoomId(9, 1)).thenReturn(true);
        CheckinInspectionService s = checkinService(repo, rooms, em);
        BusinessException e = assertThrows(BusinessException.class, () -> s.create(checkinReq(9)));
        assertEquals(HttpStatus.CONFLICT, e.getStatus());
    }

    @Test
    void checkinDoesNotRewriteMeterBaselineOfRoomThatAlreadyHasReadings() {
        CheckinInspectionRepository repo = mock(CheckinInspectionRepository.class);
        RoomRepository rooms = mock(RoomRepository.class);
        EntityManager em = mock(EntityManager.class);
        Room r = room(1);
        r.setInitialElectricMeter(100);
        r.setInitialWaterMeter(10);
        when(rooms.findById(1)).thenReturn(Optional.of(r));
        when(em.find(Tenant.class, 1)).thenReturn(tenant(1));
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        longQuery(em, 3L); // phòng đã có 3 lần ghi chỉ số
        checkinService(repo, rooms, em).create(checkinReq(null));
        assertEquals(100, r.getInitialElectricMeter());
        assertEquals(10, r.getInitialWaterMeter());
        verify(rooms, never()).save(any(Room.class));
    }

    @Test
    void checkinSetsMeterBaselineForRoomWithoutReadings() {
        CheckinInspectionRepository repo = mock(CheckinInspectionRepository.class);
        RoomRepository rooms = mock(RoomRepository.class);
        EntityManager em = mock(EntityManager.class);
        Room r = room(1);
        r.setInitialElectricMeter(0);
        r.setInitialWaterMeter(0);
        when(rooms.findById(1)).thenReturn(Optional.of(r));
        when(em.find(Tenant.class, 1)).thenReturn(tenant(1));
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        longQuery(em, 0L);
        checkinService(repo, rooms, em).create(checkinReq(null));
        assertEquals(120, r.getInitialElectricMeter());
        assertEquals(15, r.getInitialWaterMeter());
    }

    @Test
    void checkinRejectsDecreasedReadingAndAcceptsRecordedReplacementForOneMeter() {
        CheckinInspectionRepository repo = mock(CheckinInspectionRepository.class);
        RoomRepository rooms = mock(RoomRepository.class);
        EntityManager em = mock(EntityManager.class);
        Room r = room(1);
        Tenant t = tenant(1);
        when(rooms.findById(1)).thenReturn(Optional.of(r));
        when(em.find(Tenant.class, 1)).thenReturn(t);
        when(em.find(RentalContract.class, 9)).thenReturn(contract(9, r, t));
        var day = LocalDate.of(2026, 1, 2);
        var electric = new RoomMeterReferenceService.Meter(130, day.minusDays(1), "READING");
        var water = new RoomMeterReferenceService.Meter(15, day.minusDays(1), "CHECKOUT");
        var req = checkinReq(9);
        req.setCheckinDate(day);
        var s = new CheckinInspectionService(repo, rooms, em, meterReferences(electric, water));
        assertTrue(assertThrows(BusinessException.class, () -> s.create(req)).getMessage().contains("130"));
        verify(repo, never()).save(any());

        var replacement = new RoomMeterReferenceService.Meter(2, day, "REPLACEMENT");
        var afterReplacement = new CheckinInspectionService(repo, rooms, em, meterReferences(replacement, water));
        req.setInitialElectricMeter(3);
        req.setInitialWaterMeter(14);
        assertTrue(assertThrows(BusinessException.class, () -> afterReplacement.create(req)).getMessage().contains("nước"));

        req.setInitialWaterMeter(15);
        longQuery(em, 1L);
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        var saved = afterReplacement.create(req);
        assertEquals(3, saved.getInitialElectricMeter());
        assertEquals(15, saved.getInitialWaterMeter());
        verify(rooms, never()).save(any(Room.class));
    }

    // ------------------------------------------------------------------ RoomMediaService: upload ảnh

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

    @Test
    void uploadRejectsNonImageFileEvenWithImageName(@TempDir Path dir) {
        RoomRepository rooms = mock(RoomRepository.class);
        when(rooms.findById(1)).thenReturn(Optional.of(room(1)));
        RoomMediaService s = new RoomMediaService(mock(RoomMediaRepository.class), rooms,
                new FileStorage(dir.toString()));
        MockMultipartFile fake = new MockMultipartFile("file", "anh.png", "image/png", "<script>alert(1)</script>".getBytes());
        assertThrows(BusinessException.class, () -> s.uploadMedia(1, fake, false));
        assertFalse(dir.resolve("rooms").toFile().exists() && dir.resolve("rooms").toFile().list().length > 0);
    }

    @Test
    void uploadStoresRealImageUnderRandomName(@TempDir Path dir) throws Exception {
        RoomRepository rooms = mock(RoomRepository.class);
        RoomMediaRepository media = mock(RoomMediaRepository.class);
        when(rooms.findById(1)).thenReturn(Optional.of(room(1)));
        when(media.save(any())).thenAnswer(i -> i.getArgument(0));
        RoomMediaService s = new RoomMediaService(media, rooms, new FileStorage(dir.toString()));
        RoomMediaDTO dto = s.uploadMedia(1, new MockMultipartFile("file", "../../evil.jsp", "image/png", PNG), true);
        assertTrue(dto.getMediaUrl().startsWith("/uploads/rooms/"));
        assertTrue(dto.getMediaUrl().endsWith(".png"));
        assertFalse(dto.getMediaUrl().contains("evil"));
        assertEquals(1, dir.resolve("rooms").toFile().list().length);
    }

    @Test
    void addMediaOnlyAcceptsHttpOrOwnUploadPath() {
        RoomRepository rooms = mock(RoomRepository.class);
        when(rooms.findById(1)).thenReturn(Optional.of(room(1)));
        RoomMediaService s = new RoomMediaService(mock(RoomMediaRepository.class), rooms, mock(FileStorage.class));
        RoomMediaDTO.CreateRequest req = new RoomMediaDTO.CreateRequest();
        req.setRoomId(1);
        req.setMediaUrl("javascript:alert(1)");
        assertThrows(BusinessException.class, () -> s.addMedia(req));
        req.setMediaUrl("");
        assertThrows(BusinessException.class, () -> s.addMedia(req));
    }

    // ------------------------------------------------------------------ PropertyService + lọc phòng theo khu

    @Test
    void propertyListHasRoomCountAndFloors() {
        com.group7.minihouse.chi.repository.PropertyRepository props =
                mock(com.group7.minihouse.chi.repository.PropertyRepository.class);
        RoomRepository rooms = mock(RoomRepository.class);
        PropertyFloorRepository floors = mock(PropertyFloorRepository.class);
        com.group7.minihouse.shared.entity.Property p = new com.group7.minihouse.shared.entity.Property();
        p.setPropertyId(7);
        p.setPropertyName("Khu A");
        com.group7.minihouse.shared.entity.PropertyFloor f = new com.group7.minihouse.shared.entity.PropertyFloor();
        f.setFloorId(70);
        f.setFloorNumber(1);
        f.setFloorName("Tầng 1");
        when(props.findAllByOrderByPropertyIdAsc()).thenReturn(List.of(p));
        when(rooms.countByProperty_PropertyId(7)).thenReturn(12L);
        when(floors.findByProperty_PropertyIdOrderByFloorNumberAsc(7)).thenReturn(List.of(f));

        var list = new PropertyService(props, rooms, floors, mock(EntityManager.class)).getAll();

        assertEquals(1, list.size());
        assertEquals(12L, list.get(0).getRoomCount());
        assertEquals(1, list.get(0).getFloors().size());
        assertEquals("Tầng 1", list.get(0).getFloors().get(0).getFloorName());
    }

    @Test
    void createPropertyRequiresNameAndAddressThenSavesWithLandlord() {
        var props = mock(com.group7.minihouse.chi.repository.PropertyRepository.class);
        EntityManager em = mock(EntityManager.class);
        when(props.save(any(com.group7.minihouse.shared.entity.Property.class))).thenAnswer(i -> i.getArgument(0));
        var service = new PropertyService(props, mock(RoomRepository.class), mock(PropertyFloorRepository.class), em);
        var bad = new com.group7.minihouse.chi.dto.PropertyDTO();
        bad.setPropertyName("  ");
        assertThrows(BusinessException.class, () -> service.create(bad, 1));

        var ok = new com.group7.minihouse.chi.dto.PropertyDTO();
        ok.setPropertyName(" Khu B ");
        ok.setAddress(" 5 Lê Lợi ");
        assertEquals("Khu B", service.create(ok, 1).getPropertyName());
        verify(em).getReference(com.group7.minihouse.shared.entity.User.class, 1);
    }

    @Test
    void roomListCanBeFilteredByProperty() {
        RoomRepository rooms = mock(RoomRepository.class);
        when(rooms.findByProperty_PropertyId(7)).thenReturn(List.of(room(1)));
        List<RoomDTO> list = roomService(rooms, mock(EntityManager.class)).getAllRooms(7);
        assertEquals(1, list.size());
        verify(rooms, never()).findAll();
    }

    // ------------------------------------------------------------------ ContractTemplateService

    @Test
    void newDefaultTemplateClearsPreviousDefault() {
        ContractTemplateRepository repo = mock(ContractTemplateRepository.class);
        ContractTemplate old = new ContractTemplate();
        old.setTemplateId(1);
        old.setTemplateName("Cu");
        old.setTermsContent("x");
        old.setIsDefault(true);
        when(repo.findAll()).thenReturn(List.of(old));
        when(repo.save(any(ContractTemplate.class))).thenAnswer(i -> i.getArgument(0));
        ContractTemplateDTO.Request req = new ContractTemplateDTO.Request();
        req.setTemplateName("Moi");
        req.setTermsContent("dieu khoan");
        req.setIsDefault(true);
        new ContractTemplateService(repo).create(req);
        assertFalse(old.getIsDefault());
    }
}
