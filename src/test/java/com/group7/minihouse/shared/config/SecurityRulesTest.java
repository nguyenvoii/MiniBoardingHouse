package com.group7.minihouse.shared.config;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.group7.minihouse.phi.controller.CashierPaymentController;
import com.group7.minihouse.phi.service.PaymentService;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.export.TableExporter;
import com.group7.minihouse.shared.storage.FileStorage;
import com.group7.minihouse.toan.controller.MeterReadingController;
import com.group7.minihouse.toan.dto.MeterDtos.GridResponse;
import com.group7.minihouse.toan.service.MeterGridService;
import com.group7.minihouse.toan.service.MeterReadingService;
import com.group7.minihouse.shared.security.JwtService;
import com.group7.minihouse.shared.security.UserStatusChecker;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Luat URL khi app.security.enabled=true (khong can DB): mac dinh chi nhan vien duoc vao,
 * nguoi thue chi vao /api/me/** va /api/auth/** => dong doi quen @PreAuthorize cung khong lo du lieu cho nguoi thue.
 */
@WebMvcTest(controllers = {SecurityRulesTest.Probe.class, MeterReadingController.class, CashierPaymentController.class})
@Import({SecurityConfig.class, MethodSecurityConfig.class, JwtService.class, SecurityRulesTest.Probe.class})
@TestPropertySource(properties = {
        "app.security.enabled=true",
        "app.jwt.secret=unit-test-secret-unit-test-secret-1234567890"})
class SecurityRulesTest {

    @RestController
    static class Probe {
        @GetMapping("/api/probe/staff") String staff() { return "ok"; }
        @GetMapping("/api/me/probe") String tenantArea() { return "ok"; }
        @GetMapping("/api/auth/probe") String auth() { return "ok"; }
        @GetMapping("/api/invoices/5/detail") String invoiceDetail() { return "ok"; }
        @GetMapping("/api/invoices/5") String invoice() { return "ok"; }
        @org.springframework.web.bind.annotation.PostMapping("/api/auth/forgot-password") String forgot() { return "ok"; }
        @org.springframework.web.bind.annotation.PostMapping("/api/auth/reset-password") String reset() { return "ok"; }
        @org.springframework.web.bind.annotation.PostMapping("/api/auth/verify-reset-code") String verifyReset() { return "ok"; }
        @org.springframework.web.bind.annotation.PostMapping("/api/auth/qr-login") String qr() { return "ok"; }
        @org.springframework.web.bind.annotation.PostMapping("/api/payments/sepay-webhook") String sepay() { return "ok"; }
        @GetMapping("/privacy") String privacy() { return "ok"; }
        @GetMapping("/terms") String terms() { return "ok"; }
        @GetMapping("/pricing") String pricing() { return "ok"; }
        @GetMapping("/contact") String contact() { return "ok"; }
        @org.springframework.web.bind.annotation.PostMapping("/api/auth/register") String register() { return "ok"; }
        @org.springframework.web.bind.annotation.PostMapping("/api/auth/verify-email") String verify() { return "ok"; }
        @org.springframework.web.bind.annotation.PostMapping("/api/auth/resend-verification") String resend() { return "ok"; }
    }

    /** Dang ky chu tro / xac thuc email / yeu cau thue cua khach vang lai KHONG duoc mo ra ngoai: chua dang nhap la 401. */
    @Test
    void registerVerifyAndGuestBookingAreNotPublic() throws Exception {
        for (String path : List.of("/api/auth/register", "/api/auth/verify-email", "/api/auth/resend-verification", "/api/public/booking")) {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path))
                    .andExpect(status().isUnauthorized());
        }
    }

    /** UC4: nguoi quen mat khau chua dang nhap duoc, nen 2 API nay phai cong khai; cac API /api/auth khac thi khong. */
    @Test
    void forgotAndResetPasswordArePublic() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/forgot-password"))
                .andExpect(status().isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/verify-reset-code"))
                .andExpect(status().isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/reset-password"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/auth/probe")).andExpect(status().isUnauthorized());
    }

    /** Trang phap ly phai mo duoc khi chua dang nhap (nguoi dung va don vi duyet dich vu ben thu ba phai doc duoc). */
    @Test
    void legalPagesArePublic() throws Exception {
        for (String path : List.of("/privacy", "/terms", "/pricing", "/contact")) {
            mvc.perform(get(path)).andExpect(status().isOk());
        }
    }

    /** Khach quet QR chua co phien dang nhap nen API doi ma QR phai cong khai (tu kiem tra ma ben trong). */
    @Test
    void qrLoginIsPublic() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/qr-login"))
                .andExpect(status().isOk());
    }

    /** SePay goi webhook khong co token dang nhap (khoa Apikey duoc controller kiem), nen URL nay phai cong khai. */
    @Test
    void sepayWebhookIsPublicWithoutLogin() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/payments/sepay-webhook").header("Authorization", "Apikey abc"))
                .andExpect(status().isOk());
    }

    /** Nguoi thue xem chi tiet hoa don duoc (controller kiem chu so huu), nhung khong vao cac URL hoa don khac. */
    @Test
    void tenantMayOpenInvoiceDetailOnly() throws Exception {
        dbRoles = List.of("TENANT");
        String t = bearer("TENANT");
        mvc.perform(get("/api/invoices/5/detail").header("Authorization", t)).andExpect(status().isOk());
        mvc.perform(get("/api/invoices/5").header("Authorization", t)).andExpect(status().isForbidden());
    }

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockBean UserStatusChecker statusChecker;
    @MockBean MeterReadingService meterReadingService;
    @MockBean MeterGridService meterGridService;
    @MockBean TableExporter tableExporter;
    @MockBean PaymentService paymentService;
    @MockBean FileStorage storage;

    /** Vai tro "trong DB" ma statusChecker tra ve; bearer() dat bang vai tro trong token (nhu chua bi doi). */
    List<String> dbRoles = List.of();

    @BeforeEach
    void databaseKnowsTheUser() {
        when(statusChecker.activeRoles(any())).thenAnswer(inv -> Optional.of(dbRoles));
    }

    /** Quyen lay tu DB moi request, khong lay tu token: giang chuc/doi vai tro co hieu luc NGAY. */
    @Test
    void rolesComeFromTheDatabaseNotFromTheToken() throws Exception {
        String oldToken = bearer("MANAGER");
        dbRoles = List.of("TENANT"); // sau khi cap token, chu tro doi nguoi nay thanh vai tro khac

        mvc.perform(get("/api/probe/staff").header("Authorization", oldToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/me/probe").header("Authorization", oldToken)).andExpect(status().isOk());

        dbRoles = List.of("MANAGER");
        mvc.perform(get("/api/probe/staff").header("Authorization", oldToken)).andExpect(status().isOk());
    }

    /** UC9: khoa tai khoan phai chan NGAY token da cap (kiem tra trang thai trong DB moi request). */
    @Test
    void lockedUsersTokenIsRejectedImmediately() throws Exception {
        when(statusChecker.activeRoles(1)).thenReturn(Optional.empty());

        mvc.perform(get("/api/probe/staff").header("Authorization", bearer("MANAGER")))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me/probe").header("Authorization", bearer("TENANT")))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/probe").header("Authorization", bearer("MANAGER")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void meterAndPaymentReadsFollowRoleMatrix() throws Exception {
        for (var role : List.of("LANDLORD", "MANAGER", "CASHIER", "METER_READER", "TENANT")) {
            String token = bearer(role);
            boolean manager = List.of("LANDLORD", "MANAGER").contains(role);
            int meterStatus = manager || "METER_READER".equals(role) ? 200 : 403;
            int paymentStatus = manager || "CASHIER".equals(role) ? 200 : 403;
            mvc.perform(get("/api/meter-periods").param("propertyId", "1").header("Authorization", token))
                    .andExpect(status().is(meterStatus));
            mvc.perform(get("/api/payments/1").header("Authorization", token))
                    .andExpect(status().is(paymentStatus));
        }
    }

    @Test
    void meterGridExportAndBulkSaveUseMeterRolesAndOnlyManagementCanConfirm() throws Exception {
        String path = "/api/meter-periods/5";
        String payload = """
                {"rows":[{"roomId":11,"newElectric":110,"newWater":12}],"recordedByUserId":999}
                """;
        when(meterGridService.grid(5)).thenReturn(new GridResponse(5, "Kỳ / 12", false, null, null,
                java.math.BigDecimal.valueOf(50), 0, 0, List.of()));
        when(tableExporter.toExcel(any())).thenReturn(new byte[]{1});
        for (var role : List.of("LANDLORD", "MANAGER", "METER_READER", "CASHIER", "TENANT")) {
            String authorization = bearer(role);
            boolean manager = List.of("LANDLORD", "MANAGER").contains(role);
            int meterStatus = manager || "METER_READER".equals(role) ? 200 : 403;
            mvc.perform(get(path + "/grid").header("Authorization", authorization)).andExpect(status().is(meterStatus));
            mvc.perform(get(path + "/export").header("Authorization", authorization)).andExpect(status().is(meterStatus));
            mvc.perform(post(path + "/readings/bulk").header("Authorization", authorization)
                    .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().is(meterStatus));
            mvc.perform(post(path + "/readings/confirm-all").header("Authorization", authorization))
                    .andExpect(status().is(manager ? 200 : 403));
        }
        verify(meterGridService).save(eq(5), argThat(request -> request.rows().get(0).roomId() == 11),
                argThat(actor -> actor.userId() == 1 && actor.hasRole("METER_READER")));
        mvc.perform(post(path + "/readings/bulk").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isUnauthorized());
    }

    private String bearer(String... roles) {
        dbRoles = List.of(roles);
        Integer tenantId = Arrays.asList(roles).contains("TENANT") ? 1 : null;
        return "Bearer " + jwt.generate(new AuthUser(1, "a@b.c", "A", List.of(roles), tenantId));
    }

    @Test
    void tenantTokenCannotReachUnannotatedStaffEndpoint() throws Exception {
        mvc.perform(get("/api/probe/staff").header("Authorization", bearer("TENANT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void staffTokenReachesStaffEndpoint() throws Exception {
        mvc.perform(get("/api/probe/staff").header("Authorization", bearer("MANAGER")))
                .andExpect(status().isOk());
    }

    @Test
    void tenantTokenReachesTenantArea() throws Exception {
        mvc.perform(get("/api/me/probe").header("Authorization", bearer("TENANT")))
                .andExpect(status().isOk());
    }

    @Test
    void staffTokenCannotReachTenantArea() throws Exception {
        mvc.perform(get("/api/me/probe").header("Authorization", bearer("MANAGER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void anyLoggedInUserReachesAuthArea() throws Exception {
        mvc.perform(get("/api/auth/probe").header("Authorization", bearer("TENANT")))
                .andExpect(status().isOk());
    }

    /**
     * Giao dien demo (file tinh /ui/**) khong duoc bi chan khi chua dang nhap; API van phai bi chan.
     * Khong ep 404: may nao co thu muc demo-ui (cau hinh local) thi /ui/index.html tra 200, may khong co thi 404;
     * dieu quan trong la KHONG phai 401/403.
     */
    @Test
    void staticUiIsPublicButApiIsNot() throws Exception {
        int ui = mvc.perform(get("/ui/index.html")).andReturn().getResponse().getStatus();
        org.junit.jupiter.api.Assertions.assertTrue(ui != 401 && ui != 403, "ui bi chan, status = " + ui);
        mvc.perform(get("/api/probe/staff")).andExpect(status().isUnauthorized());
    }

    /** Giao dien Stayly (index.html + /assets/**) phai tai duoc khi chua dang nhap, neu khong thi khong ai dang nhap duoc. */
    @Test
    void staylyFrontendFilesArePublic() throws Exception {
        for (String path : new String[] {"/", "/index.html", "/assets/index-abc.js", "/favicon.ico"}) {
            int s = mvc.perform(get(path)).andReturn().getResponse().getStatus();
            org.junit.jupiter.api.Assertions.assertTrue(s != 401 && s != 403, path + " bi chan, status = " + s);
        }
    }

    @Test
    void noTokenGets401() throws Exception {
        mvc.perform(get("/api/probe/staff")).andExpect(status().isUnauthorized());
    }

    /** Go URL API tren trinh duyet (Accept: text/html) khi chua dang nhap => chuyen ve trang dang nhap, khong hien JSON tho. */
    @Test
    void browserNavigationWithoutLoginIsRedirectedToLoginPage() throws Exception {
        mvc.perform(get("/api/probe/staff").accept(org.springframework.http.MediaType.TEXT_HTML))
                .andExpect(status().isFound())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .header().string("Location", org.hamcrest.Matchers.endsWith("/ui/index.html")));
    }

    /** Swagger/Postman/fetch (Accept json hoac mac dinh) van nhan 401 JSON nhu cu. */
    @Test
    void apiClientsStillGet401Json() throws Exception {
        mvc.perform(get("/api/probe/staff").accept(org.springframework.http.MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }
}
