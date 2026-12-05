package com.group7.minihouse.phi.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.group7.minihouse.phi.service.OccupancyService;
import com.group7.minihouse.shared.config.MethodSecurityConfig;
import com.group7.minihouse.shared.config.SecurityConfig;
import com.group7.minihouse.shared.exception.GlobalExceptionHandler;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.security.JwtService;
import com.group7.minihouse.shared.security.UserStatusChecker;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = OccupancyController.class)
@Import({SecurityConfig.class, MethodSecurityConfig.class, JwtService.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "app.security.enabled=true",
        "app.jwt.secret=unit-test-secret-unit-test-secret-1234567890"})
class OccupancyControllerSecurityTest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockBean OccupancyService service;
    @MockBean UserStatusChecker statusChecker;

    @Test
    void tenantReminderUsesTokenIdentity() throws Exception {
        mvc.perform(get("/api/me/temp-residence").param("tenantId", "99")
                .header("Authorization", tenantBearer())).andExpect(status().isOk());
        verify(service).primaryResidences(7);
    }

    @Test
    void tenantCannotReadStaffListOrUpdateRegistration() throws Exception {
        String bearer = tenantBearer();
        mvc.perform(get("/api/tenants/temp-residence").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        for (String path : List.of("/api/contracts/11/temp-residence", "/api/residents/3/temp-residence")) {
            mvc.perform(put(path).header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"status\":\"EXEMPT\"}")).andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);
    }

    private String tenantBearer() {
        var roles = List.of("TENANT");
        when(statusChecker.activeRoles(any())).thenReturn(Optional.of(roles));
        return "Bearer " + jwt.generate(new AuthUser(1, "a@b.c", "A", roles, 7));
    }
}
