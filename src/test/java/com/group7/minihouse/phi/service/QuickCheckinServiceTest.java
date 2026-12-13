package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.group7.minihouse.chi.dto.TenantDTO;
import com.group7.minihouse.chi.repository.TenantRepository;
import com.group7.minihouse.chi.service.TenantService;
import com.group7.minihouse.phi.dto.OccupancyDtos.ResidentRequest;
import com.group7.minihouse.phi.dto.OccupancyDtos.ResidentResponse;
import com.group7.minihouse.phi.dto.OccupancyDtos.VehicleRequest;
import com.group7.minihouse.phi.dto.QuickCheckinDtos.QuickCheckinRequest;
import com.group7.minihouse.phi.dto.QuickCheckinDtos.QuickVehicle;
import com.group7.minihouse.phi.repository.RentalContractRepository;
import com.group7.minihouse.phi.repository.TenantReadRepository;
import com.group7.minihouse.shared.entity.ContractTemplate;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.ServiceRatePlan;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.exception.BusinessException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

@ExtendWith(MockitoExtension.class)
class QuickCheckinServiceTest {

    private static final int ROOM = 1;
    private static final int TENANT = 7;
    private static final int ACTOR = 5;
    private static final int CONTRACT = 21;
    private static final int RESIDENT = 31;
    private static final String PHONE = "0900000001";
    private static final String ID = "012345678901";
    private static final String NAME = "Nguyễn Văn An";
    private static final String IP = "127.0.0.1";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-14T00:00:00Z"), ZoneOffset.UTC);
    private static final LocalDate MOVED_IN = LocalDate.of(2026, 12, 5);
    private static final ResidentRequest ROOMMATE = new ResidentRequest("Nguyễn Minh", null, null, "Em", null);
    private static final VehicleRequest VEHICLE = new VehicleRequest("59A1-12345", "MOTORBIKE", "Honda", "Đỏ", null);

    @Mock TenantRepository tenants;
    @Mock TenantReadRepository contractTenants;
    @Mock TenantService tenantService;
    @Mock RentalContractRepository contracts;
    @Mock OccupancyService occupancy;
    @Mock ActivityLogService activity;
    @Mock EntityManager em;
    @Mock TypedQuery<ContractTemplate> templates;
    @Mock TypedQuery<ServiceRatePlan> ratePlans;
    @Mock PlatformTransactionManager transactionManager;
    @Mock TransactionStatus transaction;

    private QuickCheckinService service;
    private RentalContract fixture;
    private RentalContract saved;

    @BeforeEach
    void setUp() {
        var contractService = new ContractService(contracts, null, contractTenants, null, em, null, null, null,
                activity, null, null, null, null, null, null);
        service = new QuickCheckinService(tenants, tenantService, contracts, contractService, occupancy, activity, CLOCK);
        fixture = ContractFixtures.completeContract();
    }

    @Test
    void createsTenantContractDraftResidentsVehiclesInOneTransaction() {
        allowDraftCreation();
        allowTenantCreation();
        when(occupancy.addResident(eq(ROOM), any(), eq(ACTOR), eq(IP))).thenReturn(new ResidentResponse(
                RESIDENT, ROOM, ROOMMATE.fullName(), null, null, ROOMMATE.relationship(), MOVED_IN, null, null,
                null, null, null, null, null));
        var req = new QuickCheckinRequest(ROOM, NAME, "090 000 0001", "012.345.678.901", MOVED_IN, 3,
                false, List.of(ROOMMATE), List.of(new QuickVehicle(VEHICLE, 0)));

        var result = transactionalService().checkin(req, ACTOR, IP);

        assertEquals("CREATED", result.status());
        assertEquals(TENANT, result.tenantId());
        assertEquals(CONTRACT, result.contractId());
        assertEquals(MOVED_IN, result.movedInOn());
        assertEquals(MOVED_IN.plusMonths(3).minusDays(1), result.endDate());
        assertEquals(fixture.getRoom().getBaseRentPrice(), saved.getMonthlyRentPrice());
        assertEquals(fixture.getRoom().getDepositAmount(), saved.getDepositAmount());
        assertNull(saved.getPaymentMethod());
        var profile = ArgumentCaptor.forClass(TenantDTO.CreateRequest.class);
        var order = inOrder(em, tenants, tenantService, contracts, occupancy, activity);
        order.verify(em).refresh(fixture.getRoom(), LockModeType.PESSIMISTIC_WRITE);
        order.verify(tenants).findByIdentityNumber(ID);
        order.verify(tenantService).createTenant(profile.capture());
        order.verify(contracts).save(saved);
        order.verify(occupancy).addResident(ROOM,
                new ResidentRequest(ROOMMATE.fullName(), null, null, ROOMMATE.relationship(), MOVED_IN), ACTOR, IP);
        order.verify(occupancy).addVehicle(TENANT, new VehicleRequest(VEHICLE.licensePlate(), VEHICLE.vehicleType(),
                VEHICLE.brand(), VEHICLE.color(), RESIDENT), ACTOR, IP);
        order.verify(activity).log(eq(ACTOR), eq("QUICK_CHECKIN"), contains(saved.getContractCode()), eq(IP));
        assertEquals(PHONE, profile.getValue().getPhoneNumber());
        assertEquals(ID, profile.getValue().getIdentityNumber());
        verify(transactionManager).getTransaction(any());
        verify(transactionManager).commit(transaction);
    }

    @Test
    void neverActivates() {
        allowDraftCreation();
        allowTenantCreation();

        service.checkin(request(NAME, ID, MOVED_IN, 1, false), ACTOR, IP);

        assertEquals("DRAFT", saved.getStatus());
        assertEquals("VACANT", saved.getRoom().getStatus());
        assertNull(saved.getHandoverDate());
        assertEquals(MOVED_IN, saved.getStartDate());
        assertEquals(MOVED_IN, saved.getMovedInOn());
    }

    @Test
    void defaultTermIs12MonthsAndEndDateReturned() {
        allowDraftCreation();
        allowTenantCreation();

        var result = service.checkin(request(NAME, ID, MOVED_IN, null, false), ACTOR, IP);

        assertEquals(MOVED_IN.plusMonths(12).minusDays(1), saved.getEndDate());
        assertEquals(saved.getEndDate(), result.endDate());
    }

    @Test
    void secondSaveReturnsSameContractAndDoesNotPersistAgain() {
        allowDraftCreation();
        allowTenantCreation();
        when(tenants.findByIdentityNumber(ID)).thenAnswer(call -> saved == null
                ? Optional.empty() : Optional.of(fixture.getTenant()));
        when(contracts.findFirstByRoomRoomIdAndTenantTenantIdAndStatusAndMovedInOnIsNotNullOrderByContractIdDesc(
                ROOM, TENANT, "DRAFT")).thenAnswer(call -> Optional.ofNullable(saved));

        var first = service.checkin(request(NAME, ID, MOVED_IN, null, false), ACTOR, IP);
        var repeat = new QuickCheckinRequest(ROOM, "nguyen   van an", PHONE, ID, MOVED_IN.plusDays(1), 2,
                false, List.of(ROOMMATE), List.of(new QuickVehicle(VEHICLE, 9)));
        var second = service.checkin(repeat, ACTOR, IP);

        assertEquals("REUSED", second.status());
        assertEquals(first.contractId(), second.contractId());
        assertEquals(first.movedInOn(), second.movedInOn());
        assertEquals(first.endDate(), second.endDate());
        verify(tenantService).createTenant(any());
        verify(contracts).save(any());
        verify(activity).log(eq(ACTOR), eq("QUICK_CHECKIN"), anyString(), eq(IP));
        verifyNoInteractions(occupancy);
    }

    @Test
    void otherTenantSameRoomConflicts() {
        allowRoomLookup();
        when(tenants.findByIdentityNumber(ID)).thenReturn(Optional.of(fixture.getTenant()));
        when(contractTenants.findById(TENANT)).thenReturn(Optional.of(fixture.getTenant()));
        when(contracts.countLiveByRoom(ROOM, 0)).thenReturn(1L);

        var error = assertThrows(BusinessException.class,
                () -> service.checkin(request(NAME, ID, MOVED_IN, null, false), ACTOR, IP));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertTrue(error.getMessage().contains("Phòng đã có hợp đồng"));
        verify(contracts, never()).save(any());
        verifyNoInteractions(tenantService, occupancy, activity);
    }

    @Test
    void phoneAndIdOnDifferentProfilesConflict() {
        allowRoomLookup();
        var phoneOwner = new Tenant();
        phoneOwner.setTenantId(8);
        phoneOwner.setFullName("Lê Thị Bình");
        phoneOwner.setPhoneNumber("090 000 0001");
        phoneOwner.setIdentityNumber("079198765432");
        fixture.getTenant().setPhoneNumber("0900000002");
        fixture.setStatus("DRAFT");
        fixture.setMovedInOn(MOVED_IN);
        when(tenants.findByPhoneNumberLike("%0%9%0%0%0%0%0%0%0%1%")).thenReturn(List.of(phoneOwner));
        when(tenants.findByIdentityNumber(ID)).thenReturn(Optional.of(fixture.getTenant()));
        when(contracts.findByTenantTenantIdOrderByStartDateDesc(phoneOwner.getTenantId())).thenReturn(List.of());
        when(contracts.findByTenantTenantIdOrderByStartDateDesc(TENANT)).thenReturn(List.of(fixture));

        var error = assertThrows(BusinessException.class,
                () -> service.checkin(request(NAME, ID, MOVED_IN, null, true), ACTOR, IP));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        for (String part : List.of(NAME, "Lê Thị Bình", "090 000 0001", "0900000002", "********8901",
                "********5432", "P101", "màn Khách hàng")) {
            assertTrue(error.getMessage().contains(part), error.getMessage());
        }
        assertFalse(error.getMessage().contains(ID));
        assertFalse(error.getMessage().contains(phoneOwner.getIdentityNumber()));
        verify(tenants, never()).save(any());
        verify(contracts, never()).save(any());
        verify(em, never()).persist(any());
        verifyNoInteractions(tenantService, occupancy, activity);
    }

    @Test
    void sameIdDifferentNameNeedsConfirm() {
        allowRoomLookup();
        when(tenants.findByIdentityNumber(ID)).thenReturn(Optional.of(fixture.getTenant()));

        var result = service.checkin(request("Nguyễn Văn Nam", ID, MOVED_IN, null, false), ACTOR, IP);

        assertEquals("NEEDS_CONFIRM", result.status());
        assertEquals(TENANT, result.existing().tenantId());
        assertEquals(NAME, result.existing().fullName());
        assertEquals(PHONE, result.existing().phone());
        assertEquals("********8901", result.existing().idMasked());
        assertNull(result.contractId());
        verifyNoInteractions(tenantService, occupancy, activity);
        verify(contracts, never()).save(any()); // chỉ được đọc (kiểm tra phòng khác), không ghi gì
    }

    @Test
    void sameIdDifferentNameConfirmedReusesTenant() {
        allowDraftCreation();
        when(tenants.findByIdentityNumber(ID)).thenReturn(Optional.of(fixture.getTenant()));

        var result = service.checkin(request("Nguyễn Văn Nam", ID, MOVED_IN, null, true), ACTOR, IP);

        assertEquals("CREATED", result.status());
        assertEquals(TENANT, result.tenantId());
        assertEquals(NAME, saved.getTenant().getFullName());
        verifyNoInteractions(tenantService);
        verify(tenants, never()).save(any());
    }

    @Test
    void tenantHoldingAnotherRoomIsRejected() {
        allowRoomLookup();
        var elsewhere = ContractFixtures.completeContract();
        elsewhere.getRoom().setRoomId(2);
        elsewhere.getRoom().setRoomCode("P202");
        elsewhere.setStatus("ACTIVE");
        elsewhere.setTenant(fixture.getTenant());
        when(tenants.findByIdentityNumber(ID)).thenReturn(Optional.of(fixture.getTenant()));
        when(contracts.findByTenantTenantIdOrderByStartDateDesc(TENANT)).thenReturn(List.of(elsewhere));

        var error = assertThrows(BusinessException.class,
                () -> service.checkin(request(NAME, ID, MOVED_IN, null, false), ACTOR, IP));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        for (String part : List.of(NAME, "P202", "Trả phòng")) {
            assertTrue(error.getMessage().contains(part), error.getMessage());
        }
        verifyNoInteractions(tenantService, occupancy);
    }

    @Test
    void otherRoomBlocksBeforeAskingToConfirmTheName() {
        allowRoomLookup();
        var elsewhere = ContractFixtures.completeContract();
        elsewhere.getRoom().setRoomId(2);
        elsewhere.getRoom().setRoomCode("P202");
        elsewhere.setStatus("ACTIVE");
        elsewhere.setTenant(fixture.getTenant());
        when(tenants.findByIdentityNumber(ID)).thenReturn(Optional.of(fixture.getTenant()));
        when(contracts.findByTenantTenantIdOrderByStartDateDesc(TENANT)).thenReturn(List.of(elsewhere));

        // họ tên nhập khác hồ sơ: vẫn là lỗi 409 chứ không phải "cần xác nhận"
        var error = assertThrows(BusinessException.class,
                () -> service.checkin(request("Nguyễn Văn Nam", ID, MOVED_IN, null, false), ACTOR, IP));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
    }

    @Test
    void endedContractOfAnotherRoomDoesNotBlock() {
        allowDraftCreation();
        var ended = ContractFixtures.completeContract();
        ended.getRoom().setRoomId(2);
        ended.setStatus("TERMINATED");
        ended.setTenant(fixture.getTenant());
        when(tenants.findByIdentityNumber(ID)).thenReturn(Optional.of(fixture.getTenant()));
        when(contracts.findByTenantTenantIdOrderByStartDateDesc(TENANT)).thenReturn(List.of(ended));

        assertEquals("CREATED", service.checkin(request(NAME, ID, MOVED_IN, null, false), ACTOR, IP).status());
    }

    @Test
    void failureInVehicleDoesNotSwallowException() {
        allowDraftCreation();
        allowTenantCreation();
        var failure = new BusinessException(HttpStatus.CONFLICT, "Biển số đã được đăng ký");
        when(occupancy.addVehicle(TENANT, VEHICLE, ACTOR, IP)).thenThrow(failure);
        var req = new QuickCheckinRequest(ROOM, NAME, PHONE, ID, MOVED_IN, null, false,
                List.of(), List.of(new QuickVehicle(VEHICLE, null)));

        var transactional = transactionalService();
        assertSame(failure, assertThrows(BusinessException.class, () -> transactional.checkin(req, ACTOR, IP)));
        verify(transactionManager).rollback(transaction);
        verify(transactionManager, never()).commit(any());
        verify(activity, never()).log(eq(ACTOR), eq("QUICK_CHECKIN"), anyString(), eq(IP));
    }

    @Test
    void movedInTooFarInFutureRejected() {
        var req = request(NAME, ID, LocalDate.now(CLOCK).plusDays(31), null, false);

        var error = assertThrows(BusinessException.class, () -> service.checkin(req, ACTOR, IP));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertTrue(error.getMessage().contains("30 ngày"));
        verifyNoInteractions(em, tenantService, contracts, occupancy, activity);
    }

    @Test
    void missingCccdRejected() {
        var error = assertThrows(BusinessException.class,
                () -> service.checkin(request(NAME, null, MOVED_IN, null, false), ACTOR, IP));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertTrue(error.getMessage().contains("CCCD"));
        verifyNoInteractions(em, tenantService, contracts, occupancy, activity);
    }

    @Test
    void vehicleCannotReferenceAnExistingResidentById() {
        allowRoomLookup();
        var existingResidentVehicle = new VehicleRequest(VEHICLE.licensePlate(), VEHICLE.vehicleType(), null, null, 99);
        var req = new QuickCheckinRequest(ROOM, NAME, PHONE, ID, MOVED_IN, null, false,
                List.of(), List.of(new QuickVehicle(existingResidentVehicle, null)));

        var error = assertThrows(BusinessException.class, () -> service.checkin(req, ACTOR, IP));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        verifyNoInteractions(tenantService, occupancy, activity);
        verify(contracts, never()).save(any());
    }

    private void allowRoomLookup() {
        when(em.find(Room.class, ROOM)).thenReturn(fixture.getRoom());
    }

    private void allowDraftCreation() {
        allowRoomLookup();
        when(contractTenants.findById(TENANT)).thenReturn(Optional.of(fixture.getTenant()));
        when(em.createQuery(anyString(), eq(ContractTemplate.class))).thenReturn(templates);
        when(templates.setMaxResults(1)).thenReturn(templates);
        when(templates.setLockMode(LockModeType.PESSIMISTIC_WRITE)).thenReturn(templates);
        when(templates.getResultList()).thenReturn(List.of(fixture.getTemplate()));
        when(em.createQuery(anyString(), eq(ServiceRatePlan.class))).thenReturn(ratePlans);
        when(ratePlans.setParameter(anyString(), any())).thenReturn(ratePlans);
        when(ratePlans.setMaxResults(1)).thenReturn(ratePlans);
        when(contracts.save(any(RentalContract.class))).thenAnswer(call -> {
            saved = call.getArgument(0);
            saved.setContractId(CONTRACT);
            return saved;
        });
        when(contracts.findById(CONTRACT)).thenAnswer(call -> Optional.of(saved));
    }

    private void allowTenantCreation() {
        var profile = new TenantDTO();
        profile.setTenantId(TENANT);
        when(tenantService.createTenant(any())).thenReturn(profile);
    }

    private QuickCheckinService transactionalService() {
        when(transactionManager.getTransaction(any())).thenReturn(transaction);
        var proxy = new ProxyFactory(service);
        proxy.addAdvice(new TransactionInterceptor((TransactionManager) transactionManager,
                new AnnotationTransactionAttributeSource()));
        return (QuickCheckinService) proxy.getProxy();
    }

    private static QuickCheckinRequest request(String name, String id, LocalDate movedInOn, Integer termMonths,
                                               boolean confirmSameName) {
        return new QuickCheckinRequest(ROOM, name, PHONE, id, movedInOn, termMonths, confirmSameName, null, null);
    }
}
