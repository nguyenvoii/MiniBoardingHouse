package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.group7.minihouse.phi.dto.ContractAddendumDtos.AddendumResponse;
import com.group7.minihouse.phi.dto.ContractAddendumDtos.CreateAddendumRequest;
import com.group7.minihouse.phi.dto.ContractDtos.AdjustRequest;
import com.group7.minihouse.phi.dto.TenantAccountInfo;
import com.group7.minihouse.phi.repository.BillingPeriodRepository;
import com.group7.minihouse.phi.repository.ContractAddendumRepository;
import com.group7.minihouse.phi.repository.ContractChangeRequestRepository;
import com.group7.minihouse.phi.repository.ContractSignatureRepository;
import com.group7.minihouse.phi.repository.ContractVersionRepository;
import com.group7.minihouse.phi.repository.RentalContractRepository;
import com.group7.minihouse.phi.repository.TenantReadRepository;
import com.group7.minihouse.shared.entity.ContractAddendum;
import com.group7.minihouse.shared.entity.ContractAdjustment;
import com.group7.minihouse.shared.entity.ContractSignature;
import com.group7.minihouse.shared.entity.ContractVersion;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.entity.User;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.storage.FileStorage;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AddendumServiceTest {

    private static final int ID = 100;
    private static final int TENANT = 7;
    private static final int TENANT_USER = 20;
    private static final int STAFF = 5;
    private static final String IP = "127.0.0.1";
    private static final byte[] IMAGE = {1, 2};

    @Mock ContractAddendumRepository addenda;
    @Mock ContractChangeRequestRepository changeRequests;
    @Mock ContractVersionRepository versions;
    @Mock ContractSignatureRepository signatures;
    @Mock RentalContractRepository rentalContracts;
    @Mock TenantReadRepository tenants;
    @Mock BillingPeriodRepository periods;
    @Mock TenantAccountService tenantAccounts;
    @Mock EntityManager em;
    @Mock FileStorage files;
    @Mock ActivityLogService activity;

    AddendumService service;
    ContractService contracts;
    RentalContract contract;
    LocalDate originalEnd;
    final List<ContractAddendum> savedAddenda = new ArrayList<>();
    final List<ContractSignature> savedSignatures = new ArrayList<>();

    @BeforeEach
    void setUp() {
        contract = ContractFixtures.completeContract();
        contract.setContractId(ID);
        contract.setStatus("ACTIVE");
        contract.getRoom().getProperty().setPropertyId(9);
        originalEnd = contract.getEndDate();

        contracts = new ContractService(rentalContracts, null, tenants, null, em, files, null, null,
                activity, null, null, versions, signatures, changeRequests, addenda);
        service = new AddendumService(contracts, addenda, versions, signatures, rentalContracts, periods,
                new ContractPricing(addenda), tenantAccounts, em);
        when(rentalContracts.findById(ID)).thenReturn(Optional.of(contract));
        when(em.getReference(eq(User.class), anyInt())).thenAnswer(inv -> {
            var user = new User();
            user.setUserId(inv.getArgument(1));
            return user;
        });
        when(files.saveImage(eq(ContractService.SIGNATURE_FOLDER), any(byte[].class), anyLong())).thenReturn("sig.png");
        when(tenantAccounts.accountInfo(TENANT)).thenReturn(new TenantAccountInfo(true, TENANT_USER, null, "ACTIVE"));
        var version = new ContractVersion();
        version.setVersionNo(2);
        when(versions.findFirstByContractContractIdOrderByVersionNoDesc(ID)).thenReturn(Optional.of(version));
        when(addenda.maxAddendumNo(ID)).thenAnswer(inv -> savedAddenda.size());
        when(addenda.save(any(ContractAddendum.class))).thenAnswer(inv -> {
            ContractAddendum a = inv.getArgument(0);
            a.setAddendumId(200 + a.getAddendumNo());
            savedAddenda.add(a);
            return a;
        });
        when(addenda.findByContractContractIdAndAddendumNo(eq(ID), anyInt())).thenAnswer(inv ->
                savedAddenda.stream().filter(a -> a.getAddendumNo().equals(inv.getArgument(1))).findFirst());
        when(addenda.existsByContractContractIdAndTypeAndStatusIn(eq(ID), anyString(), anyCollection()))
                .thenAnswer(inv -> savedAddenda.stream().anyMatch(a -> a.getType().equals(inv.getArgument(1))
                        && inv.<Collection<String>>getArgument(2).contains(a.getStatus())));
        when(signatures.save(any(ContractSignature.class))).thenAnswer(inv -> {
            ContractSignature signature = inv.getArgument(0);
            savedSignatures.add(signature);
            return signature;
        });
        when(signatures.findByContractContractIdAndAddendumId(eq(ID), anyInt())).thenAnswer(inv ->
                savedSignatures.stream().filter(s -> s.getAddendumId().equals(inv.getArgument(1))).toList());
    }

    @Test
    void giaHanChiDoiEndDateKhiDuHaiChuKy() {
        contract.setStatus("EXPIRING_SOON");
        var created = extension();
        assertEquals("PENDING_TENANT_SIGN", created.status());
        assertFalse(created.tenantSigned());
        assertEquals(originalEnd, contract.getEndDate());

        var witnessed = service.signInPerson(ID, created.addendumNo(), IMAGE, STAFF, IP);
        assertEquals("PENDING_LANDLORD_SIGN", witnessed.status());
        assertTrue(witnessed.tenantSigned());
        assertFalse(witnessed.landlordSigned());
        assertEquals(originalEnd, contract.getEndDate());
        ContractSignature tenantSignature = savedSignatures.get(0);
        assertEquals("IN_PERSON", tenantSignature.getMethod());
        assertEquals(TENANT_USER, tenantSignature.getSignerUser().getUserId());
        assertEquals(STAFF, tenantSignature.getWitnessUser().getUserId());
        assertEquals(created.addendumId(), tenantSignature.getAddendumId());
        assertEquals(2, tenantSignature.getVersionNo());

        var signed = service.signAsLandlord(ID, created.addendumNo(), IMAGE, STAFF, IP);
        assertEquals("SIGNED", signed.status());
        assertTrue(signed.landlordSigned());
        assertEquals(signed.landlordSignedAt(), signed.signedAt());
        assertEquals(witnessed.tenantSignedAt(), signed.tenantSignedAt());
        assertEquals(created.newEndDate(), contract.getEndDate());
        assertEquals("ACTIVE", contract.getStatus());
        assertEquals(2, savedSignatures.get(1).getVersionNo());
        assertEquals(created.addendumId(), savedSignatures.get(1).getAddendumId());
        assertNull(contract.getDigitalSignatureUrl());
        var adjustment = ArgumentCaptor.forClass(ContractAdjustment.class);
        verify(em).persist(adjustment.capture());
        assertEquals("EXTENSION", adjustment.getValue().getAdjustmentType());
        assertEquals(originalEnd.toString(), adjustment.getValue().getOldValue());
        assertEquals(created.newEndDate().toString(), adjustment.getValue().getNewValue());
    }

    @Test
    void thieuMotChuKy_khongDoiGi() {
        contract.setStatus("EXPIRED");
        var created = extension();
        var pending = signTenant(created.addendumNo());
        assertEquals("PENDING_LANDLORD_SIGN", pending.status());
        assertNotNull(pending.tenantSignedAt());
        assertNull(pending.signedAt());
        assertEquals(originalEnd, contract.getEndDate());
        assertEquals("EXPIRED", contract.getStatus());
        assertEquals("VACANT", contract.getRoom().getStatus());
        assertEquals(1, savedSignatures.size());
        assertEquals("REMOTE", savedSignatures.get(0).getMethod());
        assertNull(savedSignatures.get(0).getWitnessUser());
        verify(em, never()).persist(any(ContractAdjustment.class));
    }

    @Test
    void giaHan_hopDongEXPIRED_phongDaCoNguoiKhac_ném409() {
        contract.setStatus("EXPIRED");
        contract.getRoom().setStatus("RENTED");
        var created = extension();
        signTenant(created.addendumNo());
        when(rentalContracts.countLiveByRoom(1, ID)).thenReturn(1L);

        assertStatus(HttpStatus.CONFLICT,
                () -> service.signAsLandlord(ID, created.addendumNo(), IMAGE, STAFF, IP));
        assertEquals(originalEnd, contract.getEndDate());
        assertEquals("EXPIRED", contract.getStatus());
        assertEquals("RENTED", contract.getRoom().getStatus());
        assertEquals("PENDING_LANDLORD_SIGN", savedAddenda.get(0).getStatus());
        assertNull(savedAddenda.get(0).getSignedAt());
        assertEquals(1, savedSignatures.size());
        verify(files).saveImage(anyString(), any(byte[].class), anyLong());
        verify(em, never()).persist(any(ContractAdjustment.class));
    }

    @Test
    void expiredExtensionRentsVacantRoomAfterBothSign() {
        contract.setStatus("EXPIRED");
        var created = extension();
        signTenant(created.addendumNo());
        service.signAsLandlord(ID, created.addendumNo(), IMAGE, STAFF, IP);
        verify(em).refresh(contract.getRoom(), LockModeType.PESSIMISTIC_WRITE);
        assertEquals("ACTIVE", contract.getStatus());
        assertEquals("RENTED", contract.getRoom().getStatus());
    }

    @Test
    void phuLucGia_effectiveFromKhongPhaiNgay1_ném400() {
        assertStatus(HttpStatus.BAD_REQUEST, () -> price(LocalDate.of(2027, 1, 2)));
        assertTrue(savedAddenda.isEmpty());
    }

    @Test
    void priceCannotChangeAClosedMonthAndRecordsOldAndNewRentWhenSigned() {
        when(periods.latestNonDraftMonth(9)).thenReturn("2027-01");
        assertStatus(HttpStatus.BAD_REQUEST, () -> price(LocalDate.of(2027, 1, 1)));
        LocalDate february = LocalDate.of(2027, 2, 1);
        var created = price(february);
        signTenant(created.addendumNo());
        var previous = new ContractAddendum();
        previous.setNewMonthlyRent(new BigDecimal("3200000"));
        when(addenda.findFirstByContractContractIdAndTypeAndStatusAndEffectiveFromLessThanEqualOrderByEffectiveFromDescAddendumNoDesc(
                ID, "PRICE", "SIGNED", february)).thenReturn(Optional.of(previous));
        assertEquals("SIGNED", service.signAsLandlord(ID, created.addendumNo(), IMAGE, STAFF, IP).status());
        assertEquals(new BigDecimal("3000000"), contract.getMonthlyRentPrice());
        var adjustment = ArgumentCaptor.forClass(ContractAdjustment.class);
        verify(em).persist(adjustment.capture());
        assertEquals("PRICE_CHANGE", adjustment.getValue().getAdjustmentType());
        assertEquals("3200000", adjustment.getValue().getOldValue());
        assertEquals("3500000", adjustment.getValue().getNewValue());
    }

    @Test
    void priceChecksStartMonthAndARecentlyApprovedPeriod() {
        assertStatus(HttpStatus.BAD_REQUEST, () -> price(contract.getStartDate().minusMonths(1)));
        var created = price(contract.getStartDate());
        signTenant(created.addendumNo());
        when(periods.latestNonDraftMonth(9)).thenReturn("2026-12");
        assertStatus(HttpStatus.CONFLICT,
                () -> service.signAsLandlord(ID, created.addendumNo(), IMAGE, STAFF, IP));
        assertEquals(1, savedSignatures.size());
        assertEquals("PENDING_LANDLORD_SIGN", savedAddenda.get(0).getStatus());
    }

    @Test
    void giaHanKhongChapNhanNgayBangHoacSomHon() {
        assertStatus(HttpStatus.BAD_REQUEST, () -> create("EXTENSION", originalEnd, null, null));
        assertStatus(HttpStatus.BAD_REQUEST, () -> create("EXTENSION", originalEnd.minusDays(1), null, null));
        assertTrue(savedAddenda.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRAFT", "PENDING_TENANT_SIGN", "CHANGE_REQUESTED", "PENDING_LANDLORD_SIGN",
            "CANCELLED", "TERMINATED"})
    void khongTaoPhuLucNeuHopDongKhongChoPhep(String status) {
        contract.setStatus(status);
        assertStatus(HttpStatus.CONFLICT, this::extension);
        assertEquals(originalEnd, contract.getEndDate());
        assertEquals(status, contract.getStatus());
        assertTrue(savedAddenda.isEmpty());
        verifyNoInteractions(activity);
    }

    @Test
    void khachKhacVaKhachCuaHopDongNhapNhan404() {
        var created = extension();
        assertStatus(HttpStatus.NOT_FOUND, () -> service.listOfTenant(ID, TENANT + 1));
        assertStatus(HttpStatus.NOT_FOUND,
                () -> service.signAsTenant(ID, created.addendumNo(), TENANT + 1, IMAGE, TENANT_USER + 1, IP));
        contract.setStatus("DRAFT");
        assertStatus(HttpStatus.NOT_FOUND, () -> service.listOfTenant(ID, TENANT));
        assertStatus(HttpStatus.NOT_FOUND, () -> signTenant(created.addendumNo()));
        assertTrue(savedSignatures.isEmpty());
    }

    @Test
    void xemDanhSachKhongKhoaGhiHopDong() {
        assertTrue(service.list(ID).isEmpty());
        assertTrue(service.listOfTenant(ID, TENANT).isEmpty());
        verifyNoInteractions(em);
    }

    @Test
    void doiNguoiDungTenHuyPhuLucDangChoKyVaChanChuTroKyTiep() {
        var waitingForTenant = price(contract.getStartDate());
        var extension = extension();
        signTenant(extension.addendumNo());
        when(addenda.findPendingByContractId(ID)).thenReturn(List.copyOf(savedAddenda));

        changeTenant();

        assertEquals(List.of("CANCELLED", "CANCELLED"), savedAddenda.stream().map(ContractAddendum::getStatus).toList());
        assertStatus(HttpStatus.CONFLICT, () -> service.signAsLandlord(ID, extension.addendumNo(), IMAGE, STAFF, IP));
        assertEquals(1, savedSignatures.size());
        assertEquals(originalEnd, contract.getEndDate());
        var adjustments = ArgumentCaptor.forClass(ContractAdjustment.class);
        verify(em, times(3)).persist(adjustments.capture());
        var cancelled = adjustments.getAllValues().stream()
                .filter(a -> "ADDENDUM_CANCELLED".equals(a.getAdjustmentType())).toList();
        assertEquals(List.of("PENDING_TENANT_SIGN", "PENDING_LANDLORD_SIGN"),
                cancelled.stream().map(ContractAdjustment::getOldValue).toList());
        assertEquals(List.of("Hủy phụ lục số " + waitingForTenant.addendumNo() + " do đổi người đứng tên",
                        "Hủy phụ lục số " + extension.addendumNo() + " do đổi người đứng tên"),
                cancelled.stream().map(ContractAdjustment::getNewValue).toList());
    }

    @Test
    void doiNguoiDungTenGiuPhuLucDaKyVaNgayGiaHanDaApDung() {
        var created = extension();
        signTenant(created.addendumNo());
        var signed = service.signAsLandlord(ID, created.addendumNo(), IMAGE, STAFF, IP);
        when(addenda.findPendingByContractId(ID)).thenReturn(List.of());

        changeTenant();

        assertEquals("SIGNED", savedAddenda.get(0).getStatus());
        assertEquals(signed.signedAt(), savedAddenda.get(0).getSignedAt());
        assertEquals(signed.newEndDate(), contract.getEndDate());
        assertEquals(2, savedSignatures.size());
        assertEquals(TENANT_USER, savedSignatures.get(0).getSignerUser().getUserId());
        var adjustments = ArgumentCaptor.forClass(ContractAdjustment.class);
        verify(em, times(2)).persist(adjustments.capture());
        assertEquals(List.of("EXTENSION", "TENANT_CHANGE"),
                adjustments.getAllValues().stream().map(ContractAdjustment::getAdjustmentType).toList());
    }

    @Test
    void chuTroKhongKyTruocKhachVaMoiBenChiKyMotLan() {
        var created = extension();
        assertStatus(HttpStatus.CONFLICT, () -> service.signAsLandlord(ID, created.addendumNo(), IMAGE, STAFF, IP));
        assertTrue(savedSignatures.isEmpty());
        signTenant(created.addendumNo());
        assertStatus(HttpStatus.CONFLICT, () -> signTenant(created.addendumNo()));
        service.signAsLandlord(ID, created.addendumNo(), IMAGE, STAFF, IP);
        assertStatus(HttpStatus.CONFLICT, () -> service.signAsLandlord(ID, created.addendumNo(), IMAGE, STAFF, IP));
        assertStatus(HttpStatus.CONFLICT, () -> service.cancel(ID, created.addendumNo(), "Lý do đủ dài", STAFF, IP));
        assertEquals(2, savedSignatures.size());
    }

    @Test
    void huyPhuLucGiuChuKyDaCoVaChoTaoPhuLucCungLoaiVoiSoMoi() {
        var created = extension();
        assertStatus(HttpStatus.CONFLICT, this::extension);
        var tenant = signTenant(created.addendumNo());
        assertStatus(HttpStatus.CONFLICT, this::extension);
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.cancel(ID, created.addendumNo(), " ngắn ", STAFF, IP));

        var cancelled = service.cancel(ID, created.addendumNo(), "Hai bên đổi ý về thời hạn", STAFF, IP);
        assertEquals("CANCELLED", cancelled.status());
        assertEquals(tenant.tenantSignedAt(), cancelled.tenantSignedAt());
        assertFalse(cancelled.landlordSigned());
        assertEquals(originalEnd, contract.getEndDate());
        verify(activity).log(eq(STAFF), eq("CANCEL_CONTRACT_ADDENDUM"), contains("Hai bên đổi ý về thời hạn"), eq(IP));
        assertStatus(HttpStatus.CONFLICT, () -> service.signAsLandlord(ID, created.addendumNo(), IMAGE, STAFF, IP));
        assertEquals(created.addendumNo() + 1, extension().addendumNo());

        when(addenda.findByContractContractIdOrderByAddendumNoDesc(ID))
                .thenReturn(List.of(savedAddenda.get(1), savedAddenda.get(0)));
        when(signatures.findByContractContractIdAndAddendumIdIsNotNull(ID)).thenReturn(savedSignatures);
        assertEquals(cancelled, service.listOfTenant(ID, TENANT).get(1));
        assertEquals(cancelled, service.list(ID).get(1));
    }

    @Test
    void phuLucGhiChuKhongDoiHopDongSauHaiChuKy() {
        var created = create("OTHER", originalEnd.plusMonths(1), BigDecimal.ONE, contract.getStartDate());
        signTenant(created.addendumNo());
        var signed = service.signAsLandlord(ID, created.addendumNo(), IMAGE, STAFF, IP);
        assertEquals("SIGNED", signed.status());
        assertEquals("Nội dung phụ lục", signed.note());
        assertNull(signed.newEndDate());
        assertNull(signed.newMonthlyRent());
        assertEquals(originalEnd, contract.getEndDate());
        verify(em, never()).persist(any(ContractAdjustment.class));
    }

    private AddendumResponse extension() {
        return create("EXTENSION", originalEnd.plusMonths(1), null, null);
    }

    private AddendumResponse price(LocalDate effectiveFrom) {
        return create("PRICE", null, new BigDecimal("3500000"), effectiveFrom);
    }

    private AddendumResponse create(
            String type, LocalDate newEndDate, BigDecimal newRent, LocalDate effectiveFrom) {
        return service.create(ID, new CreateAddendumRequest(type, newEndDate, newRent, effectiveFrom,
                "Nội dung phụ lục"), STAFF, IP);
    }

    private AddendumResponse signTenant(int no) {
        return service.signAsTenant(ID, no, TENANT, IMAGE, TENANT_USER, IP);
    }

    private void changeTenant() {
        var newTenant = new Tenant();
        newTenant.setTenantId(TENANT + 1);
        newTenant.setFullName("Nguyễn Văn Bình");
        when(tenants.findById(newTenant.getTenantId())).thenReturn(Optional.of(newTenant));
        var adjusted = contracts.adjust(ID, new AdjustRequest(null, newTenant.getTenantId()), STAFF, IP);
        assertEquals(newTenant.getTenantId(), adjusted.tenantId());
    }

    private static void assertStatus(HttpStatus status, Executable action) {
        assertEquals(status, assertThrows(BusinessException.class, action).getStatus());
    }
}
