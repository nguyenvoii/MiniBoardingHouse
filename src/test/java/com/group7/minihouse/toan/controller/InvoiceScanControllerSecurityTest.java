package com.group7.minihouse.toan.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.group7.minihouse.shared.config.MethodSecurityConfig;
import com.group7.minihouse.shared.config.SecurityConfig;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.exception.GlobalExceptionHandler;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.security.JwtService;
import com.group7.minihouse.shared.security.UserStatusChecker;
import com.group7.minihouse.toan.service.InvoiceScanService;
import com.group7.minihouse.toan.service.InvoiceScanService.ScanResponse;
import com.group7.minihouse.toan.service.InvoiceService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = InvoiceController.class)
@Import({SecurityConfig.class, MethodSecurityConfig.class, JwtService.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "app.security.enabled=true",
        "app.jwt.secret=unit-test-secret-unit-test-secret-1234567890"})
class InvoiceScanControllerSecurityTest {
    private static final String PATH = "/api/invoices/11/scans";
    private static final byte[] PNG = {(byte) 0x89, 80, 78, 71, 13, 10, 26, 10};

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockBean InvoiceService invoices;
    @MockBean InvoiceScanService scans;
    @MockBean UserStatusChecker statusChecker;
    @TempDir Path folder;

    @ParameterizedTest
    @ValueSource(strings = {"LANDLORD", "MANAGER", "CASHIER"})
    void staffCanUploadListAndReadImage(String role) throws Exception {
        String auth = bearer(role, null);
        ScanResponse scan = new ScanResponse(3, "photo.png", LocalDateTime.now(), 1, "Nhân viên", PATH + "/3/file");
        when(scans.upload(eq(11), any(byte[].class), eq("photo.png"), eq(1), any())).thenReturn(scan);
        when(scans.list(11)).thenReturn(List.of(scan));
        when(scans.file(11, 3)).thenReturn(Files.write(folder.resolve("sample.png"), PNG));

        mvc.perform(multipart(PATH).file(file()).header("Authorization", auth))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.scanId").value(3));
        mvc.perform(get(PATH).header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].fileUrl").value(PATH + "/3/file"));
        mvc.perform(get(PATH + "/3/file").header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().contentType("image/png")).andExpect(content().bytes(PNG));
    }

    @Test
    void tenantAndAnonymousCannotAccessScanEndpoints() throws Exception {
        String auth = bearer("TENANT", 7);
        mvc.perform(multipart(PATH).file(file()).header("Authorization", auth)).andExpect(status().isForbidden());
        mvc.perform(get(PATH).header("Authorization", auth)).andExpect(status().isForbidden());
        mvc.perform(get(PATH + "/3/file").header("Authorization", auth)).andExpect(status().isForbidden());
        mvc.perform(delete(PATH + "/3").header("Authorization", auth)).andExpect(status().isForbidden());
        mvc.perform(get(PATH + "/3/file")).andExpect(status().isUnauthorized());
        verifyNoInteractions(scans);
    }

    @Test
    void onlyLandlordAndManagerCanDeleteAndAnotherInvoiceScanReturns404() throws Exception {
        mvc.perform(delete(PATH + "/3").header("Authorization", bearer("CASHIER", null)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(scans);

        for (String role : List.of("LANDLORD", "MANAGER")) {
            mvc.perform(delete(PATH + "/3").header("Authorization", bearer(role, null)))
                    .andExpect(status().isNoContent());
        }
        verify(scans, times(2)).delete(eq(11), eq(3), eq(1), any());
        when(scans.file(12, 3)).thenThrow(BusinessException.notFound("Ảnh bản ký tay"));
        mvc.perform(get("/api/invoices/12/scans/3/file").header("Authorization", bearer("MANAGER", null)))
                .andExpect(status().isNotFound());
    }

    private static MockMultipartFile file() {
        return new MockMultipartFile("file", "photo.png", "image/png", PNG);
    }

    private String bearer(String role, Integer tenantId) {
        var roles = List.of(role);
        when(statusChecker.activeRoles(1)).thenReturn(Optional.of(roles));
        return "Bearer " + jwt.generate(new AuthUser(1, "test@example.test", "Nhân viên", roles, tenantId));
    }
}
