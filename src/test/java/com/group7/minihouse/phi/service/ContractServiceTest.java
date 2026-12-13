package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.group7.minihouse.chi.repository.PropertyRepository;
import com.group7.minihouse.chi.repository.RoomRepository;
import com.group7.minihouse.phi.dto.ContractDtos.AdjustRequest;
import com.group7.minihouse.phi.dto.ContractDtos.ContractResponse;
import com.group7.minihouse.phi.dto.ContractDtos.ContractSearch;
import com.group7.minihouse.phi.dto.ContractDtos.CreateContractRequest;
import com.group7.minihouse.phi.dto.ContractDtos.PricingRequest;
import com.group7.minihouse.phi.dto.ContractDtos.TerminateRequest;
import com.group7.minihouse.phi.dto.ContractDtos.TransferRequest;
import com.group7.minihouse.phi.dto.UtilityConfigDtos.RoomConfigRequest;
import com.group7.minihouse.phi.repository.ContractAddendumRepository;
import com.group7.minihouse.phi.repository.ContractAdjustmentRepository;
import com.group7.minihouse.phi.repository.ContractChangeRequestRepository;
import com.group7.minihouse.phi.repository.ContractSignatureRepository;
import com.group7.minihouse.phi.repository.ContractVersionRepository;
import com.group7.minihouse.phi.repository.RentalContractRepository;
import com.group7.minihouse.phi.repository.TenantReadRepository;
import com.group7.minihouse.phi.repository.UserRepository;
import com.group7.minihouse.shared.entity.ContractAdjustment;
import com.group7.minihouse.shared.entity.ContractSignature;
import com.group7.minihouse.shared.entity.ContractTemplate;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.entity.User;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.export.TableExporter;
import com.group7.minihouse.shared.storage.FileStorage;
import com.group7.minihouse.toan.service.MeterReadingService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

/** UC41-51 hop dong thue phong (Mockito, khong can DB). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ContractServiceTest {

    @Mock RentalContractRepository repo;
    @Mock ContractAdjustmentRepository adjustmentRepo;
    @Mock TenantReadRepository tenantRepo;
    @Mock UserRepository userRepo;
    @Mock EntityManager em;
    @Mock FileStorage fileStorage;
    @Mock TableExporter exporter;
    @Mock MeterReadingService meterService;
    @Mock ActivityLogService activityLogService;
    @Mock Query query;
    @Mock TypedQuery<ContractTemplate> defaultTemplates;
    @Mock TypedQuery<com.group7.minihouse.shared.entity.ServiceRatePlan> ratePlans;
    @Mock org.springframework.context.ApplicationEventPublisher publisher;
    @Mock DepositService depositService;
    @Mock ContractVersionRepository versions;
    @Mock ContractSignatureRepository signatures;
    @Mock ContractChangeRequestRepository changeRequests;
    @Mock ContractAddendumRepository addenda;

    ContractService service;
    Room room;
    Room room2;
    Tenant tenant;

    @BeforeEach
    void setUp() {
        service = new ContractService(repo, adjustmentRepo, tenantRepo, userRepo, em, fileStorage, exporter,
                meterService, activityLogService, new ContractEndService(publisher, em), depositService,
                versions, signatures, changeRequests, addenda);
        room = room(1, "P101", "VACANT");
        room2 = room(2, "P102", "VACANT");
        tenant = new Tenant();
        tenant.setTenantId(7);
        tenant.setFullName("Nguyen Van A");
        tenant.setPhoneNumber("0900000001");
        tenant.setIdentityNumber("012345678901");
        when(em.find(Room.class, 1)).thenReturn(room);
        when(em.find(Room.class, 2)).thenReturn(room2);
        when(tenantRepo.findById(7)).thenReturn(Optional.of(tenant));
        when(repo.save(any(RentalContract.class))).thenAnswer(i -> {
            RentalContract c = i.getArgument(0);
            c.setContractId(100);
            return c;
        });
        when(em.getReference(eq(User.class), anyInt())).thenReturn(new User());
        when(em.createQuery(any(String.class))).thenReturn(query);
        when(query.setParameter(any(String.class), any())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of());
        when(em.createQuery(any(String.class), eq(ContractTemplate.class))).thenReturn(defaultTemplates);
        when(defaultTemplates.setMaxResults(1)).thenReturn(defaultTemplates);
        when(defaultTemplates.setLockMode(LockModeType.PESSIMISTIC_WRITE)).thenReturn(defaultTemplates);
        when(defaultTemplates.getResultList()).thenReturn(List.of(ContractFixtures.completeContract().getTemplate()));
        var ratePlan = new com.group7.minihouse.shared.entity.ServiceRatePlan();
        ratePlan.setElectricUnitPrice(new java.math.BigDecimal("3800"));
        ratePlan.setWaterUnitPrice(new java.math.BigDecimal("16000"));
        when(em.createQuery(any(String.class), eq(com.group7.minihouse.shared.entity.ServiceRatePlan.class))).thenReturn(ratePlans);
        when(ratePlans.setParameter(any(String.class), any())).thenReturn(ratePlans);
        when(ratePlans.setMaxResults(1)).thenReturn(ratePlans);
        when(ratePlans.getResultList()).thenReturn(List.of(ratePlan));
    }

    @Test
    void searchPassesValidatedFiltersAndReturnsRepositoryPage() {
        LocalDate before = LocalDate.now();
        LocalDate startFrom = LocalDate.of(2026, 1, 1);
        LocalDate startTo = LocalDate.of(2026, 12, 31);
        LocalDate endFrom = LocalDate.of(2026, 6, 1);
        LocalDate endTo = LocalDate.of(2027, 6, 1);
        BigDecimal rentMin = new BigDecimal("1000000.25");
        BigDecimal rentMax = new BigDecimal("3000000");
        Set<String> statuses = Set.of("ACTIVE", "EXPIRING_SOON");
        PageRequest page = PageRequest.of(1, 100, Sort.by(Sort.Order.asc("room.roomCode"), Sort.Order.desc("contractId")));
        var row = mock(RentalContractRepository.SearchRow.class);
        LocalDateTime signedAt = startFrom.atStartOfDay();
        var tenantSignature = new ContractSignature();
        tenantSignature.setSignatureId(12);
        tenantSignature.setParty("TENANT");
        tenantSignature.setSignedAt(signedAt);
        tenantSignature.setMethod("PAPER");
        tenantSignature.setSignatureUrl("scan.png");
        var landlordSignature = new ContractSignature();
        landlordSignature.setSignatureId(11);
        landlordSignature.setParty("LANDLORD");
        landlordSignature.setSignedAt(signedAt);
        landlordSignature.setMethod("LEGACY");
        RentalContract contract = contractWithStatus("ACTIVE");
        when(row.getRentalContract()).thenReturn(contract);
        when(row.getVersionNo()).thenReturn(2);
        when(row.getTenantSignature()).thenReturn(tenantSignature);
        when(row.getLandlordSignature()).thenReturn(landlordSignature);
        when(repo.search(eq(3), eq("%p\\%\\_\\[%"), eq(false), eq(statuses), eq(ContractLifecycle.OCCUPYING_ALL),
                any(LocalDate.class), any(LocalDate.class), eq(startFrom), eq(startTo), eq(endFrom), eq(endTo),
                eq(rentMin), eq(rentMax), eq("TRANSFER"), eq(page)))
                .thenReturn(new PageImpl<>(List.of(row), page, 101));

        var response = service.search(new ContractSearch(3, " P%_[ ", "ACTIVE, EXPIRING_SOON,ACTIVE", 30,
                startFrom.toString(), startTo.toString(), endFrom.toString(), endTo.toString(), rentMin, rentMax,
                "BANK_TRANSFER", "roomCode", "asc", 1, 110));

        var dates = ArgumentCaptor.forClass(LocalDate.class);
        verify(repo).search(eq(3), eq("%p\\%\\_\\[%"), eq(false), eq(statuses), eq(ContractLifecycle.OCCUPYING_ALL),
                dates.capture(), dates.capture(), eq(startFrom), eq(startTo), eq(endFrom), eq(endTo),
                eq(rentMin), eq(rentMax), eq("TRANSFER"), eq(page));
        var window = dates.getAllValues();
        assertTrue(!window.get(0).isBefore(before) && !window.get(0).isAfter(LocalDate.now()));
        assertEquals(window.get(0).plusDays(30), window.get(1));
        assertEquals(101, response.getTotalElements());
        assertEquals(2, response.getTotalPages());
        assertEquals(1, response.getPage());
        assertEquals(100, response.getSize());
        assertEquals(List.of("HD1"), response.getItems().stream().map(ContractResponse::contractCode).toList());
        var listed = response.getItems().get(0);
        assertEquals(2, listed.version());
        assertEquals(List.of("LANDLORD", "TENANT"), listed.signatures().stream().map(signature -> signature.party()).toList());
        assertEquals(Boolean.TRUE, listed.signatures().get(1).hasPaperScan());
        verifyNoInteractions(versions, signatures, changeRequests);
    }

    @Test
    void searchKeepsUnfilteredDefaultsAndStableOrder() {
        var page = PageRequest.of(0, 20, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("contractId")));
        when(repo.search(isNull(), eq("%"), eq(true), eq(ContractLifecycle.ALLOWED.keySet()),
                eq(ContractLifecycle.OCCUPYING_ALL), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(),
                isNull(), isNull(), isNull(), eq(page))).thenReturn(new PageImpl<>(List.of(), page, 0));

        var response = service.search(new ContractSearch(null, null, " ", null, null, null, null, null, null,
                null, null, "createdAt", "desc", -1, 0));

        assertEquals(0, response.getTotalElements());
        assertEquals(20, response.getSize());
        assertTrue(response.getItems().isEmpty());
    }

    @Test
    void searchRejectsInvalidFiltersBeforeQuerying() {
        var invalid = new ArrayList<ContractSearch>();
        invalid.add(new ContractSearch(null, null, "ACTIVE,UNKNOWN", null, null, null, null, null,
                null, null, null, "createdAt", "desc", 0, 20));
        invalid.add(new ContractSearch(null, null, "ACTIVE,", null, null, null, null, null,
                null, null, null, "createdAt", "desc", 0, 20));
        for (int days : List.of(0, 366)) {
            invalid.add(new ContractSearch(null, null, null, days, null, null, null, null,
                    null, null, null, "createdAt", "desc", 0, 20));
        }
        invalid.add(new ContractSearch(null, null, null, null, "2026-02-30", null, null, null,
                null, null, null, "createdAt", "desc", 0, 20));
        invalid.add(new ContractSearch(null, null, null, null, null, null, null, "1/6/2026",
                null, null, null, "createdAt", "desc", 0, 20));
        invalid.add(new ContractSearch(null, null, null, null, "2026-12-31", "2026-01-01", null, null,
                null, null, null, "createdAt", "desc", 0, 20));
        invalid.add(new ContractSearch(null, null, null, null, null, null, null, null,
                BigDecimal.TEN, BigDecimal.ONE, null, "createdAt", "desc", 0, 20));
        invalid.add(new ContractSearch(null, null, null, null, null, null, null, null,
                null, null, "QR_CODE", "createdAt", "desc", 0, 20));
        invalid.add(new ContractSearch(null, null, null, null, null, null, null, null,
                null, null, null, "room.property", "desc", 0, 20));
        invalid.add(new ContractSearch(null, null, null, null, null, null, null, null,
                null, null, null, "createdAt", "sideways", 0, 20));

        for (var filter : invalid) {
            assertEquals(HttpStatus.BAD_REQUEST, assertThrows(BusinessException.class, () -> service.search(filter)).getStatus());
        }
        verifyNoInteractions(repo);
    }

    private static Room room(int id, String code, String status) {
        Room r = new Room();
        r.setRoomId(id);
        r.setRoomCode(code);
        r.setStatus(status);
        r.setBaseRentPrice(new BigDecimal("3000000"));
        r.setDepositAmount(new BigDecimal("3000000"));
        var complete = ContractFixtures.completeContract().getRoom(); // khu trọ, diện tích, thiết bị, số người ở đã đủ để lập hợp đồng
        r.setProperty(complete.getProperty());
        r.setAreaSqm(complete.getAreaSqm());
        r.setMaxOccupants(complete.getMaxOccupants());
        r.getFurnishings().addAll(complete.getFurnishings());
        return r;
    }

    private RentalContract contractWithStatus(String status) {
        RentalContract c = new RentalContract();
        c.setContractId(100);
        c.setContractCode("HD1");
        c.setRoom(room);
        c.setTenant(tenant);
        c.setStartDate(LocalDate.of(2026, 1, 1));
        c.setEndDate(LocalDate.of(2026, 12, 31));
        c.setMonthlyRentPrice(new BigDecimal("3000000"));
        c.setDepositAmount(new BigDecimal("3000000"));
        c.setPaymentCycleMonths(1);
        c.setPaymentDueDay(5);
        c.setStatus(status);
        room.setStatus(ContractLifecycle.PRE_EFFECTIVE.contains(status) ? "VACANT" : "RENTED");
        when(repo.findById(100)).thenReturn(Optional.of(c));
        return c;
    }

    private static CreateContractRequest req(LocalDate start, LocalDate end) {
        return new CreateContractRequest(1, 7, null, start, end, null, null, null, null, null);
    }

    @Test
    void createTakesDefaultsFromRoomAndKeepsRoomVacant() {
        ContractResponse r = service.create(req(LocalDate.of(2026, 3, 1), LocalDate.of(2027, 3, 1)), 5, "ip");
        assertEquals("DRAFT", r.status());
        assertEquals(new BigDecimal("3000000"), r.monthlyRentPrice());
        assertEquals(1, r.paymentCycleMonths());
        assertEquals(5, r.paymentDueDay());
        assertEquals("VACANT", room.getStatus());
        assertEquals("HD20260301-P101", r.contractCode());
        ArgumentCaptor<RentalContract> saved = ArgumentCaptor.forClass(RentalContract.class);
        verify(repo).save(saved.capture());
        assertNotNull(saved.getValue().getCreatedAt());
    }

    @Test
    void contractSnapshotsRoomModes() {
        room.getProperty().setElectricMode("SHARED");
        room.getProperty().setWaterMode("PER_PERSON");
        room.getProperty().setWaterFixedPrice(new BigDecimal("45000"));
        room.setElectricMode("BY_METER");
        room.setWaterMode("FIXED_ROOM");
        room.setWaterFixedPrice(new BigDecimal("90000"));

        ContractResponse response = service.create(req(LocalDate.of(2026, 3, 1), LocalDate.of(2027, 3, 1)), 5, "ip");

        ArgumentCaptor<RentalContract> saved = ArgumentCaptor.forClass(RentalContract.class);
        verify(repo).save(saved.capture());
        assertEquals("BY_METER", saved.getValue().getElectricMode());
        assertEquals("FIXED_ROOM", saved.getValue().getWaterMode());
        assertEquals(new BigDecimal("90000"), saved.getValue().getWaterFixedPrice());
        assertEquals("BY_METER", response.electricMode());
        assertEquals("FIXED_ROOM", response.waterMode());
        assertEquals(new BigDecimal("90000"), response.waterFixedPrice());
        assertNull(response.movedInOn());
    }

    @Test
    void changingRoomConfigAfterwardDoesNotTouchContract() {
        room.getProperty().setElectricMode("SHARED");
        room.getProperty().setWaterMode("PER_PERSON");
        room.getProperty().setWaterFixedPrice(new BigDecimal("45000"));
        service.create(req(LocalDate.of(2026, 3, 1), LocalDate.of(2027, 3, 1)), 5, "ip");
        ArgumentCaptor<RentalContract> saved = ArgumentCaptor.forClass(RentalContract.class);
        verify(repo).save(saved.capture());
        RentalContract contract = saved.getValue();
        LocalDate movedIn = LocalDate.of(2026, 3, 1);
        contract.setMovedInOn(movedIn);
        when(repo.findById(100)).thenReturn(Optional.of(contract));

        RoomRepository rooms = mock(RoomRepository.class);
        when(rooms.findById(1)).thenReturn(Optional.of(room));
        var configService = new UtilityConfigService(mock(PropertyRepository.class), rooms, activityLogService);
        configService.updateRoom(1, new RoomConfigRequest("BY_METER", "FIXED_ROOM", new BigDecimal("90000")), 5, "ip");

        assertEquals("FIXED_ROOM", room.getWaterMode());
        assertEquals("SHARED", contract.getElectricMode());
        assertEquals("PER_PERSON", contract.getWaterMode());
        assertEquals(new BigDecimal("45000"), contract.getWaterFixedPrice());
        ContractResponse response = service.detail(100).contract();
        assertEquals("SHARED", response.electricMode());
        assertEquals("PER_PERSON", response.waterMode());
        assertEquals(new BigDecimal("45000"), response.waterFixedPrice());
        assertEquals(movedIn, response.movedInOn());
    }

    @Test
    void createRejectsOccupiedRoom() {
        room.setStatus("RENTED");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.create(req(LocalDate.of(2026, 3, 1), LocalDate.of(2027, 3, 1)), 5, "ip"));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }

    @Test
    void createRejectsRoomThatStillHasLiveContract() {
        when(repo.countLiveByRoom(1, 0)).thenReturn(1L);
        assertThrows(BusinessException.class,
                () -> service.create(req(LocalDate.of(2026, 3, 1), LocalDate.of(2027, 3, 1)), 5, "ip"));
    }

    @Test
    void createRejectsEndBeforeStart() {
        assertThrows(BusinessException.class,
                () -> service.create(req(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 1)), 5, "ip"));
    }

    @Test
    void createWorksWithoutLoggedInUserWhenSecurityIsOff() {
        service.create(req(LocalDate.of(2026, 3, 1), LocalDate.of(2027, 3, 1)), null, "ip");
        verify(activityLogService, org.mockito.Mockito.never()).log(any(), any(), any(), any());
    }

    @Test
    void createAvoidsDuplicateCode() {
        when(repo.existsByContractCode("HD20260301-P101")).thenReturn(true);
        ContractResponse r = service.create(req(LocalDate.of(2026, 3, 1), LocalDate.of(2027, 3, 1)), 5, "ip");
        assertEquals("HD20260301-P101-2", r.contractCode());
    }

    @Test
    void pricingChangeIsRecordedInHistory() {
        RentalContract c = contractWithStatus("DRAFT");
        service.updatePricing(100, new PricingRequest(new BigDecimal("3500000"), null, null, 10), 5, "ip");
        assertEquals(new BigDecimal("3500000"), c.getMonthlyRentPrice());
        assertEquals(10, c.getPaymentDueDay());
        ArgumentCaptor<ContractAdjustment> cap = ArgumentCaptor.forClass(ContractAdjustment.class);
        verify(em, org.mockito.Mockito.atLeast(2)).persist(cap.capture());
        List<String> types = cap.getAllValues().stream().map(ContractAdjustment::getAdjustmentType).toList();
        assertTrue(types.contains("PRICE_CHANGE"));
        assertTrue(types.contains("PAYMENT_SCHEDULE"));
    }

    @Test
    void pricingRejectsBadDueDay() {
        contractWithStatus("DRAFT");
        var ex = assertThrows(BusinessException.class,
                () -> service.updatePricing(100, new PricingRequest(null, null, null, 31), 5, "ip"));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }

    @Test
    void terminatedContractCannotBeEdited() {
        contractWithStatus("TERMINATED");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.updatePricing(100, new PricingRequest(new BigDecimal("1"), null, null, null), 5, "ip"));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }

    @Test
    void adjustChangesTenantAndClearsSignatureForLiveContract() {
        RentalContract c = contractWithStatus("ACTIVE");
        c.setDigitalSignatureUrl("/x");
        Tenant t2 = new Tenant();
        t2.setTenantId(8);
        t2.setFullName("B");
        when(tenantRepo.findById(8)).thenReturn(Optional.of(t2));
        when(addenda.findPendingByContractId(100)).thenReturn(List.of());
        service.adjust(100, new AdjustRequest(null, 8), 5, "ip");
        assertEquals(8, c.getTenant().getTenantId());
        assertEquals(new BigDecimal("3000000"), c.getMonthlyRentPrice());
        assertEquals(null, c.getDigitalSignatureUrl());
        var adjustment = ArgumentCaptor.forClass(ContractAdjustment.class);
        verify(em).persist(adjustment.capture());
        assertEquals("TENANT_CHANGE", adjustment.getValue().getAdjustmentType());
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRAFT", "CHANGE_REQUESTED"})
    void adjustChangesPriceOnlyForEditableContract(String status) {
        RentalContract c = contractWithStatus(status);
        service.adjust(100, new AdjustRequest(new BigDecimal("3200000"), null), 5, "ip");
        assertEquals(new BigDecimal("3200000"), c.getMonthlyRentPrice());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "EXPIRING_SOON", "EXPIRED"})
    void directPriceChangesRequireAddendumAfterActivation(String status) {
        RentalContract c = contractWithStatus(status);
        var price = new BigDecimal("3200000");
        var pricing = assertThrows(BusinessException.class,
                () -> service.updatePricing(100, new PricingRequest(price, null, null, null), 5, "ip"));
        var adjustment = assertThrows(BusinessException.class,
                () -> service.adjust(100, new AdjustRequest(price, null), 5, "ip"));
        assertEquals(HttpStatus.CONFLICT, pricing.getStatus());
        assertEquals(HttpStatus.CONFLICT, adjustment.getStatus());
        assertTrue(pricing.getMessage().contains("dùng phụ lục"));
        assertTrue(adjustment.getMessage().contains("dùng phụ lục"));
        assertEquals(new BigDecimal("3000000"), c.getMonthlyRentPrice());
    }

    @Test
    void adjustNeedsAtLeastOneField() {
        contractWithStatus("ACTIVE");
        assertThrows(BusinessException.class, () -> service.adjust(100, new AdjustRequest(null, null), 5, "ip"));
    }

    @Test
    void transferSwapsRoomStatusesAndMovesResidents() {
        RentalContract c = contractWithStatus("ACTIVE");
        service.transferRoom(100, new TransferRequest(2, null, null, null), 5, "ip");
        assertEquals(2, c.getRoom().getRoomId());
        assertEquals("VACANT", room.getStatus());
        assertEquals("RENTED", room2.getStatus());
    }

    @Test
    void transferRejectsOccupiedTargetAndSameRoom() {
        contractWithStatus("ACTIVE");
        room2.setStatus("RENTED");
        assertThrows(BusinessException.class,
                () -> service.transferRoom(100, new TransferRequest(2, null, null, null), 5, "ip"));
        assertThrows(BusinessException.class,
                () -> service.transferRoom(100, new TransferRequest(1, null, null, null), 5, "ip"));
    }

    @Test
    void transferRejectsHalfFilledMeterClosing() {
        contractWithStatus("ACTIVE");
        assertThrows(BusinessException.class,
                () -> service.transferRoom(100, new TransferRequest(2, 9, 100, null), 5, "ip"));
    }

    @Test
    void transferClosesMetersWhenGiven() {
        RentalContract contract = contractWithStatus("ACTIVE");
        when(meterService.recordMoveOut(any())).thenReturn(new com.group7.minihouse.toan.dto.MeterDtos.ReadingResponse(
                77, 9, 1, "P101", 0, 100, 100, 0, 50, 50, null, null, false));
        var closing = new com.group7.minihouse.shared.entity.MeterReading();
        when(em.find(com.group7.minihouse.shared.entity.MeterReading.class, 77)).thenReturn(closing);
        service.transferRoom(100, new TransferRequest(2, 9, 100, 50), 5, "ip");
        assertEquals(contract, closing.getClosingContract());
        var order = org.mockito.Mockito.inOrder(meterService);
        order.verify(meterService).recordMoveOut(any());
        order.verify(meterService).confirmReading(77);
    }

    @Test
    void terminateFreesRoomAndPublishesTheSharedEndEvent() {
        RentalContract c = contractWithStatus("ACTIVE");
        c.setStartDate(LocalDate.now().minusDays(10));
        c.setHandoverDate(c.getStartDate().plusDays(1));
        ContractResponse r = service.terminate(100, new TerminateRequest("Khach chuyen di noi khac", "P101"), 5, "ip");
        assertEquals("TERMINATED", r.status());
        assertEquals("VACANT", room.getStatus());
        assertNotNull(c);
        // lich su o / TERMINATED / chot chi so do ContractEndListener lam khi nhan su kien, chung voi Tra phong
        ArgumentCaptor<com.group7.minihouse.shared.event.ContractEndedEvent> ev =
                ArgumentCaptor.forClass(com.group7.minihouse.shared.event.ContractEndedEvent.class);
        verify(publisher).publishEvent(ev.capture());
        assertEquals("ACTIVE", ev.getValue().previousStatus());
        assertEquals(100, ev.getValue().contractId());
        assertEquals(ev.getValue().endDate(), c.getActualEndDate());
    }

    @Test
    void chamDutTruocKhiBatDau_ghiNgayBatDauLamActualEndDate() {
        RentalContract c = contractWithStatus("ACTIVE");
        LocalDate start = LocalDate.now().plusDays(3);
        c.setStartDate(start);
        c.setEndDate(start.plusMonths(1));

        service.terminate(100, new TerminateRequest("Khách chuyển đi nơi khác", "P101"), 5, "ip");

        assertEquals(start, c.getActualEndDate());
    }

    @Test
    void terminateWorksForExpiredContractToo() {
        RentalContract c = contractWithStatus("EXPIRED");
        ContractResponse r = service.terminate(100, new TerminateRequest("Khach da don di tu truoc", "P101"), 5, "ip");
        assertEquals("TERMINATED", r.status());
        assertEquals("VACANT", room.getStatus());
        ArgumentCaptor<com.group7.minihouse.shared.event.ContractEndedEvent> ev =
                ArgumentCaptor.forClass(com.group7.minihouse.shared.event.ContractEndedEvent.class);
        verify(publisher).publishEvent(ev.capture());
        assertEquals("EXPIRED", ev.getValue().previousStatus());
        assertNotNull(c);
    }

    @Test
    void terminateBlockedWhileCheckoutRequestIsOpen() {
        contractWithStatus("ACTIVE");
        when(query.getResultList()).thenReturn(List.of(5));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.terminate(100, new TerminateRequest("Khach chuyen di noi khac", "P101"), 5, "ip"));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }

    @Test
    void terminateWithFinalMetersValidatesThemFirst() {
        contractWithStatus("ACTIVE");
        org.mockito.Mockito.doThrow(new BusinessException("Chi so dien cuoi nho hon ky truoc"))
                .when(meterService).validateFinalReading(eq(1), any(LocalDate.class), eq(10), eq(5));
        assertThrows(BusinessException.class, () -> service.terminate(100,
                new TerminateRequest("Khach chuyen di noi khac", "P101", 10, 5), 5, "ip"));
        org.mockito.Mockito.verifyNoInteractions(publisher);
    }

    @Test
    void lowerDepositThanCollectedIsRejected() {
        contractWithStatus("CHANGE_REQUESTED");
        when(query.getSingleResult()).thenReturn(new BigDecimal("3000000")); // da thu 3.000.000
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.updatePricing(100, new PricingRequest(null, new BigDecimal("2000000"), null, null), 5, "ip"));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertTrue(ex.getMessage().contains("thấp hơn số đã thu"));
    }

    @Test
    void createFromBookingTurnsHeldDepositIntoDepositReceipt() {
        var booking = new com.group7.minihouse.shared.entity.BookingRequest();
        booking.setRoom(room);
        booking.setTenant(tenant);
        booking.setStatus("APPROVED");
        booking.setDepositPaid(new BigDecimal("1000000"));
        when(em.find(com.group7.minihouse.shared.entity.BookingRequest.class, 9)).thenReturn(booking);
        var draft = service.create(new CreateContractRequest(1, 7, null, LocalDate.of(2026, 3, 1), LocalDate.of(2027, 3, 1),
                null, null, null, null, null, 9), 5, "ip");
        assertEquals("DRAFT", draft.status());
        verify(depositService).collect(100, new BigDecimal("1000000"), 5, "ip");
        assertEquals("CANCELLED", booking.getStatus());
    }

    @Test
    void createFromBookingRejectsBookingOfAnotherRoom() {
        var booking = new com.group7.minihouse.shared.entity.BookingRequest();
        booking.setRoom(room2);
        booking.setTenant(tenant);
        booking.setStatus("APPROVED");
        when(em.find(com.group7.minihouse.shared.entity.BookingRequest.class, 9)).thenReturn(booking);
        assertThrows(BusinessException.class, () -> service.create(new CreateContractRequest(1, 7, null,
                LocalDate.of(2026, 3, 1), LocalDate.of(2027, 3, 1), null, null, null, null, null, 9), 5, "ip"));
    }

    @Test
    void terminateNeedsReason() {
        contractWithStatus("ACTIVE");
        assertThrows(BusinessException.class, () -> service.terminate(100, new TerminateRequest("  ", "P101"), 5, "ip"));
    }

    @Test
    void terminateNeedsLongEnoughReason() {
        contractWithStatus("ACTIVE");
        assertThrows(BusinessException.class, () -> service.terminate(100, new TerminateRequest("ngan", "P101"), 5, "ip"));
    }

    @Test
    void terminateNeedsRoomCodeTyped() {
        contractWithStatus("ACTIVE");
        assertThrows(BusinessException.class, () -> service.terminate(100, new TerminateRequest("Khach chuyen di noi khac", "P999"), 5, "ip"));
        assertThrows(BusinessException.class, () -> service.terminate(100, new TerminateRequest("Khach chuyen di noi khac", null), 5, "ip"));
    }

    @Test
    void terminateWithCollectedDepositNeedsExplicitForfeit() {
        contractWithStatus("ACTIVE");
        when(query.getSingleResult()).thenReturn(BigDecimal.ZERO, new BigDecimal("3000000")); // không nợ, đã thu cọc
        BusinessException e = assertThrows(BusinessException.class, () -> service.terminate(100,
                new TerminateRequest("Khach chuyen di noi khac", "P101"), 5, "ip"));
        assertTrue(e.getMessage().contains("Trả phòng"));
        verify(publisher, org.mockito.Mockito.never()).publishEvent(any());
    }

    @Test
    void terminateForfeitingDepositEndsTheContractAndRecordsIt() {
        contractWithStatus("ACTIVE");
        when(query.getSingleResult()).thenReturn(BigDecimal.ZERO, new BigDecimal("3000000"));
        ContractResponse r = service.terminate(100,
                new TerminateRequest("Khach chuyen di noi khac", "P101", null, null, true), 5, "ip");
        assertEquals("TERMINATED", r.status());
        ArgumentCaptor<ContractAdjustment> adj = ArgumentCaptor.forClass(ContractAdjustment.class);
        verify(em, org.mockito.Mockito.atLeastOnce()).persist(adj.capture());
        assertTrue(adj.getAllValues().stream().anyMatch(a -> "DEPOSIT_FORFEITED".equals(a.getAdjustmentType())));
    }

    @Test
    void createRejectsNonMonthlyPaymentCycle() {
        assertThrows(BusinessException.class, () -> service.create(new CreateContractRequest(1, 7, null,
                LocalDate.of(2026, 3, 1), LocalDate.of(2027, 3, 1), null, null, 3, null, null), 5, "ip"));
    }

    @Test
    void terminateBlockedWhileUnpaidInvoices() {
        contractWithStatus("ACTIVE");
        when(query.getSingleResult()).thenReturn(new java.math.BigDecimal("1500000"));
        assertThrows(BusinessException.class, () -> service.terminate(100, new TerminateRequest("Khach chuyen di noi khac", "P101"), 5, "ip"));
    }

    @Test
    void signOnlyOnce() {
        RentalContract c = contractWithStatus("ACTIVE");
        var legacy = new ContractSignature();
        legacy.setContract(c);
        legacy.setParty("TENANT");
        legacy.setMethod("LEGACY");
        when(signatures.findFirstByContractContractIdAndPartyAndAddendumIdIsNullOrderByVersionNoDesc(100, "TENANT"))
                .thenReturn(Optional.of(legacy));
        when(fileStorage.saveImage(any(), any(), anyLong())).thenReturn("a.png");
        service.sign(100, new byte[] {1}, 5, "ip");
        assertEquals("/api/contracts/signatures/a.png", c.getDigitalSignatureUrl());
        assertEquals(c.getDigitalSignatureUrl(), legacy.getSignatureUrl());
        assertEquals("LEGACY", legacy.getMethod());
        assertThrows(BusinessException.class, () -> service.sign(100, new byte[] {1}, 5, "ip"));
    }

    @Test
    void tenantCannotSeeOrSignSomeoneElsesContract() {
        contractWithStatus("ACTIVE");
        assertThrows(BusinessException.class, () -> service.detailOfTenant(100, 999));
        assertThrows(BusinessException.class, () -> service.signByTenant(100, 999, new byte[] {1}, 5, "ip"));
    }

    @Test
    void sendTellsWhenTenantHasNoAccount() {
        contractWithStatus("ACTIVE");
        when(userRepo.findByPhoneNumber("0900000001")).thenReturn(Optional.empty());
        assertTrue(service.send(100, 5, "ip").contains("chưa có tài khoản"));
    }

    @Test
    void sendCreatesNotificationWhenTenantHasAccount() {
        contractWithStatus("ACTIVE");
        when(userRepo.findByPhoneNumber("0900000001")).thenReturn(Optional.of(new User()));
        service.send(100, 5, "ip");
        verify(em).persist(any(com.group7.minihouse.shared.entity.UserNotification.class));
    }

    @Test
    void pdfIsReadOnlyAndUrlIsSetAtCreation() {
        RentalContract c = contractWithStatus("ACTIVE");
        byte[] pdf = service.pdf(100, 5);
        assertEquals("%PDF", new String(pdf, 0, 4, java.nio.charset.StandardCharsets.US_ASCII));
        service.pdf(100, 5);
        org.mockito.Mockito.verify(em, org.mockito.Mockito.never()).persist(any(ContractAdjustment.class));
        assertEquals(null, c.getPdfContractUrl()); // GET khong ghi
        room.setStatus("VACANT");
        ContractResponse created = service.create(req(LocalDate.of(2026, 3, 1), LocalDate.of(2027, 3, 1)), 5, "ip");
        assertEquals("/api/contracts/100/pdf", created.pdfContractUrl());
    }
}
