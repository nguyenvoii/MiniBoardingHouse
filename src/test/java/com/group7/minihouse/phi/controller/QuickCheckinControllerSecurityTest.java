package com.group7.minihouse.phi.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.group7.minihouse.phi.dto.QuickCheckinDtos.ExistingTenant;
import com.group7.minihouse.phi.dto.QuickCheckinDtos.QuickCheckinRequest;
import com.group7.minihouse.phi.dto.QuickCheckinDtos.QuickCheckinResult;
import com.group7.minihouse.phi.service.QuickCheckinService;
import com.group7.minihouse.shared.config.MethodSecurityConfig;
import com.group7.minihouse.shared.config.SecurityConfig;
import com.group7.minihouse.shared.exception.GlobalExceptionHandler;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.security.JwtService;
import com.group7.minihouse.shared.security.UserStatusChecker;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = QuickCheckinController.class)
@Import({SecurityConfig.class, MethodSecurityConfig.class, JwtService.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "app.security.enabled=true",
        "app.jwt.secret=unit-test-secret-unit-test-secret-1234567890"})
class QuickCheckinControllerSecurityTest {

    private static final String PATH = "/api/checkin/quick";
    private static final String BODY = """
            {"roomId":1,"fullName":"Nguyễn Văn An","phone":"0900000001","idNumber":"012345678901",
             "movedInOn":"2026-12-05","residents":[{"fullName":"Nguyễn Minh"}],
             "vehicles":[{"licensePlate":"59A1-12345"},
                         {"vehicle":{"licensePlate":"59A1-12346"},"residentIndex":0}]}
            """;

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockBean QuickCheckinService service;
    @MockBean UserStatusChecker statusChecker;

    @ParameterizedTest
    @ValueSource(strings = {"CASHIER", "METER_READER", "TENANT"})
    void otherRolesForbidden(String role) throws Exception {
        mvc.perform(post(PATH).header("Authorization", bearer(role)).contentType(MediaType.APPLICATION_JSON)
                .content(BODY)).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {"MANAGER", "LANDLORD"})
    void landlordAndManagerCanCheckIn(String role) throws Exception {
        when(service.checkin(any(), eq(5), eq("127.0.0.1"))).thenReturn(new QuickCheckinResult("CREATED", 21, 7,
                LocalDate.of(2026, 12, 5), LocalDate.of(2027, 12, 4), null));

        mvc.perform(post(PATH).header("Authorization", bearer(role)).contentType(MediaType.APPLICATION_JSON)
                .content(BODY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CREATED"))
                .andExpect(jsonPath("$.data.contractId").value(21));

        var req = ArgumentCaptor.forClass(QuickCheckinRequest.class);
        verify(service).checkin(req.capture(), eq(5), eq("127.0.0.1"));
        assertEquals("59A1-12345", req.getValue().vehicles().get(0).vehicle().licensePlate());
        assertNull(req.getValue().vehicles().get(0).residentIndex());
        assertEquals("59A1-12346", req.getValue().vehicles().get(1).vehicle().licensePlate());
        assertEquals(0, req.getValue().vehicles().get(1).residentIndex());
    }

    @Test
    void needsConfirmReturnsMaskedProfileWithHttp200() throws Exception {
        when(service.checkin(any(), eq(5), eq("127.0.0.1"))).thenReturn(new QuickCheckinResult("NEEDS_CONFIRM",
                null, null, null, null, new ExistingTenant(7, "Nguyễn Văn Nam", "0900000001", "********8901")));

        mvc.perform(post(PATH).header("Authorization", bearer("MANAGER")).contentType(MediaType.APPLICATION_JSON)
                .content(BODY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("NEEDS_CONFIRM"))
                .andExpect(jsonPath("$.data.existing.idMasked").value("********8901"));
    }

    private String bearer(String role) {
        var roles = List.of(role);
        when(statusChecker.activeRoles(any())).thenReturn(Optional.of(roles));
        return "Bearer " + jwt.generate(new AuthUser(5, "tk@example.test", "Nhân viên", roles,
                "TENANT".equals(role) ? 7 : null));
    }
}
