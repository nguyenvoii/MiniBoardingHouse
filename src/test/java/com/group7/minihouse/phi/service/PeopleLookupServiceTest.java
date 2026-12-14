package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.group7.minihouse.phi.dto.PeopleDtos.PersonRow;
import com.group7.minihouse.phi.dto.PeopleDtos.VehicleHit;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.RoomResident;
import com.group7.minihouse.shared.entity.ShortStayGuest;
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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PeopleLookupServiceTest {

    @Mock EntityManager em;
    @Mock TypedQuery<RentalContract> contracts;
    @Mock TypedQuery<RoomResident> residents;
    @Mock TypedQuery<ShortStayGuest> guests;
    @Mock TypedQuery<TenantVehicle> vehicleQuery;

    private final LocalDate today = LocalDate.of(2026, 12, 14);
    private PeopleLookupService service;
    private Tenant tenant;
    private Room room;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-13T18:00:00Z"), ZoneId.of("Asia/Ho_Chi_Minh"));
        service = new PeopleLookupService(em, clock);
        Property property = new Property();
        property.setPropertyId(1);
        when(em.find(Property.class, 1)).thenReturn(property);
        room = new Room();
        room.setRoomId(11);
        room.setRoomCode("P101");
        room.setProperty(property);
        tenant = new Tenant();
        tenant.setTenantId(7);
        tenant.setFullName("Nguyễn An");
        tenant.setPhoneNumber("0901234567");
        tenant.setIdentityNumber("079123456789");

        mockQuery(RentalContract.class, contracts);
        mockQuery(RoomResident.class, residents);
        mockQuery(ShortStayGuest.class, guests);
        mockQuery(TenantVehicle.class, vehicleQuery);
    }

    @Test
    void holderWithMovedInIsListedBeforeActive() {
        // người đứng tên mang contractId để giao diện mở đúng hợp đồng chờ hoàn tất
        RentalContract contract = contract("DRAFT");
        contract.setMovedInOn(today.minusDays(3));
        contract.setContractId(77);
        when(contracts.getResultList()).thenReturn(List.of(contract));

        PersonRow row = service.search(1, null, false).get(0);

        assertEquals("HOLDER", row.kind());
        assertEquals(77, row.contractId());
        assertEquals(7, row.tenantId());
        assertEquals("Nguyễn An", row.holderName());
        assertNull(row.residentId());
        assertEquals(today.minusDays(3), row.since());
        assertTrue(row.livingNoBilling());
        assertEquals("PENDING", row.tempResidenceStatus());
        verify(em).createQuery(contains("c.status in :preEffective and c.movedInOn is not null"),
                eq(RentalContract.class));
        verify(contracts).setParameter("preEffective", ContractLifecycle.PRE_EFFECTIVE);
        verify(contracts).setParameter("propertyId", 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "EXPIRING_SOON", "EXPIRED"})
    void holderLiveContractListed(String status) {
        RentalContract contract = contract(status);
        contract.setTempResidenceRegisteredOn(today);
        when(contracts.getResultList()).thenReturn(List.of(contract));

        PersonRow row = service.search(1, "ngUYỄn aN", false).get(0);

        assertEquals("HOLDER", row.kind());
        assertEquals("Nguyễn An", row.fullName());
        assertEquals("P101", row.roomCode());
        assertEquals(11, row.roomId());
        assertEquals(contract.getStartDate(), row.since());
        assertEquals("REGISTERED", row.tempResidenceStatus());
        assertFalse(row.livingNoBilling());
        verify(em).createQuery(contains("c.status in ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED')"),
                eq(RentalContract.class));
    }

    @Test
    void inactiveResidentNotListed() {
        when(residents.getResultList()).thenReturn(List.of());

        assertTrue(service.search(1, null, false).isEmpty());

        verify(em).createQuery(contains("r.isActive = true"), eq(RoomResident.class));
        verify(residents).setParameter("propertyId", 1);
    }

    @Test
    void shortStayOnlyWithinDates() {
        ShortStayGuest guest = new ShortStayGuest();
        guest.setRoom(room);
        guest.setFullName("Lê Khách");
        guest.setArrivalDate(today);
        guest.setDepartureDate(today);
        when(guests.getResultList()).thenReturn(List.of(guest));

        PersonRow row = service.search(1, " ", false).get(0);

        assertEquals("SHORT_STAY", row.kind());
        assertEquals(today, row.since());
        assertNull(row.tempResidenceStatus());
        assertNull(row.tenantId());
        assertNull(row.holderName());
        assertNull(row.residentId());
        assertTrue(row.plates().isEmpty());
        verify(em).createQuery(contains("g.cancelledAt is null"), eq(ShortStayGuest.class));
        verify(em).createQuery(contains("g.arrivalDate <= :today and g.departureDate >= :today"),
                eq(ShortStayGuest.class));
        verify(guests).setParameter("today", today);
        verify(guests).setParameter("propertyId", 1);
    }

    @Test
    void shortStayLinksToCurrentRoomHolderInsteadOfOriginalHost() {
        ShortStayGuest guest = new ShortStayGuest();
        guest.setRoom(room);
        guest.setFullName("Lê Khách");
        guest.setArrivalDate(today);
        RentalContract originalContract = contract("TERMINATED");
        Tenant originalHost = new Tenant();
        originalHost.setTenantId(22);
        originalHost.setFullName("Khách cũ");
        originalContract.setTenant(originalHost);
        guest.setContract(originalContract);
        when(guests.getResultList()).thenReturn(List.of(guest));
        when(contracts.getResultList()).thenReturn(List.of(contract("ACTIVE")));

        PersonRow row = service.search(1, "Lê Khách", false).get(0);

        assertEquals(7, row.tenantId());
        assertEquals("Nguyễn An", row.holderName());
        assertNull(row.residentId());
    }

    @Test
    void idMaskedKeepsLast4() {
        when(contracts.getResultList()).thenReturn(List.of(contract("ACTIVE")));

        assertEquals("********6789", service.search(1, "079123", false).get(0).idNumber());
        assertEquals("079123456789", service.search(1, null, true).get(0).idNumber());
        tenant.setIdentityNumber("1234");
        assertEquals("****", service.search(1, null, false).get(0).idNumber());
        tenant.setIdentityNumber("12");
        assertEquals("**", service.search(1, null, false).get(0).idNumber());
        tenant.setIdentityNumber(null);
        assertNull(service.search(1, null, false).get(0).idNumber());
    }

    @Test
    void plateSearchMatchesPartialNormalized() {
        when(contracts.getResultList()).thenReturn(List.of(contract("ACTIVE")));
        when(vehicleQuery.getResultList()).thenReturn(List.of(vehicle("59A1-123.45", "59A112345", null)));

        assertEquals(List.of("59A1-123.45"), service.search(1, "123 45", false).get(0).plates());
        assertTrue(service.search(1, "1 2", false).isEmpty());

        assertEquals(List.of(new VehicleHit("59A1-123.45", "MOTORBIKE", "Nguyễn An", "P101", "HOLDER", 7, "Nguyễn An")),
                service.vehicles(1, "123 45"));
        verify(vehicleQuery).setParameter("plate", "%12345%");
        verify(contracts).setParameter("occupying", ContractLifecycle.OCCUPYING_ALL);
    }

    @Test
    void plateQueryUnder3Rejected() {
        var error = assertThrows(BusinessException.class, () -> service.vehicles(1, " -1.2 "));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertEquals("Nhập ít nhất 3 ký tự của biển số", error.getMessage());
        verifyNoInteractions(vehicleQuery);
    }

    @Test
    void unknownPlateReturnsEmpty() {
        assertTrue(service.vehicles(1, "999.99").isEmpty());

        verify(em).createQuery(contains("v.plateNormalized like :plate"),
                eq(TenantVehicle.class));
        verify(vehicleQuery).setParameter("plate", "%99999%");
        verify(vehicleQuery).setParameter("propertyId", 1);
    }

    @Test
    void residentVehicleGoesToResidentRow() {
        RoomResident resident = new RoomResident();
        resident.setResidentId(17);
        resident.setRoom(room);
        resident.setFullName("Bảo Linh");
        resident.setIsActive(true);
        resident.setStartDate(today);
        resident.setIdentityNumber("079123456789");
        resident.setTempResidenceExempt(true);
        when(contracts.getResultList()).thenReturn(List.of(contract("ACTIVE")));
        when(residents.getResultList()).thenReturn(List.of(resident));
        TenantVehicle vehicle = vehicle("59A1-123.45", "59A112345", resident);
        Tenant registeredBy = new Tenant();
        registeredBy.setTenantId(22);
        registeredBy.setFullName("Khách cũ");
        vehicle.setTenant(registeredBy);
        when(vehicleQuery.getResultList()).thenReturn(List.of(vehicle));

        var rows = service.search(1, null, false);

        assertEquals(List.of("RESIDENT", "HOLDER"), rows.stream().map(PersonRow::kind).toList());
        assertEquals("EXEMPT", rows.get(0).tempResidenceStatus());
        assertEquals(today, rows.get(0).since());
        assertEquals(7, rows.get(0).tenantId());
        assertEquals("Nguyễn An", rows.get(0).holderName());
        assertEquals(17, rows.get(0).residentId());
        assertEquals("********6789", rows.get(0).idNumber());
        assertEquals(List.of("59A1-123.45"), rows.get(0).plates());
        assertTrue(rows.get(1).plates().isEmpty());
        assertEquals(List.of(new VehicleHit("59A1-123.45", "MOTORBIKE", "Bảo Linh", "P101", "RESIDENT", 7, "Nguyễn An")),
                service.vehicles(1, "12345"));
        verify(contracts).setParameter("roomIds", List.of(11));
    }

    @Test
    void residentAndVehicleHaveNoHolderWhenRoomHasNoOccupyingContract() {
        RoomResident resident = new RoomResident();
        resident.setResidentId(17);
        resident.setRoom(room);
        resident.setFullName("Bảo Linh");
        when(residents.getResultList()).thenReturn(List.of(resident));
        when(vehicleQuery.getResultList()).thenReturn(List.of(vehicle("59A1-123.45", "59A112345", resident)));

        PersonRow row = service.search(1, null, false).get(0);
        assertEquals(17, row.residentId());
        assertNull(row.tenantId());
        assertNull(row.holderName());

        VehicleHit hit = service.vehicles(1, "12345").get(0);
        assertNull(hit.tenantId());
        assertNull(hit.holderName());
    }

    @Test
    void holderVehicleUsesLatestOccupyingContractInProperty() {
        RentalContract latest = contract("DRAFT");
        Room latestRoom = new Room();
        latestRoom.setRoomId(12);
        latestRoom.setRoomCode("P102");
        latestRoom.setProperty(room.getProperty());
        latest.setRoom(latestRoom);
        when(contracts.getResultList()).thenReturn(List.of(latest, contract("EXPIRED")));
        when(vehicleQuery.getResultList()).thenReturn(List.of(vehicle("59A1-123.45", "59A112345", null)));

        assertEquals("P102", service.vehicles(1, "12345").get(0).roomCode());

        verify(em).createQuery(contains("order by c.startDate desc, c.contractId desc"),
                eq(RentalContract.class));
        verify(contracts).setParameter("propertyId", 1);
    }

    @Test
    void propertyIsRequiredAndMustExist() {
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(BusinessException.class, () -> service.search(null, null, false)).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(BusinessException.class, () -> service.vehicles(null, "123")).getStatus());
        var error = assertThrows(BusinessException.class, () -> service.search(99, null, false));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
        assertEquals("Khu trọ không tồn tại", error.getMessage());
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(BusinessException.class, () -> service.vehicles(99, "123")).getStatus());
        verifyNoInteractions(contracts, residents, guests, vehicleQuery);
    }

    private <T> void mockQuery(Class<T> resultType, TypedQuery<T> query) {
        when(em.createQuery(any(String.class), eq(resultType))).thenReturn(query);
        when(query.setParameter(any(String.class), any())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of());
    }

    private RentalContract contract(String status) {
        RentalContract contract = new RentalContract();
        contract.setTenant(tenant);
        contract.setRoom(room);
        contract.setStatus(status);
        contract.setStartDate(today.minusDays(1));
        return contract;
    }

    private TenantVehicle vehicle(String plate, String normalized, RoomResident resident) {
        TenantVehicle vehicle = new TenantVehicle();
        vehicle.setTenant(tenant);
        vehicle.setResident(resident);
        vehicle.setLicensePlate(plate);
        vehicle.setPlateNormalized(normalized);
        vehicle.setVehicleType("MOTORBIKE");
        vehicle.setIsActive(true);
        return vehicle;
    }
}
