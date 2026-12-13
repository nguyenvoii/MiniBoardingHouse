package com.group7.minihouse.phi.controller;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.group7.minihouse.phi.dto.UtilityConfigDtos.EffectiveConfig;
import com.group7.minihouse.phi.dto.UtilityConfigDtos.PropertyConfig;
import com.group7.minihouse.phi.dto.UtilityConfigDtos.RoomConfigRequest;
import com.group7.minihouse.phi.dto.UtilityConfigDtos.RoomConfigResponse;
import com.group7.minihouse.phi.service.UtilityConfigService;
import com.group7.minihouse.shared.config.MethodSecurityConfig;
import com.group7.minihouse.shared.config.SecurityConfig;
import com.group7.minihouse.shared.exception.GlobalExceptionHandler;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.security.JwtService;
import com.group7.minihouse.shared.security.UserStatusChecker;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(controllers = UtilityConfigController.class)
@Import({SecurityConfig.class, MethodSecurityConfig.class, JwtService.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "app.security.enabled=true",
        "app.jwt.secret=unit-test-secret-unit-test-secret-1234567890"})
class UtilityConfigControllerSecurityTest {

    private static final String PROPERTY = "/api/properties/1/utility-config";
    private static final String ROOM = "/api/rooms/2/utility-config";
    private static final String PROPERTY_BODY = """
            {"electricMode":"BY_METER","waterMode":"SHARED","waterFixedPrice":null,"sharedAllocation":"PER_ROOM"}
            """;
    private static final String ROOM_BODY = """
            {"electricMode":null,"waterMode":null,"waterFixedPrice":null}
            """;

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockBean UtilityConfigService service;
    @MockBean UserStatusChecker statusChecker;

    @Test
    void cashierCannotUpdatePropertyOrRoom() throws Exception {
        String bearer = bearer("CASHIER");
        putConfig(PROPERTY, PROPERTY_BODY, bearer).andExpect(status().isForbidden());
        putConfig(ROOM, ROOM_BODY, bearer).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {"MANAGER", "LANDLORD"})
    void managerAndLandlordCanUpdatePropertyAndRoom(String role) throws Exception {
        String bearer = bearer(role);
        var property = new PropertyConfig("BY_METER", "SHARED", null, "PER_ROOM");
        var room = new RoomConfigRequest(null, null, null);
        when(service.updateProperty(1, property, 7, "127.0.0.1")).thenReturn(property);
        when(service.updateRoom(2, room, 7, "127.0.0.1")).thenReturn(roomResponse());

        putConfig(PROPERTY, PROPERTY_BODY, bearer).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sharedAllocation").value("PER_ROOM"));
        putConfig(ROOM, ROOM_BODY, bearer).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.effective.waterMode").value("SHARED"));
        verify(service).updateProperty(1, property, 7, "127.0.0.1");
        verify(service).updateRoom(2, room, 7, "127.0.0.1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"CASHIER", "METER_READER"})
    void staffCanReadPropertyAndRoom(String role) throws Exception {
        String bearer = bearer(role);
        when(service.getProperty(1)).thenReturn(new PropertyConfig("BY_METER", "SHARED", null, "PER_ROOM"));
        when(service.getRoom(2)).thenReturn(roomResponse());

        mvc.perform(get(PROPERTY).header("Authorization", bearer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.electricMode").value("BY_METER"));
        mvc.perform(get(ROOM).header("Authorization", bearer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.waterMode").value(nullValue()))
                .andExpect(jsonPath("$.data.effective.waterMode").value("SHARED"));
    }

    @Test
    void tenantCannotReadOrUpdatePropertyOrRoom() throws Exception {
        String bearer = bearer("TENANT");
        mvc.perform(get(PROPERTY).header("Authorization", bearer)).andExpect(status().isForbidden());
        mvc.perform(get(ROOM).header("Authorization", bearer)).andExpect(status().isForbidden());
        putConfig(PROPERTY, PROPERTY_BODY, bearer).andExpect(status().isForbidden());
        putConfig(ROOM, ROOM_BODY, bearer).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    private ResultActions putConfig(String path, String body, String bearer) throws Exception {
        return mvc.perform(put(path).header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String bearer(String role) {
        var roles = List.of(role);
        when(statusChecker.activeRoles(any())).thenReturn(Optional.of(roles));
        return "Bearer " + jwt.generate(new AuthUser(7, "a@b.c", "A", roles, "TENANT".equals(role) ? 3 : null));
    }

    private static RoomConfigResponse roomResponse() {
        return new RoomConfigResponse(null, null, null, new EffectiveConfig("BY_METER", "SHARED", null));
    }
}
