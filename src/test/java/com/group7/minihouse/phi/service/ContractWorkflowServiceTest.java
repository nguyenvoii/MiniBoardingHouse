package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.group7.minihouse.phi.dto.ContractDtos.AdjustRequest;
import com.group7.minihouse.phi.dto.ContractDtos.CreateContractRequest;
import com.group7.minihouse.phi.dto.ContractDtos.PaymentTermsRequest;
import com.group7.minihouse.phi.dto.ContractDtos.PricingRequest;
import com.group7.minihouse.phi.dto.ContractDtos.UtilityTermsRequest;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.DraftDatesRequest;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.ReviseRequest;
import com.group7.minihouse.phi.dto.TenantAccountInfo;
import com.group7.minihouse.phi.dto.TenantAccountResponse;
import com.group7.minihouse.phi.repository.ContractAddendumRepository;
import com.group7.minihouse.phi.repository.ContractAdjustmentRepository;
import com.group7.minihouse.phi.repository.ContractChangeRequestRepository;
import com.group7.minihouse.phi.repository.ContractSignatureRepository;
import com.group7.minihouse.phi.repository.ContractVersionRepository;
import com.group7.minihouse.phi.repository.RentalContractRepository;
import com.group7.minihouse.phi.repository.TenantReadRepository;
import com.group7.minihouse.phi.repository.UserRepository;
import com.group7.minihouse.shared.entity.BookingRequest;
import com.group7.minihouse.shared.entity.ContractAdjustment;
import com.group7.minihouse.shared.entity.ContractChangeRequest;
import com.group7.minihouse.shared.entity.ContractSignature;
import com.group7.minihouse.shared.entity.ContractTemplate;
import com.group7.minihouse.shared.entity.ContractVersion;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.entity.User;
import com.group7.minihouse.shared.entity.UserNotification;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.export.TableExporter;
import com.group7.minihouse.shared.storage.FileStorage;
import com.group7.minihouse.toan.dto.PaymentDtos.ReceiptRequest;
import com.group7.minihouse.toan.service.MeterReadingService;
import com.group7.minihouse.toan.service.ReceiptService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ContractWorkflowServiceTest {

    private static final int ID = 100;
    private static final int TENANT_ID = 7;
    private static final int TENANT_USER = 17;
    private static final int STAFF_USER = 5;
    private static final String IP = "127.0.0.1";
    private static final byte[] IMAGE = {1, 2};
    private static final byte[] PNG = {(byte) 0x89, 80, 78, 71, 13, 10, 26, 10};
    private static final LocalDate START = LocalDate.of(2026, 12, 1);
    private static final LocalDate END = START.plusYears(1);

    @Mock RentalContractRepository repo;
    @Mock ContractAdjustmentRepository adjustments;
    @Mock ContractAddendumRepository addenda;
    @Mock TenantReadRepository tenants;
    @Mock UserRepository users;
    @Mock ContractVersionRepository versions;
    @Mock ContractSignatureRepository signatures;
    @Mock ContractChangeRequestRepository requests;
    @Mock TenantAccountService tenantAccounts;
    @Mock EntityManager em;
    @Mock FileStorage storage;
    @Mock TableExporter exporter;
    @Mock MeterReadingService meters;
    @Mock ActivityLogService activity;
    @Mock ContractEndService endService;
    @Mock ReceiptService receipts;
    @Mock Query query;
    @Mock TypedQuery<ContractTemplate> defaultTemplates;
    @Mock TypedQuery<com.group7.minihouse.shared.entity.ServiceRatePlan> ratePlans;
    @TempDir Path uploads;

    private final List<ContractVersion> savedVersions = new ArrayList<>();
    private final List<ContractSignature> savedSignatures = new ArrayList<>();
    private final List<ContractChangeRequest> savedRequests = new ArrayList<>();
    private ContractService contracts;
    private ContractWorkflowService workflow;
    private Room room;
    private Tenant tenant;
    private RentalContract complete;
    private RentalContract contract;

    @BeforeEach
    void setUp() {
        contracts = new ContractService(repo, adjustments, tenants, users, em, storage, exporter, meters, activity,
                endService, new DepositService(em, receipts, activity), versions, signatures, requests, addenda);
        workflow = new ContractWorkflowService(contracts, versions, signatures, requests, tenantAccounts, em);
        complete = ContractFixtures.completeContract();
        room = complete.getRoom();
        tenant = complete.getTenant();

        when(em.find(Room.class, 1)).thenReturn(room);
        when(em.find(ContractTemplate.class, complete.getTemplate().getTemplateId(), LockModeType.PESSIMISTIC_WRITE))
                .thenReturn(complete.getTemplate());
        when(em.createQuery("select t from ContractTemplate t where t.isDefault = true order by t.templateId asc",
                ContractTemplate.class)).thenReturn(defaultTemplates);
        when(defaultTemplates.setMaxResults(1)).thenReturn(defaultTemplates);
        when(defaultTemplates.setLockMode(LockModeType.PESSIMISTIC_WRITE)).thenReturn(defaultTemplates);
        when(defaultTemplates.getResultList()).thenReturn(List.of());
        var ratePlan = new com.group7.minihouse.shared.entity.ServiceRatePlan();
        ratePlan.setElectricUnitPrice(new java.math.BigDecimal("3800"));
        ratePlan.setWaterUnitPrice(new java.math.BigDecimal("16000"));
        when(em.createQuery(any(String.class), eq(com.group7.minihouse.shared.entity.ServiceRatePlan.class))).thenReturn(ratePlans);
        when(ratePlans.setParameter(any(String.class), any())).thenReturn(ratePlans);
        when(ratePlans.setMaxResults(1)).thenReturn(ratePlans);
        when(ratePlans.getResultList()).thenReturn(List.of(ratePlan));
        when(tenants.findById(TENANT_ID)).thenReturn(Optional.of(tenant));
        when(repo.save(any(RentalContract.class))).thenAnswer(call -> {
            contract = call.getArgument(0);
            contract.setContractId(ID);
            return contract;
        });
        when(repo.findById(ID)).thenAnswer(call -> Optional.ofNullable(contract));
        when(em.find(RentalContract.class, ID)).thenAnswer(call -> contract);
        when(repo.findByTenantTenantIdOrderByStartDateDesc(anyInt())).thenAnswer(call ->
                contract != null && contract.getTenant().getTenantId().equals(call.getArgument(0))
                        ? List.of(contract) : List.of());
        when(storage.saveImage(eq(ContractService.SIGNATURE_FOLDER), any(), anyLong())).thenReturn("chu-ky.png");
        when(em.getReference(eq(User.class), anyInt())).thenAnswer(call -> {
            var user = new User();
            user.setUserId(call.getArgument(1));
            return user;
        });
        when(tenantAccounts.accountInfo(TENANT_ID))
                .thenReturn(new TenantAccountInfo(true, TENANT_USER, tenant.getPhoneNumber(), "ACTIVE"));
        stubWorkflowRepositories();
    }

    private void stubWorkflowRepositories() {
        when(versions.save(any(ContractVersion.class))).thenAnswer(call -> {
            ContractVersion row = call.getArgument(0);
            savedVersions.add(row);
            return row;
        });
        when(versions.findFirstByContractContractIdOrderByVersionNoDesc(ID)).thenAnswer(call -> latestVersion());
        when(versions.findLatestNumbers(List.of(ID))).thenAnswer(call -> latestVersion().stream()
                .map(row -> new ContractVersionRepository.VersionNumber() {
                    public Integer getContractId() { return row.getContract().getContractId(); }
                    public Integer getVersionNo() { return row.getVersionNo(); }
                }).toList());
        when(signatures.save(any(ContractSignature.class))).thenAnswer(call -> {
            ContractSignature row = call.getArgument(0);
            savedSignatures.add(row);
            return row;
        });
        when(signatures.existsByContractContractIdAndVersionNoAndAddendumIdAndParty(eq(ID), anyInt(), isNull(), anyString()))
                .thenAnswer(call -> savedSignatures.stream().anyMatch(signature ->
                        signature.getVersionNo().equals(call.getArgument(1))
                                && signature.getParty().equals(call.getArgument(3))));
        when(signatures.findFirstByContractContractIdAndPartyAndAddendumIdIsNullOrderByVersionNoDesc(eq(ID), anyString()))
                .thenAnswer(call -> savedSignatures.stream()
                        .filter(signature -> signature.getAddendumId() == null
                                && signature.getParty().equals(call.getArgument(1)))
                        .max(Comparator.comparing(ContractSignature::getVersionNo)));
        when(signatures.findLatestContractSignatures(List.of(ID))).thenAnswer(call -> latestVersion().stream()
                .flatMap(version -> savedSignatures.stream()
                        .filter(signature -> signature.getVersionNo().equals(version.getVersionNo())))
                .toList());
        when(requests.save(any(ContractChangeRequest.class))).thenAnswer(call -> {
            ContractChangeRequest row = call.getArgument(0);
            row.setRequestId(savedRequests.size() + 1);
            savedRequests.add(row);
            return row;
        });
        when(requests.findByContractContractIdAndStatus(ID, "OPEN")).thenAnswer(call -> openRequests());
        when(requests.findByContractContractIdInAndStatusOrderByRequestIdDesc(List.of(ID), "OPEN"))
                .thenAnswer(call -> openRequests());
    }

    @Test
    void startDateAfterMovedInNeedsAcknowledgement() {
        createCompleteDraft();
        contract.setMovedInOn(LocalDate.of(2026, 11, 29));
        var newStart = START.plusDays(1);

        for (var flag : new Boolean[] {null, false}) {
            var error = fails(HttpStatus.CONFLICT, () -> workflow.updateDraftDates(ID,
                    new DraftDatesRequest(newStart, null, flag), STAFF_USER, IP));
            assertTrue(error.getMessage().contains("3 ngày"), error.getMessage());
            assertTrue(error.getMessage().contains("296774 đồng"), error.getMessage());
            assertTrue(error.getMessage().contains("tick xác nhận miễn tiền"), error.getMessage());
        }
        assertEquals(START, contract.getStartDate());
        verify(activity, never()).log(eq(STAFF_USER), eq("CONFIRM_UNBILLED_DAYS"), anyString(), eq(IP));
    }

    @Test
    void startDateAfterMovedInAcknowledgedIsLogged() {
        createCompleteDraft();
        contract.setMovedInOn(LocalDate.of(2026, 11, 29));
        var newStart = START.plusDays(1);

        var updated = workflow.updateDraftDates(ID, new DraftDatesRequest(newStart, null, true), STAFF_USER, IP);

        assertEquals(newStart, updated.startDate());
        assertEquals("DRAFT", updated.status());
        var description = ArgumentCaptor.forClass(String.class);
        verify(activity).log(eq(STAFF_USER), eq("CONFIRM_UNBILLED_DAYS"), description.capture(), eq(IP));
        assertTrue(description.getValue().contains("3 ngày"));
        assertTrue(description.getValue().contains("296774 đồng"));
    }

    @Test
    void startDateOnOrBeforeMovedInNeedsNoAcknowledgement() {
        createCompleteDraft();
        contract.setMovedInOn(START.plusDays(1));
        for (var newStart : List.of(contract.getMovedInOn(), START.minusDays(1))) {
            var updated = workflow.updateDraftDates(ID, new DraftDatesRequest(newStart, null, null), STAFF_USER, IP);
            assertEquals(newStart, updated.startDate());
        }
        verify(activity, never()).log(eq(STAFF_USER), eq("CONFIRM_UNBILLED_DAYS"), anyString(), eq(IP));
    }

    @Test
    void reviseAlsoRequiresAcknowledgementWhenChangingStartDate() {
        createAndSubmit();
        contract.setMovedInOn(START);
        workflow.requestChange(ID, TENANT_ID, "Ngày bắt đầu", "Đề nghị dời ngày bắt đầu tính tiền");
        var changeDates = new ReviseRequest(null, null, null, null, null, null, null, null, null,
                START.plusDays(1), null, null, null);

        var rejected = fails(HttpStatus.CONFLICT, () -> workflow.revise(ID, changeDates, STAFF_USER, IP));

        assertTrue(rejected.getMessage().contains("1 ngày"));
        assertEquals(START, contract.getStartDate());
        assertEquals("CHANGE_REQUESTED", contract.getStatus());
    }

    @Test
    void occupiedRoomIdsDungTatCaTrangThaiChiemPhong() {
        var statuses = Set.of("DRAFT", "PENDING_TENANT_SIGN", "CHANGE_REQUESTED", "PENDING_LANDLORD_SIGN",
                "ACTIVE", "EXPIRING_SOON", "EXPIRED");
        when(repo.findOccupiedRoomIds(statuses)).thenReturn(List.of(1, 8));

        assertEquals(List.of(1, 8), contracts.occupiedRoomIds());
        verify(repo).findOccupiedRoomIds(statuses);
    }

    @Test
    void lichSuChiTraChuKyCuaDungPhienBan() {
        createCompleteDraft();
        workflow.submit(ID, STAFF_USER, IP);
        workflow.requestChange(ID, TENANT_ID, "Giá thuê", "Hai bên thống nhất giảm giá");
        workflow.revise(ID, new ReviseRequest(null, null, null, 9, null, null, null, null, null,
                null, null, null, "Đổi hạn trả theo yêu cầu"), STAFF_USER, IP);
        workflow.signByTenant(ID, TENANT_ID, IMAGE, TENANT_USER, 2, IP);
        when(versions.findByContractContractIdOrderByVersionNoDesc(ID))
                .thenReturn(List.of(savedVersions.get(1), savedVersions.get(0)));
        when(signatures.findByContractContractIdAndAddendumIdIsNullOrderBySignedAtAscSignatureIdAsc(ID))
                .thenReturn(savedSignatures);

        var history = workflow.listVersions(ID);
        assertEquals(List.of(2, 1), history.stream().map(v -> v.versionNo()).toList());
        assertEquals("Đổi hạn trả theo yêu cầu", history.get(0).reason());
        assertTrue(history.get(0).contentSnapshot().contains("Hạn thanh toán: ngày 9"));
        assertFalse(history.get(1).contentSnapshot().contains("Hạn thanh toán: ngày 9"));
        assertTrue(history.get(1).signatures().isEmpty());
        assertEquals(1, history.get(0).signatures().size());
        var signature = history.get(0).signatures().get(0);
        assertEquals("TENANT", signature.party());
        assertEquals("REMOTE", signature.method());
        assertEquals(savedSignatures.get(0).getSignedAt(), signature.signedAt());
        assertEquals(history, workflow.listVersionsOfTenant(ID, TENANT_ID));
    }

    @Test
    void lichSuCuaKhachAnHopDongNhapVaHopDongNguoiKhac() {
        createCompleteDraft();
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(BusinessException.class, () -> workflow.listVersionsOfTenant(ID, TENANT_ID)).getStatus());
        workflow.submit(ID, STAFF_USER, IP);
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(BusinessException.class, () -> workflow.listVersionsOfTenant(ID, TENANT_ID + 1)).getStatus());
        verify(versions, never()).findByContractContractIdOrderByVersionNoDesc(ID);
    }

    @Test
    void luongTuXa_DRAFT_toiACTIVE() {
        createCompleteDraft();
        contract.setLateFeePerDay(new BigDecimal("0.00"));
        assertEquals("DRAFT", contract.getStatus());
        assertEquals("VACANT", room.getStatus());
        verify(em).refresh(room, LockModeType.PESSIMISTIC_WRITE);
        when(tenantAccounts.accountInfo(TENANT_ID))
                .thenReturn(new TenantAccountInfo(false, null, tenant.getPhoneNumber(), null),
                        new TenantAccountInfo(true, TENANT_USER, tenant.getPhoneNumber(), "ACTIVE"));
        when(tenantAccounts.createAccount(TENANT_ID, STAFF_USER, IP))
                .thenReturn(new TenantAccountResponse(TENANT_USER, tenant.getPhoneNumber(), "tam-123"));

        var submitted = workflow.submit(ID, STAFF_USER, IP);
        assertEquals("tam-123", submitted.temporaryPassword());
        assertEquals("PENDING_TENANT_SIGN", submitted.contract().status());
        assertEquals(1, submitted.contract().version());
        assertTrue(submitted.contract().signatures().isEmpty());
        assertNotNull(savedVersions.get(0).getCreatedAt());
        assertEquals(STAFF_USER, savedVersions.get(0).getCreatedBy().getUserId());
        String submittedSnapshot = savedVersions.get(0).getContentSnapshot();
        assertTrue(submittedSnapshot.contains("Khách thuê: Nguyễn Văn An"));
        assertTrue(submittedSnapshot.contains("Thời hạn: 01/12/2026 đến 01/12/2027"));
        assertTrue(submittedSnapshot.contains("Phạt trễ hạn: 0 đồng/ngày"));
        assertTrue(submittedSnapshot.contains("Phương thức thanh toán: Tiền mặt hoặc chuyển khoản"));
        var notification = ArgumentCaptor.forClass(UserNotification.class);
        verify(em).persist(notification.capture());
        assertEquals(TENANT_USER, notification.getValue().getUser().getUserId());
        assertEquals(ID, notification.getValue().getReferenceId());
        assertEquals("CONTRACT", notification.getValue().getReferenceType());

        var signed = workflow.signAsTenant(ID, TENANT_ID, IMAGE, IP);
        assertEquals("PENDING_LANDLORD_SIGN", signed.status());
        assertEquals("VACANT", room.getStatus());
        assertEquals("REMOTE", signed.signatures().get(0).method());
        assertEquals("/api/contracts/signatures/chu-ky.png", signed.digitalSignatureUrl());
        assertEquals(TENANT_USER, savedSignatures.get(0).getSignerUser().getUserId());

        var active = workflow.signAsLandlord(ID, IMAGE, STAFF_USER, IP);
        assertEquals("ACTIVE", active.status());
        assertEquals("RENTED", room.getStatus());
        assertEquals(List.of("TENANT", "LANDLORD"), active.signatures().stream().map(s -> s.party()).toList());
        assertEquals(List.of(1, 1), savedSignatures.stream().map(ContractSignature::getVersionNo).toList());
        assertEquals(STAFF_USER, savedSignatures.get(1).getSignerUser().getUserId());
        assertNotNull(savedSignatures.get(1).getSignedAt());
    }

    @Test
    void guiHopDongHaiLan_lanHaiTra409() {
        createAndSubmit();

        fails(HttpStatus.CONFLICT, () -> workflow.submit(ID, STAFF_USER, IP));

        assertEquals("PENDING_TENANT_SIGN", contract.getStatus());
        assertEquals(1, savedVersions.size());
        verify(em).persist(any(UserNotification.class));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("com.group7.minihouse.phi.service.ContractFixtures#missingFields")
    void guiHopDongThieuTungMuc_tra409(String label, Consumer<RentalContract> remove) {
        createCompleteDraft();
        remove.accept(contract);

        var error = fails(HttpStatus.CONFLICT, () -> workflow.submit(ID, STAFF_USER, IP));

        assertEquals("Hợp đồng còn thiếu: " + ContractCompleteness.withHints(List.of(label)).get(0), error.getMessage());
        assertEquals("DRAFT", contract.getStatus());
        assertTrue(savedVersions.isEmpty());
        verify(tenantAccounts, never()).accountInfo(anyInt());
        verify(em, never()).persist(any(UserNotification.class));
    }

    @Test
    void guiHopDongThieuNhieuMuc_traDayDuNhan() {
        createCompleteDraft();
        contract.setPaymentMethod(null);
        contract.setWaterUnitPrice(null);

        var error = fails(HttpStatus.CONFLICT, () -> workflow.submit(ID, STAFF_USER, IP));

        assertEquals("Hợp đồng còn thiếu: " + String.join("; ",
                ContractCompleteness.withHints(List.of("Phương thức thanh toán", "Đơn giá nước"))), error.getMessage());
    }

    @Test
    void suaPhuongThucThanhToanKhiHopDongConNhap() {
        var draft = contracts.create(createRequest(null), STAFF_USER, IP);
        assertEquals("BOTH", draft.paymentMethod());
        var changed = contracts.updatePaymentTerms(ID, new PaymentTermsRequest(null, null, "TRANSFER", null),
                STAFF_USER, IP);
        assertEquals("TRANSFER", changed.paymentMethod());

        fails(HttpStatus.BAD_REQUEST, () -> contracts.updatePaymentTerms(ID,
                new PaymentTermsRequest(null, null, "QR_CODE", null), STAFF_USER, IP));
        assertEquals("TRANSFER", contract.getPaymentMethod());
    }

    @Test
    void taoKhongChonMau_dungMauMacDinh() {
        var template = complete.getTemplate();
        template.setIsDefault(true);
        when(defaultTemplates.getResultList()).thenReturn(List.of(template));

        var draft = contracts.create(createRequest(null, null), STAFF_USER, IP);

        assertEquals(template.getTemplateId(), draft.templateId());
        assertSame(template, contract.getTemplate());
        verify(defaultTemplates).setMaxResults(1);
        verify(defaultTemplates).setLockMode(LockModeType.PESSIMISTIC_WRITE);
    }

    @Test
    void khongCoMauMacDinh_khongLapDuocHopDong() {
        var e = fails(HttpStatus.BAD_REQUEST, () -> contracts.create(createRequest(null, null), STAFF_USER, IP));
        assertTrue(e.getMessage().contains("mẫu hợp đồng"));
    }

    @Test
    void hopDongNhapCuChuaCoMau_chenMauQuaDieuKhoanRoiGuiDuoc() {
        when(defaultTemplates.getResultList()).thenReturn(List.of(complete.getTemplate()));
        contracts.create(createRequest(null, null), STAFF_USER, IP);
        contract.setTemplate(null); // bản nháp lập trước khi bắt buộc chọn mẫu
        assertNull(contract.getTemplate());
        contract.setElectricTerms(complete.getElectricTerms());
        contract.setWaterTerms(complete.getWaterTerms());

        var missing = fails(HttpStatus.CONFLICT, () -> workflow.submit(ID, STAFF_USER, IP));
        assertEquals("Hợp đồng còn thiếu: " + ContractCompleteness.withHints(
                List.of("Quyền, nghĩa vụ và cam kết của các bên (mẫu hợp đồng)")).get(0), missing.getMessage());
        assertEquals("DRAFT", contract.getStatus());

        var invalidTemplate = fails(HttpStatus.NOT_FOUND, () -> contracts.updatePaymentTerms(ID,
                new PaymentTermsRequest(null, null, null, 999), STAFF_USER, IP));
        assertEquals("Mẫu hợp đồng 999 không tồn tại", invalidTemplate.getMessage());
        assertNull(contract.getTemplate());

        Integer templateId = complete.getTemplate().getTemplateId();
        var updated = contracts.updatePaymentTerms(ID, new PaymentTermsRequest(null, null, null, templateId),
                STAFF_USER, IP);
        assertEquals(templateId, updated.templateId());
        var history = ArgumentCaptor.forClass(ContractAdjustment.class);
        verify(em).persist(history.capture());
        assertEquals("TEMPLATE_CHANGE", history.getValue().getAdjustmentType());
        assertNull(history.getValue().getOldValue());
        assertEquals(templateId.toString(), history.getValue().getNewValue());

        assertEquals("PENDING_TENANT_SIGN", workflow.submit(ID, STAFF_USER, IP).contract().status());
    }

    @Test
    void doiMauKhiKhachYeuCauSua_ghiLichSuDoiMau() {
        createAndSubmit();
        workflow.requestChange(ID, TENANT_ID, "Mẫu hợp đồng", "Đổi cách ghi quyền và nghĩa vụ");
        var original = contract.getTemplate();
        var replacement = new ContractTemplate();
        replacement.setTemplateId(original.getTemplateId() + 1);
        replacement.setTermsContent("Hai bên cam kết thực hiện theo mẫu mới.");
        when(em.find(ContractTemplate.class, replacement.getTemplateId(), LockModeType.PESSIMISTIC_WRITE))
                .thenReturn(replacement);

        var updated = contracts.updatePaymentTerms(ID,
                new PaymentTermsRequest(null, null, null, replacement.getTemplateId()), STAFF_USER, IP);

        assertEquals("CHANGE_REQUESTED", updated.status());
        assertEquals(replacement.getTemplateId(), updated.templateId());
        var history = ArgumentCaptor.forClass(ContractAdjustment.class);
        verify(em, org.mockito.Mockito.atLeastOnce()).persist(history.capture());
        assertTrue(history.getAllValues().stream().anyMatch(row -> "TEMPLATE_CHANGE".equals(row.getAdjustmentType())
                && original.getTemplateId().toString().equals(row.getOldValue())
                && replacement.getTemplateId().toString().equals(row.getNewValue())));
    }

    @Test
    void guiLaiBanSuaDonGiaDienKhongHopLe_tra400VaKhongTaoPhienBan() {
        createAndSubmit();
        workflow.requestChange(ID, TENANT_ID, "Điều khoản điện", "Cần làm rõ cách tính");
        var revision = new ReviseRequest(null, null, null, null, null, null, null, null,
                null, null, null, null, "Cập nhật đơn giá điện", java.math.BigDecimal.ZERO, null, null, null, null);

        var error = fails(HttpStatus.BAD_REQUEST, () -> workflow.revise(ID, revision, STAFF_USER, IP));

        assertTrue(error.getMessage().contains("Đơn giá điện phải là số lớn hơn 0"), error.getMessage());
        assertEquals("CHANGE_REQUESTED", contract.getStatus());
        assertEquals(List.of(1), savedVersions.stream().map(ContractVersion::getVersionNo).toList());
        assertEquals(1, openRequests().size());
        assertNull(openRequests().get(0).getResolvedInVersionNo());
    }

    @Test
    void khachYeuCauSua_taoPhienBan2_vaChuKyBanCuKhongApSang() {
        createAndSubmit();
        fails(HttpStatus.BAD_REQUEST, () -> workflow.requestChange(ID, TENANT_ID, " ", "Cần sửa"));
        fails(HttpStatus.BAD_REQUEST, () -> workflow.requestChange(ID, TENANT_ID, "a".repeat(1001), "Cần sửa"));
        fails(HttpStatus.BAD_REQUEST, () -> workflow.requestChange(ID, TENANT_ID, "Tiền thuê", "a".repeat(501)));
        assertTrue(savedRequests.isEmpty());
        var requested = workflow.requestChange(ID, TENANT_ID, "Tiền thuê", "Điều chỉnh giá đã trao đổi");
        assertEquals("CHANGE_REQUESTED", requested.status());
        assertEquals("Tiền thuê", requested.openChangeRequest().clauseText());
        assertEquals(1, requested.openChangeRequest().versionNo());
        assertEquals(TENANT_USER, savedRequests.get(0).getRequestedBy().getUserId());

        stubCollectedDeposit(BigDecimal.ZERO);
        var revised = workflow.revise(ID, revision(), STAFF_USER, IP);
        assertEquals(2, revised.version());
        assertEquals("PENDING_TENANT_SIGN", revised.status());
        assertEquals(complete.getTemplate().getTemplateId(), revised.templateId());
        assertNull(revised.openChangeRequest());
        assertEquals("RESOLVED", savedRequests.get(0).getStatus());
        assertEquals(2, savedRequests.get(0).getResolvedInVersionNo());
        assertNotNull(savedRequests.get(0).getResolvedAt());
        assertTrue(savedVersions.get(0).getContentSnapshot().contains("Giá thuê: 3.000.000 đồng/tháng"));
        String revisedSnapshot = savedVersions.get(1).getContentSnapshot();
        for (String value : List.of(contract.getContractCode(), "P101",
                "Nguyễn Văn An", "Thời hạn: 02/12/2026 đến 01/01/2028", "Giá thuê: 3.200.000,5 đồng/tháng",
                "Tiền cọc: 1.800.000 đồng", "1 tháng/lần", "ngày 6", "Phạt trễ hạn: 15.000 đồng/ngày",
                "Điện theo công tơ", "Nước theo công tơ", "Wi-Fi", "Hoàn cọc khi trả phòng",
                "Phương thức thanh toán: Chuyển khoản")) {
            assertTrue(revisedSnapshot.contains(value), value);
        }
        assertTrue(savedSignatures.isEmpty());
        var signed = workflow.signByTenant(ID, TENANT_ID, IMAGE, TENANT_USER, 2, IP);
        assertEquals("PENDING_LANDLORD_SIGN", signed.status());
        assertEquals(1, savedSignatures.size());
        assertEquals(2, savedSignatures.get(0).getVersionNo());
    }

    @Test
    void chuTroKyKhiKhachChuaKy_ném409() {
        createAndSubmit();
        fails(HttpStatus.CONFLICT, () -> workflow.signAsLandlord(ID, IMAGE, STAFF_USER, IP));
        // Có chữ ký khách ở một bản khác cũng không đủ để kích hoạt bản hiện tại.
        contract.setStatus("PENDING_LANDLORD_SIGN");
        savedSignatures.add(signature("TENANT", "REMOTE", 2));
        fails(HttpStatus.CONFLICT, () -> workflow.signAsLandlord(ID, IMAGE, STAFF_USER, IP));
        assertEquals("VACANT", room.getStatus());
        verify(storage, never()).saveImage(any(), any(), anyLong());
    }

    @Test
    void khachKyBanCuSauKhiDaSua_ném409() {
        createAndSubmit();
        workflow.requestChange(ID, TENANT_ID, "Tiền thuê", "Điều chỉnh giá đã trao đổi");
        stubCollectedDeposit(BigDecimal.ZERO);
        workflow.revise(ID, revision(), STAFF_USER, IP);
        fails(HttpStatus.CONFLICT, () -> workflow.signByTenant(ID, TENANT_ID, IMAGE, TENANT_USER, 1, IP));
        fails(HttpStatus.CONFLICT, () -> workflow.signByTenant(ID, TENANT_ID, IMAGE, TENANT_USER, null, IP));
        assertEquals("PENDING_TENANT_SIGN", contract.getStatus());
        assertTrue(savedSignatures.isEmpty());
        verify(storage, never()).saveImage(any(), any(), anyLong());
    }

    @Test
    void chuKyTrung_ném409() {
        createAndSubmit();
        workflow.signAsTenant(ID, TENANT_ID, IMAGE, IP);
        fails(HttpStatus.CONFLICT, () -> workflow.signInPerson(ID, IMAGE, STAFF_USER, IP));
        workflow.signAsLandlord(ID, IMAGE, STAFF_USER, IP);
        fails(HttpStatus.CONFLICT, () -> workflow.signAsLandlord(ID, IMAGE, STAFF_USER, IP));
        assertEquals(2, savedSignatures.size());
    }

    @Test
    void khachKhac_404() {
        createAndSubmit();
        fails(HttpStatus.NOT_FOUND, () -> contracts.detailOfTenant(ID, 99));
        fails(HttpStatus.NOT_FOUND, () -> workflow.requestChange(ID, 99, "Tiền thuê", "Muốn đổi"));
        fails(HttpStatus.NOT_FOUND, () -> workflow.signAsTenant(ID, 99, IMAGE, IP));
        assertEquals("PENDING_TENANT_SIGN", contract.getStatus());
    }

    @Test
    void kyGiayHaiBenGanDungPhienBanVaChuyenPhongSangDaThue() {
        usePaperStorage();
        createAndSubmit();
        var tenantSigned = workflow.signInPerson(ID, PNG, "PAPER", 1, STAFF_USER, IP);
        assertEquals("PENDING_LANDLORD_SIGN", tenantSigned.status());
        assertEquals("VACANT", room.getStatus());
        assertEquals(STAFF_USER, savedSignatures.get(0).getWitnessUser().getUserId());
        assertEquals(TENANT_USER, savedSignatures.get(0).getSignerUser().getUserId());

        var active = workflow.signAsLandlord(ID, PNG, "PAPER", 1, STAFF_USER, IP);
        assertEquals("ACTIVE", active.status());
        assertEquals("RENTED", room.getStatus());
        assertEquals(List.of("TENANT", "LANDLORD"), active.signatures().stream().map(s -> s.party()).toList());
        assertEquals(List.of("PAPER", "PAPER"), active.signatures().stream().map(s -> s.method()).toList());
        assertEquals(List.of(1, 1), savedSignatures.stream().map(ContractSignature::getVersionNo).toList());
        assertEquals("/api/contracts/100/versions/1/paper-signatures/TENANT", active.digitalSignatureUrl());
        for (var signature : savedSignatures) {
            when(signatures.findByContractContractIdAndVersionNoAndAddendumIdIsNullAndParty(ID, 1, signature.getParty()))
                    .thenReturn(Optional.of(signature));
            assertTrue(java.nio.file.Files.isRegularFile(contracts.paperSignature(ID, 1, signature.getParty())));
        }
    }

    @Test
    void giaySaiDinhDangQuaNamMbVaMethodSaiKhongLuuChuKy() {
        usePaperStorage();
        createAndSubmit();
        fails(HttpStatus.BAD_REQUEST, () -> workflow.signInPerson(ID, IMAGE, "PAPER", 1, STAFF_USER, IP));
        fails(HttpStatus.BAD_REQUEST, () -> workflow.signInPerson(ID, PNG, "UNKNOWN", 1, STAFF_USER, IP));
        fails(HttpStatus.BAD_REQUEST, () -> workflow.signInPerson(ID, PNG, "", 1, STAFF_USER, IP));
        byte[] oversized = java.util.Arrays.copyOf(PNG, 5 * 1024 * 1024 + 1);
        fails(HttpStatus.PAYLOAD_TOO_LARGE, () -> workflow.signInPerson(ID, oversized, "PAPER", 1, STAFF_USER, IP));
        assertTrue(savedSignatures.isEmpty());
        assertEquals("PENDING_TENANT_SIGN", contract.getStatus());
        assertEquals("VACANT", room.getStatus());
    }

    @Test
    void tuChoiBanGiayKhiPhienBanDaThayDoi() {
        createAndSubmit();
        fails(HttpStatus.CONFLICT, () -> workflow.signInPerson(ID, PNG, "PAPER", 2, STAFF_USER, IP));
        assertEquals("PENDING_TENANT_SIGN", contract.getStatus());
        assertTrue(savedSignatures.isEmpty());
        verify(storage, never()).saveSignedScan(anyString(), any());
    }

    @Test
    void khongKyLaiBangGiayChoHopDongActiveLegacy() {
        createAndSubmit();
        contract.setStatus("ACTIVE");
        room.setStatus("RENTED");
        savedSignatures.addAll(List.of(signature("TENANT", "LEGACY", 1), signature("LANDLORD", "LEGACY", 1)));
        fails(HttpStatus.CONFLICT, () -> workflow.signInPerson(ID, PNG, "PAPER", 1, STAFF_USER, IP));
        fails(HttpStatus.CONFLICT, () -> workflow.signAsLandlord(ID, PNG, "PAPER", 1, STAFF_USER, IP));
        assertEquals("ACTIVE", contract.getStatus());
        assertEquals("RENTED", room.getStatus());
        assertEquals(List.of("LEGACY", "LEGACY"), savedSignatures.stream().map(ContractSignature::getMethod).toList());
        verify(storage, never()).saveSignedScan(anyString(), any());
    }

    @Test
    void boSungBanGiayChoChuKyKhachConThieuGiuNguyenTrangThaiVaPhienBan() {
        usePaperStorage();
        createAndSubmit();
        contract.setStatus("ACTIVE");
        room.setStatus("RENTED");
        savedSignatures.addAll(List.of(signature("TENANT", "LEGACY", 1), signature("LANDLORD", "LEGACY", 1)));

        var updated = contracts.sign(ID, PNG, "PAPER", STAFF_USER, IP);
        assertEquals("ACTIVE", updated.status());
        assertEquals("RENTED", room.getStatus());
        assertEquals(1, updated.version());
        assertEquals(List.of("PAPER", "LEGACY"), updated.signatures().stream().map(s -> s.method()).toList());
        assertEquals(Boolean.TRUE, updated.signatures().get(0).hasPaperScan());
    }

    private void usePaperStorage() {
        var realStorage = new FileStorage(uploads.toString());
        when(storage.saveSignedScan(eq(ContractService.PAPER_SIGNATURE_FOLDER), any())).thenAnswer(call ->
                realStorage.saveSignedScan(call.getArgument(0), call.getArgument(1)));
        when(storage.find(eq(ContractService.PAPER_SIGNATURE_FOLDER), anyString())).thenAnswer(call ->
                realStorage.find(call.getArgument(0), call.getArgument(1)));
    }

    @Test
    void luongTaiQuay_ghiMethodINPERSON_vaWitness() {
        createAndSubmit();
        var result = workflow.signInPerson(ID, IMAGE, STAFF_USER, IP);
        assertEquals("PENDING_LANDLORD_SIGN", result.status());
        assertEquals("IN_PERSON", result.signatures().get(0).method());
        var signature = savedSignatures.get(0);
        assertEquals("TENANT", signature.getParty());
        assertEquals(TENANT_USER, signature.getSignerUser().getUserId());
        assertEquals(STAFF_USER, signature.getWitnessUser().getUserId());
    }

    @Test
    void hopDongACTIVE_khongSuaTruocTiep_ném409() {
        createCompleteDraft();
        ContractFixtures.activate(workflow, contract, IMAGE, STAFF_USER, IP);
        var price = new BigDecimal("3200000");
        List<Executable> edits = List.of(
                () -> contracts.updatePricing(ID, new PricingRequest(price, null, null, null), STAFF_USER, IP),
                () -> contracts.updatePaymentTerms(ID, new PaymentTermsRequest(price, null, "CASH", null), STAFF_USER, IP),
                () -> contracts.updatePaymentTerms(ID, new PaymentTermsRequest(null, null, null, 3), STAFF_USER, IP),
                () -> contracts.updateUtilityTerms(ID, new UtilityTermsRequest("Giá mới", null, null), STAFF_USER, IP),
                () -> contracts.adjust(ID, new AdjustRequest(price, 8), STAFF_USER, IP));
        for (Executable edit : edits) {
            assertEquals("Hợp đồng đã khóa, dùng phụ lục để thay đổi", fails(HttpStatus.CONFLICT, edit).getMessage());
        }
        assertEquals(TENANT_ID, contract.getTenant().getTenantId());
        assertEquals(new BigDecimal("3000000"), contract.getMonthlyRentPrice());
        assertEquals(complete.getTemplate().getTemplateId(), contract.getTemplate().getTemplateId());
    }

    @Test
    void huyTrongKhiChoKy_phongKhongBiRENTED() {
        createAndSubmit();
        workflow.signAsTenant(ID, TENANT_ID, IMAGE, IP);
        fails(HttpStatus.BAD_REQUEST, () -> workflow.cancel(ID, "ngắn", STAFF_USER, IP));
        stubCollectedDeposit(BigDecimal.ZERO);
        assertEquals("CANCELLED", workflow.cancel(ID, "Khách đổi kế hoạch thuê", STAFF_USER, IP).status());
        assertEquals("VACANT", room.getStatus());
        fails(HttpStatus.CONFLICT, () -> workflow.signAsLandlord(ID, IMAGE, STAFF_USER, IP));
        var history = ArgumentCaptor.forClass(ContractAdjustment.class);
        verify(em, org.mockito.Mockito.atLeastOnce()).persist(history.capture());
        assertTrue(history.getAllValues().stream().anyMatch(row -> "CANCELLED".equals(row.getAdjustmentType())
                && "Khách đổi kế hoạch thuê".equals(row.getNewValue())));
        assertFalse(history.getAllValues().stream().anyMatch(row -> "DEPOSIT_HELD".equals(row.getAdjustmentType())));
    }

    @Test
    void huyHopDongDaThuCoc_ghiSoTienChuaHoan() {
        createAndSubmit();
        stubCollectedDeposit(new BigDecimal("1000000.00"));
        String depositNote = "Đã thu cọc 1000000 đồng chưa hoàn khi hủy hợp đồng";

        assertEquals("CANCELLED", workflow.cancel(ID, "Khách đổi kế hoạch thuê", STAFF_USER, IP).status());

        var history = ArgumentCaptor.forClass(ContractAdjustment.class);
        verify(em, org.mockito.Mockito.atLeastOnce()).persist(history.capture());
        var depositEntries = history.getAllValues().stream()
                .filter(row -> "DEPOSIT_HELD".equals(row.getAdjustmentType())).toList();
        assertEquals(1, depositEntries.size());
        assertEquals("1000000.00", depositEntries.get(0).getOldValue());
        assertEquals(depositNote, depositEntries.get(0).getNewValue());
        verify(activity).log(eq(STAFF_USER), eq("CANCEL_CONTRACT"), contains(depositNote), eq(IP));
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRAFT", "PENDING_TENANT_SIGN", "CHANGE_REQUESTED", "PENDING_LANDLORD_SIGN"})
    void huyTuMoiTrangThaiTruocHieuLuc(String status) {
        contracts.create(createRequest(null), STAFF_USER, IP);
        contract.setStatus(status);
        stubCollectedDeposit(BigDecimal.ZERO);

        assertEquals("CANCELLED", workflow.cancel(ID, "Khách đổi kế hoạch thuê", STAFF_USER, IP).status());
        assertEquals("VACANT", room.getStatus());
        var history = ArgumentCaptor.forClass(ContractAdjustment.class);
        verify(em).persist(history.capture());
        assertEquals("CANCELLED", history.getValue().getAdjustmentType());
        assertEquals(status, history.getValue().getOldValue());
    }

    @Test
    void datCocTuGiuChoKhiDRAFT_khongBiChan() {
        var booking = new BookingRequest();
        booking.setBookingId(9);
        booking.setRoom(room);
        booking.setTenant(tenant);
        booking.setStatus("APPROVED");
        booking.setHoldUntil(LocalDateTime.now().plusDays(1));
        var amount = new BigDecimal("1000000");
        booking.setDepositPaid(amount);
        room.setHeldBooking(booking);
        when(em.find(BookingRequest.class, 9)).thenReturn(booking);
        when(em.createQuery(anyString())).thenReturn(query);
        when(query.setParameter("contractId", ID)).thenReturn(query);
        when(query.getSingleResult()).thenReturn(BigDecimal.ZERO, amount);

        var draft = contracts.create(createRequest(9), STAFF_USER, IP);
        assertEquals("DRAFT", draft.status());
        assertEquals("VACANT", room.getStatus());
        assertEquals("CANCELLED", booking.getStatus());
        assertNull(room.activeHold(LocalDateTime.now()));
        verify(receipts).create(new ReceiptRequest(null, "DEPOSIT", amount,
                "Thu cọc hợp đồng " + draft.contractCode() + " phòng P101", ID));
    }

    @Test
    void hopDongCuACTIVE_khachVanThay_vaKhongBatKyLai() {
        contracts.create(createRequest(null), STAFF_USER, IP);
        contract.setStatus("ACTIVE");
        room.setStatus("RENTED");
        var version = new ContractVersion();
        version.setContract(contract);
        version.setVersionNo(1);
        savedVersions.add(version);
        var tenantSignature = signature("TENANT", "LEGACY", 1);
        savedSignatures.addAll(List.of(tenantSignature, signature("LANDLORD", "LEGACY", 1)));
        var listed = contracts.mine(TENANT_ID).get(0);
        assertEquals("ACTIVE", listed.status());
        assertEquals(2, listed.signatures().size());
        assertTrue(listed.signatures().stream().allMatch(s -> "LEGACY".equals(s.method())));
        assertNull(listed.digitalSignatureUrl());
        assertEquals("ACTIVE", contracts.detailOfTenant(ID, TENANT_ID).contract().status());

        var uploaded = workflow.signByTenant(ID, TENANT_ID, IMAGE, TENANT_USER, null, IP);
        assertEquals("ACTIVE", uploaded.status());
        assertEquals("RENTED", room.getStatus());
        assertEquals("/api/contracts/signatures/chu-ky.png", uploaded.digitalSignatureUrl());
        assertEquals(uploaded.digitalSignatureUrl(), tenantSignature.getSignatureUrl());
        assertSame(tenantSignature, savedSignatures.get(0));
        assertEquals(2, savedSignatures.size());
        fails(HttpStatus.CONFLICT, () -> workflow.signByTenant(ID, TENANT_ID, IMAGE, TENANT_USER, null, IP));
    }

    @ParameterizedTest
    @ValueSource(strings = {"LEGACY", "IN_PERSON"})
    void doiNguoiDungTen_khachMoiKyBu(String previousMethod) {
        contracts.create(createRequest(null), STAFF_USER, IP);
        contract.setStatus("ACTIVE");
        room.setStatus("RENTED");
        contract.setDigitalSignatureUrl("/anh-ky-cu.png");
        var earlierSignature = signature("TENANT", "REMOTE", 1);
        earlierSignature.setSignatureUrl("/anh-ban-truoc.png");
        var currentSignature = signature("TENANT", previousMethod, 2);
        var previousSigner = new User();
        previousSigner.setUserId(TENANT_USER);
        currentSignature.setSignatureUrl(contract.getDigitalSignatureUrl());
        currentSignature.setSignerUser(previousSigner);
        if ("IN_PERSON".equals(previousMethod)) {
            var witness = new User();
            witness.setUserId(STAFF_USER);
            currentSignature.setWitnessUser(witness);
        }
        var landlordSignature = signature("LANDLORD", "REMOTE", 2);
        landlordSignature.setSignatureUrl("/anh-chu-tro.png");
        savedSignatures.addAll(List.of(earlierSignature, currentSignature, landlordSignature));

        int newTenantId = 8;
        int newSignerId = 18;
        Tenant newTenant = new Tenant();
        newTenant.setTenantId(newTenantId);
        newTenant.setFullName("Trần Văn Bình");
        when(tenants.findById(newTenantId)).thenReturn(Optional.of(newTenant));

        var adjusted = contracts.adjust(ID, new AdjustRequest(null, newTenantId), STAFF_USER, IP);
        assertEquals(newTenantId, adjusted.tenantId());
        assertNull(adjusted.digitalSignatureUrl());
        assertNull(currentSignature.getSignerUser());
        assertNull(currentSignature.getSignatureUrl());
        assertNull(currentSignature.getWitnessUser());
        assertEquals(previousMethod, currentSignature.getMethod());
        assertTrue(contracts.mine(TENANT_ID).isEmpty());
        fails(HttpStatus.NOT_FOUND, () -> contracts.detailOfTenant(ID, TENANT_ID));
        fails(HttpStatus.NOT_FOUND, () -> workflow.signByTenant(ID, TENANT_ID, IMAGE, TENANT_USER, null, IP));

        var signed = workflow.signByTenant(ID, newTenantId, IMAGE, newSignerId, null, IP);
        assertEquals("ACTIVE", signed.status());
        assertEquals("RENTED", room.getStatus());
        assertEquals("/api/contracts/signatures/chu-ky.png", signed.digitalSignatureUrl());
        assertEquals(signed.digitalSignatureUrl(), currentSignature.getSignatureUrl());
        assertEquals(newSignerId, currentSignature.getSignerUser().getUserId());
        assertEquals("LEGACY".equals(previousMethod) ? "LEGACY" : "REMOTE", currentSignature.getMethod());
        assertEquals("/anh-ban-truoc.png", earlierSignature.getSignatureUrl());
        assertEquals("/anh-chu-tro.png", landlordSignature.getSignatureUrl());
        assertEquals(3, savedSignatures.size());
        var history = ArgumentCaptor.forClass(ContractAdjustment.class);
        verify(em, org.mockito.Mockito.atLeastOnce()).persist(history.capture());
        assertTrue(history.getAllValues().stream().anyMatch(row -> "TENANT_CHANGE".equals(row.getAdjustmentType())
                && String.valueOf(TENANT_ID).equals(row.getOldValue())
                && String.valueOf(newTenantId).equals(row.getNewValue())));
    }

    @Test
    void khachKhongThayDRAFT() {
        createCompleteDraft();
        assertTrue(contracts.mine(TENANT_ID).isEmpty());
        fails(HttpStatus.NOT_FOUND, () -> contracts.detailOfTenant(ID, TENANT_ID));
        fails(HttpStatus.NOT_FOUND, () -> workflow.requestChange(ID, TENANT_ID, "Tiền thuê", "Cần sửa giá"));
        fails(HttpStatus.NOT_FOUND, () -> workflow.signAsTenant(ID, TENANT_ID, IMAGE, IP));
        fails(HttpStatus.NOT_FOUND, () -> workflow.signByTenant(ID, TENANT_ID, IMAGE, TENANT_USER, null, IP));
        assertEquals("DRAFT", contracts.detail(ID).contract().status());
        workflow.submit(ID, STAFF_USER, IP);
        assertFalse(contracts.mine(TENANT_ID).isEmpty());
        assertEquals("PENDING_TENANT_SIGN", contracts.detailOfTenant(ID, TENANT_ID).contract().status());
    }

    private void createAndSubmit() {
        createCompleteDraft();
        assertNull(workflow.submit(ID, STAFF_USER, IP).temporaryPassword());
        verify(tenantAccounts, never()).createAccount(any(), any(), any());
    }

    private void createCompleteDraft() {
        contracts.create(createRequest(null), STAFF_USER, IP);
        contract.setElectricTerms(complete.getElectricTerms());
        contract.setWaterTerms(complete.getWaterTerms());
    }

    private CreateContractRequest createRequest(Integer bookingId) {
        return createRequest(bookingId, complete.getTemplate().getTemplateId());
    }

    private CreateContractRequest createRequest(Integer bookingId, Integer templateId) {
        return new CreateContractRequest(room.getRoomId(), TENANT_ID, templateId,
                START, END, null, null, null, null, null, bookingId, complete.getPaymentMethod());
    }

    private void stubCollectedDeposit(BigDecimal collected) {
        when(em.createQuery(anyString())).thenReturn(query);
        when(query.setParameter("contractId", ID)).thenReturn(query);
        when(query.getSingleResult()).thenReturn(collected);
    }

    private static ReviseRequest revision() {
        return new ReviseRequest(new BigDecimal("3200000.50"), new BigDecimal("1800000.00"), 1, 6,
                new BigDecimal("15000.00"), "Điện theo công tơ", "Nước theo công tơ", "Wi-Fi", "Hoàn cọc khi trả phòng",
                START.plusDays(1), END.plusMonths(1), "TRANSFER", "Thống nhất lại giá");
    }

    private Optional<ContractVersion> latestVersion() {
        return savedVersions.stream().max(Comparator.comparing(ContractVersion::getVersionNo));
    }

    private List<ContractChangeRequest> openRequests() {
        return savedRequests.stream().filter(r -> "OPEN".equals(r.getStatus())).toList();
    }

    private ContractSignature signature(String party, String method, int version) {
        var signature = new ContractSignature();
        signature.setContract(contract);
        signature.setParty(party);
        signature.setMethod(method);
        signature.setVersionNo(version);
        signature.setSignedAt(LocalDateTime.now());
        return signature;
    }

    private static BusinessException fails(HttpStatus status, Executable action) {
        var error = assertThrows(BusinessException.class, action);
        assertEquals(status, error.getStatus());
        return error;
    }
}
