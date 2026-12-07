package com.group7.minihouse.viet.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.group7.minihouse.phi.repository.FeeItemRepository;
import com.group7.minihouse.phi.service.BillingService;
import com.group7.minihouse.shared.config.MethodSecurityConfig;
import com.group7.minihouse.shared.config.SecurityConfig;
import com.group7.minihouse.shared.entity.MaintenanceLog;
import com.group7.minihouse.shared.entity.MaintenanceRequest;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.User;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.exception.GlobalExceptionHandler;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.security.JwtService;
import com.group7.minihouse.shared.security.UserStatusChecker;
import com.group7.minihouse.shared.storage.FileStorage;
import com.group7.minihouse.viet.controller.MaintenanceController;
import com.group7.minihouse.viet.dto.MaintenanceDtos;
import com.group7.minihouse.viet.dto.MaintenanceDtos.ResolveRequest;
import com.group7.minihouse.viet.dto.MaintenanceDtos.SetChargeRequest;
import com.group7.minihouse.viet.repository.IncidentCategoryRepository;
import com.group7.minihouse.viet.repository.MaintenanceLogRepository;
import com.group7.minihouse.viet.repository.MaintenanceRequestRepository;
import com.group7.minihouse.viet.service.RepairPriceService.PricedItem;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = MaintenanceController.class)
@Import({SecurityConfig.class, MethodSecurityConfig.class, JwtService.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "app.security.enabled=true",
        "app.jwt.secret=unit-test-secret-unit-test-secret-1234567890"})
class MaintenanceServiceTest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockBean MaintenanceService controllerService;
    @MockBean UserStatusChecker statusChecker;
    @MockBean FileStorage storage;

    private final MaintenanceRequestRepository requests = mock(MaintenanceRequestRepository.class);
    private final MaintenanceLogRepository logs = mock(MaintenanceLogRepository.class);
    private final FeeItemRepository feeItems = mock(FeeItemRepository.class);
    private final BillingService billing = mock(BillingService.class);
    private final EntityManager em = mock(EntityManager.class);
    private final MaintenanceRequest request = new MaintenanceRequest();
    private final MaintenanceLog log = new MaintenanceLog();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-07T08:00:00Z"), ZoneOffset.UTC);
    private MaintenanceService service;

    @BeforeEach
    void setUp() {
        service = new MaintenanceService(requests, logs, mock(IncidentCategoryRepository.class),
                mock(TenantRoomResolver.class), mock(NotificationSender.class), storage,
                mock(RepairPriceService.class), feeItems, billing, clock);
        ReflectionTestUtils.setField(service, "em", em);
        Room room = new Room();
        room.setRoomId(7);
        room.setProperty(new Property());
        request.setRoom(room);
        request.setRequestId(3);
        request.setStatus("OPEN");
        log.setRequest(request);
        when(requests.findById(3)).thenReturn(Optional.of(request));
        when(requests.findByIdForUpdate(3)).thenReturn(Optional.of(request));
    }

    @Test
    void tuChoi_batBuocLyDo() {
        for (String reason : List.of("", " quá ngắn ", "x".repeat(256))) {
            assertEquals(HttpStatus.BAD_REQUEST,
                    assertThrows(BusinessException.class, () -> service.reject(3, reason, 5)).getStatus());
            assertEquals("OPEN", request.getStatus());
        }
        var response = service.reject(3, "  Yêu cầu đã được gửi trùng  ", 5);
        assertEquals("REJECTED", response.status());
        assertEquals("Yêu cầu đã được gửi trùng", response.rejectReason());
        assertFalse(response.billed());
        verifyNoInteractions(billing);
    }

    @Test
    void tuChoi_tuRESOLVED_ném409() {
        request.setStatus("RESOLVED");
        assertEquals(HttpStatus.CONFLICT, assertThrows(BusinessException.class,
                () -> service.reject(3, "Yêu cầu đã được gửi trùng", 5)).getStatus());
        assertEquals("RESOLVED", request.getStatus());
    }

    @Test
    void charge_macDinhLayTuPayerHangMuc() {
        when(logs.findFirstByRequest_RequestIdOrderByMaintenanceLogIdDesc(3)).thenReturn(Optional.of(log));
        var tenant = new PricedItem(1, "Vòi nước", BigDecimal.TEN, "cái", "TENANT", BigDecimal.ONE, BigDecimal.TEN);
        var landlord = new PricedItem(2, "Ống nước", BigDecimal.TEN, "cái", "LANDLORD", BigDecimal.ONE, BigDecimal.TEN);
        assertEquals("TENANT", resolveWith(List.of(tenant)));
        assertEquals("LANDLORD", resolveWith(List.of(landlord)));
        assertEquals("UNDECIDED", resolveWith(List.of(tenant, landlord)));
        assertEquals("UNDECIDED", resolveWith(List.of()));
        verifyNoInteractions(billing);
    }

    private String resolveWith(List<PricedItem> items) {
        request.setStatus("IN_PROGRESS");
        request.setChargeTo("UNDECIDED");
        request.setPricedItems(MaintenanceDtos.storePricedItems(items));
        var response = service.resolve(3, new ResolveRequest(BigDecimal.TEN, "Đã xử lý"));
        assertFalse(response.chargeConfirmed());
        assertEquals(BigDecimal.TEN, response.repairCost());
        return response.chargeTo();
    }

    @Test
    void doiChargeKhacMacDinh_thieuLyDo_ném400() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(BusinessException.class,
                () -> service.setCharge(3, new SetChargeRequest("TENANT", ""), 5)).getStatus());
        assertEquals("UNDECIDED", request.getChargeTo());
        var response = service.setCharge(3, new SetChargeRequest("TENANT", "Khách làm hỏng thiết bị"), 5);
        assertEquals("TENANT", response.chargeTo());
        assertEquals("Khách làm hỏng thiết bị", response.chargeReason());
    }

    @Test
    void setCharge_sauKhiXacNhan_ném409() {
        request.setStatus("RESOLVED");
        request.setChargeTo("TENANT");
        request.setChargeConfirmedAt(LocalDateTime.now(clock));
        assertEquals(HttpStatus.CONFLICT, assertThrows(BusinessException.class,
                () -> service.setCharge(3, new SetChargeRequest("LANDLORD", "Chủ trọ nhận chịu phí"), 5)).getStatus());
        assertEquals("TENANT", request.getChargeTo());
    }

    @Test
    void confirmCharge_ghiNguoiXacNhanVaChiThemMotLan() {
        request.setChargeTo("TENANT");
        request.setStatus("CLOSED");
        log.setRepairCost(BigDecimal.TEN);
        when(logs.findFirstByRequest_RequestIdOrderByMaintenanceLogIdDesc(3)).thenReturn(Optional.of(log));
        User actor = new User();
        actor.setUserId(5);
        when(em.getReference(User.class, 5)).thenReturn(actor);
        when(billing.addRepairCharge(3, 5)).thenAnswer(invocation -> {
            assertEquals(actor, request.getChargeConfirmedBy());
            assertEquals(LocalDateTime.now(clock), request.getChargeConfirmedAt());
            when(feeItems.existsBySourceRequestId(3)).thenReturn(true);
            return Optional.of(40);
        });
        when(billing.willBeCharged(3)).thenReturn(true);

        var response = service.confirmCharge(3, 5);
        assertTrue(response.billed());
        assertTrue(response.chargeConfirmed());
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(BusinessException.class, () -> service.confirmCharge(3, 5)).getStatus());
        verify(billing).addRepairCharge(3, 5);
    }

    @Test
    void confirmCharge_khongCoHopDongDeThu_409VaKhongGhiXacNhan() {
        request.setChargeTo("TENANT");
        request.setStatus("RESOLVED");
        log.setRepairCost(BigDecimal.TEN);
        when(logs.findFirstByRequest_RequestIdOrderByMaintenanceLogIdDesc(3)).thenReturn(Optional.of(log));
        User actor = new User();
        actor.setUserId(5);
        when(em.getReference(User.class, 5)).thenReturn(actor);
        when(billing.addRepairCharge(3, 5)).thenReturn(Optional.empty());
        when(billing.willBeCharged(3)).thenReturn(false);
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(BusinessException.class, () -> service.confirmCharge(3, 5)).getStatus());
    }

    @Test
    void setCharge_yeuCauDaDongNhungChuaXacNhan_doiDuoc() {
        request.setStatus("CLOSED");
        request.setChargeTo("LANDLORD");
        var response = service.setCharge(3, new SetChargeRequest("TENANT", "Khách làm hỏng thiết bị"), 5);
        assertEquals("TENANT", response.chargeTo());
    }

    @Test
    void confirmCharge_chiPhi0_khongXacNhan() {
        request.setChargeTo("TENANT");
        request.setStatus("RESOLVED");
        log.setRepairCost(BigDecimal.ZERO);
        when(logs.findFirstByRequest_RequestIdOrderByMaintenanceLogIdDesc(3)).thenReturn(Optional.of(log));
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(BusinessException.class, () -> service.confirmCharge(3, 5)).getStatus());
        assertFalse(service.get(3).chargeConfirmed());
        verifyNoInteractions(billing);
    }

    @Test
    void confirmCharge_nhanVienKhongPhaiLANDLORD_403() throws Exception {
        String path = "/api/maintenance/3/confirm-charge";
        mvc.perform(post(path).header("Authorization", bearer(1, "CASHIER")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(controllerService);

        mvc.perform(post(path).header("Authorization", bearer(2, "MANAGER")))
                .andExpect(status().isOk());
        mvc.perform(post(path).header("Authorization", bearer(3, "LANDLORD")))
                .andExpect(status().isOk());
        verify(controllerService).confirmCharge(3, 2);
        verify(controllerService).confirmCharge(3, 3);
    }

    private String bearer(int userId, String role) {
        var roles = List.of(role);
        when(statusChecker.activeRoles(userId)).thenReturn(Optional.of(roles));
        return "Bearer " + jwt.generate(new AuthUser(userId, "staff@example.test", "Nhân viên", roles, null));
    }
}
