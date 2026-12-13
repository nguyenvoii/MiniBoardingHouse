package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.group7.minihouse.phi.dto.OccupancyDtos.ResidentRequest;
import com.group7.minihouse.phi.dto.OccupancyDtos.TempResidenceRequest;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.phi.dto.OccupancyDtos.VehicleRequest;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.RoomResident;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.entity.TenantVehicle;
import com.group7.minihouse.shared.exception.BusinessException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;

/** Xe cua khach thue va nguoi o cung: nguon so luong that cho dich vu tinh theo xe / dau nguoi (Mockito, khong can DB). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OccupancyServiceTest {

    @Mock EntityManager em;
    @Mock ActivityLogService activityLogService;
    @Mock TypedQuery<TenantVehicle> vehicleQuery;
    @Mock TypedQuery<Long> countQuery;
    @Mock TypedQuery<RentalContract> occupyingQuery;
    @Mock TypedQuery<Object[]> primaryQuery;
    @Mock TypedQuery<RoomResident> residentsQuery;

    OccupancyService service;
    final LocalDate today = LocalDate.of(2026, 11, 16);
    Tenant tenant;
    Room room;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-16T03:00:00Z"), ZoneId.of("Asia/Ho_Chi_Minh"));
        service = new OccupancyService(em, activityLogService, clock);
        tenant = new Tenant();
        tenant.setTenantId(7);
        tenant.setFullName("Nguyễn Bình");
        room = new Room();
        room.setRoomId(1);
        room.setRoomCode("P101");
        room.setMaxOccupants(3);
        when(em.find(Tenant.class, 7)).thenReturn(tenant);
        when(em.find(Room.class, 1)).thenReturn(room);
        when(em.createQuery(any(String.class), org.mockito.ArgumentMatchers.eq(TenantVehicle.class))).thenReturn(vehicleQuery);
        when(vehicleQuery.setParameter(any(String.class), any())).thenReturn(vehicleQuery);
        when(em.createQuery(any(String.class), org.mockito.ArgumentMatchers.eq(Long.class))).thenReturn(countQuery);
        when(countQuery.setParameter(any(String.class), any())).thenReturn(countQuery);
        when(em.createQuery(any(String.class), eq(RentalContract.class))).thenReturn(occupyingQuery);
        when(occupyingQuery.setParameter("roomId", 1)).thenReturn(occupyingQuery);
        when(occupyingQuery.setMaxResults(1)).thenReturn(occupyingQuery);
        when(occupyingQuery.getResultList()).thenReturn(List.of());
    }

    @Test
    void plateIsTrimmedUppercasedAndValidated() {
        assertEquals("59A1-123.45", OccupancyService.plate(new VehicleRequest("  59a1-123.45 ", null, null, null, null)));
        assertThrows(BusinessException.class, () -> OccupancyService.plate(new VehicleRequest("  ", null, null, null, null)));
        assertThrows(BusinessException.class, () -> OccupancyService.plate(new VehicleRequest("x".repeat(21), null, null, null, null)));
    }

    @Test
    void vehicleTypeDefaultsToMotorbikeAndRejectsUnknown() {
        assertEquals("MOTORBIKE", OccupancyService.type(new VehicleRequest("a", null, null, null, null)));
        assertEquals("CAR", OccupancyService.type(new VehicleRequest("a", "car", null, null, null)));
        assertThrows(BusinessException.class, () -> OccupancyService.type(new VehicleRequest("a", "ROCKET", null, null, null)));
    }

    @Test
    void addingNewVehiclePersistsItActive() {
        when(vehicleQuery.getResultList()).thenReturn(List.of());
        var r = service.addVehicle(7, new VehicleRequest("59a1-111", "MOTORBIKE", "Honda", "Do", null), 5, "ip");
        assertEquals("59A1-111", r.licensePlate());
        assertNull(r.residentId());
        assertEquals("Nguyễn Bình", r.ownerName());
        var persisted = ArgumentCaptor.forClass(TenantVehicle.class);
        verify(em).persist(persisted.capture());
        assertEquals("59A1111", persisted.getValue().getPlateNormalized());
    }

    @Test
    void sameVehicleDifferentWritingIsDuplicate() {
        TenantVehicle existing = new TenantVehicle();
        existing.setLicensePlate("59A1-123.45");
        existing.setPlateNormalized("59A112345");
        existing.setIsActive(true);
        existing.setTenant(tenant);
        when(vehicleQuery.getResultList()).thenReturn(List.of(existing));
        assertEquals(HttpStatus.CONFLICT, assertThrows(BusinessException.class,
                () -> service.addVehicle(7, new VehicleRequest("59a1 12345", null, null, null, null), 5, "ip")).getStatus());
        verify(em).createQuery(contains("v.plateNormalized = :p"), eq(TenantVehicle.class));
        verify(vehicleQuery).setParameter("p", "59A112345");
        verify(em, never()).persist(any());
    }

    @Test
    void reRegisterInactivePlate() {
        Tenant other = new Tenant();
        other.setTenantId(9);
        TenantVehicle old = new TenantVehicle();
        old.setVehicleId(3);
        old.setLicensePlate("59A1-111");
        old.setIsActive(false);
        old.setTenant(other);
        old.setResident(new RoomResident());
        when(vehicleQuery.getResultList()).thenReturn(List.of(old));
        var r = service.addVehicle(7, new VehicleRequest("59a1 111", null, null, null, null), 5, "ip");
        assertEquals(3, r.vehicleId());
        assertEquals(7, r.tenantId());
        assertEquals("59A1 111", r.licensePlate());
        assertEquals("Nguyễn Bình", r.ownerName());
        assertTrue(old.getIsActive());
        assertNull(old.getResident());
        verify(vehicleQuery).setParameter("p", "59A1111");
        verify(em, never()).persist(any());
    }

    @Test
    void vehicleForResidentKeepsTenantId() {
        var resident = activeResident();
        resident.setFullName("Nguyễn An");
        when(countQuery.getSingleResult()).thenReturn(1L);
        var persisted = ArgumentCaptor.forClass(TenantVehicle.class);

        var response = service.addVehicle(7, new VehicleRequest("59A1-111", null, null, null, 5), 5, "ip");

        assertEquals(7, response.tenantId());
        assertEquals(5, response.residentId());
        assertEquals("Nguyễn An", response.ownerName());
        verify(countQuery).setParameter("tenantId", 7);
        verify(countQuery).setParameter("roomId", 1);
        verify(countQuery).setParameter("statuses", ContractLifecycle.OCCUPYING_ALL);
        verify(em).persist(persisted.capture());
        assertSame(tenant, persisted.getValue().getTenant());
        assertSame(resident, persisted.getValue().getResident());
    }

    @Test
    void residentOfOtherRoomRejected() {
        var resident = activeResident();
        var otherRoom = new Room();
        otherRoom.setRoomId(2);
        resident.setRoom(otherRoom);
        when(countQuery.getSingleResult()).thenReturn(0L);

        var error = assertThrows(BusinessException.class,
                () -> service.addVehicle(7, new VehicleRequest("59A1-111", null, null, null, 5), 5, "ip"));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        verify(countQuery).setParameter("roomId", 2);
        verify(em, never()).persist(any());
    }

    @Test
    void updateVehicleRejectsDuplicateNormalizedPlate() {
        var vehicle = new TenantVehicle();
        vehicle.setLicensePlate("59A1-111");
        vehicle.setTenant(tenant);
        when(em.find(TenantVehicle.class, 3)).thenReturn(vehicle);
        when(countQuery.getSingleResult()).thenReturn(1L);

        var error = assertThrows(BusinessException.class,
                () -> service.updateVehicle(3, new VehicleRequest("59a1 12345", null, null, null, null), 5, "ip"));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        verify(em).createQuery(contains("x.plateNormalized = :p"), eq(Long.class));
        verify(countQuery).setParameter("p", "59A112345");
        verify(countQuery).setParameter("id", 3);
        assertEquals("59A1-111", vehicle.getLicensePlate());
    }

    private TenantVehicle vehicleOfResident() {
        var resident = new RoomResident();
        resident.setResidentId(31);
        var vehicle = new TenantVehicle();
        vehicle.setLicensePlate("59A1-111");
        vehicle.setTenant(tenant);
        vehicle.setResident(resident);
        when(em.find(TenantVehicle.class, 3)).thenReturn(vehicle);
        return vehicle;
    }

    @Test
    void updateVehicleCanMoveBackToHolder() {
        var vehicle = vehicleOfResident();

        service.updateVehicle(3, new VehicleRequest("59A1-111", null, null, null, null, true), 5, "ip");

        assertNull(vehicle.getResident());
    }

    @Test
    void updateVehicleWithoutOwnerChoiceKeepsResident() {
        var vehicle = vehicleOfResident();

        service.updateVehicle(3, new VehicleRequest("59A1-111", null, null, null, null), 5, "ip");

        assertEquals(31, vehicle.getResident().getResidentId());
    }

    @Test
    void updateVehicleRejectsHolderAndResidentTogether() {
        vehicleOfResident();

        var error = assertThrows(BusinessException.class,
                () -> service.updateVehicle(3, new VehicleRequest("59A1-111", null, null, null, 31, true), 5, "ip"));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
    }

    @Test
    void removingVehicleOnlyDeactivatesIt() {
        TenantVehicle v = new TenantVehicle();
        v.setLicensePlate("59A1-111");
        v.setIsActive(true);
        v.setTenant(tenant);
        when(em.find(TenantVehicle.class, 3)).thenReturn(v);
        service.removeVehicle(3, 5, "ip");
        assertEquals(false, v.getIsActive());
    }

    @Test
    void residentNeedsNameAndRespectsRoomCapacity() {
        assertThrows(BusinessException.class, () -> OccupancyService.name(new ResidentRequest(" ", null, null, null, null)));
        when(countQuery.getSingleResult()).thenReturn(2L); // da co 2 nguoi o cung + nguoi dung ten hop dong = 3 = toi da
        assertEquals(HttpStatus.CONFLICT, assertThrows(BusinessException.class,
                () -> service.addResident(1, new ResidentRequest("Be", null, null, "Con", null), 5, "ip")).getStatus());
        verify(em, never()).persist(any());
    }

    @Test
    void residentIsAddedWhenThereIsRoomAndStartsToday() {
        when(countQuery.getSingleResult()).thenReturn(1L);
        var r = service.addResident(1, new ResidentRequest(" Tran B ", "0900", null, "Ban be", null), 5, "ip");
        assertEquals("Tran B", r.fullName());
        assertEquals(LocalDate.of(2026, 11, 16), r.startDate());
        verify(em).persist(any(RoomResident.class));
    }

    @Test
    void nguoiOCungNgoaiKhoangHopDong_ném400() {
        occupyingContract("ACTIVE");
        when(countQuery.getSingleResult()).thenReturn(0L);

        var error = assertThrows(BusinessException.class,
                () -> service.addResident(1, residentRequest(today.minusDays(2), null), 5, "ip"));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertEquals("Ngày vào ở phải nằm trong thời hạn hợp đồng (15/11/2026 - 17/11/2026)", error.getMessage());
        verify(em, never()).persist(any(RoomResident.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "EXPIRING_SOON"})
    void nguoiOCungDuocLuuTaiHaiCanCuaHopDong(String status) {
        var contract = occupyingContract(status);
        when(countQuery.getSingleResult()).thenReturn(0L);
        var persisted = ArgumentCaptor.forClass(RoomResident.class);

        var result = service.addResident(1, residentRequest(contract.getStartDate(), contract.getEndDate()), 5, "ip");

        assertEquals(contract.getStartDate(), result.startDate());
        verify(em).persist(persisted.capture());
        assertEquals(contract.getEndDate(), persisted.getValue().getEndDate());
    }

    @Test
    void suaSoDienThoaiDuocKhiNgayDaLuuNamNgoaiHanHopDong() {
        var contract = occupyingContract("ACTIVE");
        var resident = activeResident();
        LocalDate oldStart = contract.getStartDate().minusDays(1);
        LocalDate oldEnd = contract.getEndDate().plusDays(1);
        resident.setStartDate(oldStart);
        resident.setEndDate(oldEnd);
        var request = new ResidentRequest("Nguyễn An", "0901234567", null, null, null);

        var result = service.updateResident(5, request, 5, "ip");

        assertEquals("0901234567", result.phoneNumber());
        assertEquals(oldStart, resident.getStartDate());
        assertEquals(oldEnd, resident.getEndDate());
    }

    @Test
    void suaNguoiOCungChanNgayVaoMoiNgoaiHanHopDong() {
        var contract = occupyingContract("ACTIVE");
        var resident = activeResident();

        var error = assertThrows(BusinessException.class, () -> service.updateResident(5,
                residentRequest(contract.getEndDate().plusDays(1), null), 5, "ip"));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertEquals("Ngày vào ở phải nằm trong thời hạn hợp đồng (15/11/2026 - 17/11/2026)", error.getMessage());
        assertEquals(today, resident.getStartDate());
    }

    @Test
    void suaNguoiOCungChanNgayRoiMoiTruocNgayVaoDaLuu() {
        var contract = occupyingContract("ACTIVE");
        var resident = activeResident();

        var error = assertThrows(BusinessException.class,
                () -> service.updateResident(5, residentRequest(null, contract.getStartDate()), 5, "ip"));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertEquals("Ngày rời đi phải từ ngày vào ở trở đi", error.getMessage());
        assertNull(resident.getEndDate());
    }

    @Test
    void suaNguoiOCungChanNgayRoiSauNgayHetHanKhiHopDongConHieuLuc() {
        var contract = occupyingContract("EXPIRING_SOON");
        var resident = activeResident();

        var error = assertThrows(BusinessException.class,
                () -> service.updateResident(5, residentRequest(null, contract.getEndDate().plusDays(1)), 5, "ip"));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertEquals("Ngày rời đi phải nằm trong thời hạn hợp đồng (15/11/2026 - 17/11/2026)", error.getMessage());
        assertNull(resident.getEndDate());
    }

    @Test
    void hopDongHetHanChoPhepOQuaHanVaVanKiemCanDuoi() {
        var contract = occupyingContract("EXPIRED");
        var resident = activeResident();
        LocalDate lateStart = contract.getEndDate().plusDays(1);
        LocalDate lateEnd = lateStart.plusDays(1);

        assertEquals(lateStart, service.updateResident(5, residentRequest(lateStart, lateEnd), 5, "ip").startDate());
        assertEquals(lateEnd, resident.getEndDate());

        var error = assertThrows(BusinessException.class, () -> service.updateResident(5,
                residentRequest(contract.getStartDate().minusDays(1), null), 5, "ip"));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertEquals("Ngày vào ở phải từ ngày bắt đầu hợp đồng (15/11/2026) trở đi", error.getMessage());
        assertEquals(lateStart, resident.getStartDate());
    }

    @Test
    void phongTrongVanKiemThuTuNgayVaGiuNgayRoiDiNeuKhongGui() {
        var resident = activeResident();
        LocalDate end = today.plusDays(1);
        service.updateResident(5, residentRequest(null, end), 5, "ip");
        assertEquals(end, resident.getEndDate());

        var error = assertThrows(BusinessException.class,
                () -> service.updateResident(5, residentRequest(end.plusDays(1), null), 5, "ip"));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertEquals("Ngày rời đi phải từ ngày vào ở trở đi", error.getMessage());
        assertEquals(today, resident.getStartDate());
        assertEquals(end, resident.getEndDate());
    }

    private RentalContract occupyingContract(String status) {
        var contract = new RentalContract();
        contract.setStatus(status);
        contract.setStartDate(today.minusDays(1));
        contract.setEndDate(today.plusDays(1));
        when(occupyingQuery.getResultList()).thenReturn(List.of(contract));
        return contract;
    }

    private RoomResident activeResident() {
        var resident = new RoomResident();
        resident.setResidentId(5);
        resident.setRoom(room);
        resident.setStartDate(today);
        resident.setIsActive(true);
        when(em.find(RoomResident.class, 5)).thenReturn(resident);
        return resident;
    }

    private static ResidentRequest residentRequest(LocalDate start, LocalDate end) {
        return new ResidentRequest("Nguyễn An", null, null, null, start, null, null, null, end);
    }

    @Test
    void futureRegistrationIsRejectedForRoommate() {
        when(countQuery.getSingleResult()).thenReturn(0L);
        var req = new ResidentRequest("Nguyễn An", null, null, null, null,
                null, null, LocalDate.of(2026, 11, 17));
        assertThrows(BusinessException.class, () -> service.addResident(1, req, 5, "ip"));
        verify(em, never()).persist(any(RoomResident.class));
    }

    @Test
    void dueListCombinesBothRolesAndFiltersByPropertyAndDeadline() {
        var contract = primaryContract();
        var roommate = new RoomResident();
        roommate.setResidentId(3);
        roommate.setRoom(room);
        roommate.setStartDate(today.minusDays(31));
        var exempt = new RoomResident();
        exempt.setRoom(room);
        exempt.setStartDate(today.minusDays(31));
        exempt.setTempResidenceExempt(true);
        var later = new RoomResident();
        later.setRoom(room);
        later.setStartDate(today.minusDays(22));
        when(em.createQuery(any(String.class), eq(RoomResident.class))).thenReturn(residentsQuery);
        when(residentsQuery.getResultList()).thenReturn(List.of(roommate, exempt, later));
        when(primaryQuery.getResultList()).thenReturn(List.<Object[]>of(new Object[]{contract, today.minusDays(23)}));

        var due = service.tempResidenceDue(1);

        assertEquals(List.of("ROOMMATE", "PRIMARY"), due.stream().map(p -> p.role()).toList());
        assertTrue(due.get(0).overdue());
        assertEquals(today.plusDays(7), due.get(1).dueDate());
        assertFalse(due.get(1).overdue());
        verify(primaryQuery).setParameter("pid", 1);
        verify(residentsQuery).setParameter("pid", 1);
    }

    @Test
    void primaryRegistrationUsesContractAndStoresDateAndReceptionNote() {
        var contract = primaryContract();
        var result = service.updatePrimaryResidence(11, new TempResidenceRequest("REGISTERED", today, "  Hồ sơ 13  "), 5, "ip");

        assertEquals(today, contract.getTempResidenceRegisteredOn());
        assertEquals("Hồ sơ 13", contract.getTempResidenceNote());
        assertEquals("REGISTERED", result.residence().status());
        assertEquals(today.plusDays(10), result.dueDate());
        verify(primaryQuery).setParameter("id", 11);
        verify(activityLogService).log(eq(5), eq("UPDATE_TENANT_TEMP_RESIDENCE"), any(String.class), eq("ip"));
    }

    @Test
    void roommateCanMarkExemptAndReopenReminder() {
        var roommate = new RoomResident();
        roommate.setResidentId(3);
        roommate.setRoom(room);
        roommate.setStartDate(today.minusDays(31));
        roommate.setTempResidenceRegisteredOn(today);
        roommate.setIsActive(true);
        when(em.find(RoomResident.class, 3)).thenReturn(roommate);

        var exempt = service.updateRoommateResidence(3, new TempResidenceRequest("EXEMPT", null, "Đã thường trú"), 5, "ip");
        assertEquals("EXEMPT", exempt.residence().status());
        assertFalse(exempt.residence().dueSoon());

        var pending = service.updateRoommateResidence(3, new TempResidenceRequest("PENDING", null, null), 5, "ip");
        assertEquals("PENDING", pending.residence().status());
        assertTrue(pending.overdue());
    }

    private RentalContract primaryContract() {
        var contract = new RentalContract();
        contract.setContractId(11);
        contract.setTenant(tenant);
        contract.setRoom(room);
        contract.setStartDate(today.minusDays(20));
        when(em.createQuery(any(String.class), eq(Object[].class))).thenReturn(primaryQuery);
        when(primaryQuery.setParameter(any(String.class), any())).thenReturn(primaryQuery);
        when(primaryQuery.getResultList()).thenReturn(List.<Object[]>of(new Object[]{contract, null}));
        return contract;
    }

    @Test
    void removingResidentEndsStayToday() {
        RoomResident r = new RoomResident();
        r.setResidentId(5);
        r.setRoom(room);
        r.setFullName("Tran B");
        r.setIsActive(true);
        when(em.find(RoomResident.class, 5)).thenReturn(r);
        service.removeResident(5, 5, "ip");
        assertEquals(false, r.getIsActive());
        assertEquals(LocalDate.of(2026, 11, 16), r.getEndDate());
    }
}
