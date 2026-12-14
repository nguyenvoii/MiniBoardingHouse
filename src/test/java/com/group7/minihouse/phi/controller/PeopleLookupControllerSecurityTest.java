package com.group7.minihouse.phi.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.group7.minihouse.phi.dto.PeopleDtos.PersonRow;
import com.group7.minihouse.phi.dto.PeopleDtos.VehicleHit;
import com.group7.minihouse.phi.service.ActivityLogService;
import com.group7.minihouse.phi.service.PeopleLookupService;
import com.group7.minihouse.shared.config.MethodSecurityConfig;
import com.group7.minihouse.shared.config.SecurityConfig;
import com.group7.minihouse.shared.exception.GlobalExceptionHandler;
import com.group7.minihouse.shared.export.TableData;
import com.group7.minihouse.shared.export.TableExporter;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.security.JwtService;
import com.group7.minihouse.shared.security.UserStatusChecker;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = PeopleLookupController.class)
@Import({SecurityConfig.class, MethodSecurityConfig.class, JwtService.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "app.security.enabled=true",
        "app.jwt.secret=unit-test-secret-unit-test-secret-1234567890"})
class PeopleLookupControllerSecurityTest {

    private static final String PEOPLE = "/api/occupancy/people";
    private static final String EXPORT = PEOPLE + "/export";
    private static final String VEHICLES = "/api/vehicles/lookup";

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockBean PeopleLookupService service;
    @MockBean ActivityLogService activityLogService;
    @MockBean TableExporter exporter;
    @MockBean UserStatusChecker statusChecker;

    @Test
    void cashierCannotUseFullIdOrExport() throws Exception {
        String bearer = bearer("CASHIER");
        mvc.perform(get(PEOPLE).param("propertyId", "3").param("full", "true").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(get(EXPORT).param("propertyId", "3").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service, activityLogService, exporter);

        mvc.perform(get(PEOPLE).param("propertyId", "3").header("Authorization", bearer))
                .andExpect(status().isOk());
        mvc.perform(get(VEHICLES).param("propertyId", "3").param("plate", "123").header("Authorization", bearer))
                .andExpect(status().isOk());
        verify(service).search(3, null, false);
        verify(service).vehicles(3, "123");
        verifyNoInteractions(activityLogService, exporter);
    }

    @Test
    void meterReaderForbidden() throws Exception {
        assertLookupForbidden("METER_READER");
    }

    @Test
    void tenantForbidden() throws Exception {
        assertLookupForbidden("TENANT");
    }

    @Test
    void managerFullIdIsLogged() throws Exception {
        when(service.search(3, "Nguyễn An", true)).thenReturn(List.of(person()));

        mvc.perform(get(PEOPLE).param("propertyId", "3").param("q", "Nguyễn An").param("full", "true")
                .header("Authorization", bearer("MANAGER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].idNumber").value("079123456789"))
                .andExpect(jsonPath("$.data[0].tenantId").value(7))
                .andExpect(jsonPath("$.data[0].holderName").value("Nguyễn An"));

        var description = ArgumentCaptor.forClass(String.class);
        verify(activityLogService).log(eq(1), eq("VIEW_FULL_ID_CARDS"), description.capture(), eq("127.0.0.1"));
        assertTrue(description.getValue().contains("3"));
        assertTrue(description.getValue().contains("Nguyễn An"));
    }

    @Test
    void vehicleLookupExposesHolderWithoutPhoneOrIdCard() throws Exception {
        when(service.vehicles(3, "123")).thenReturn(List.of(
                new VehicleHit("59A1-123.45", "MOTORBIKE", "Bảo Linh", "P101", "RESIDENT", 7, "Nguyễn An")));

        mvc.perform(get(VEHICLES).param("propertyId", "3").param("plate", "123")
                .header("Authorization", bearer("CASHIER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].tenantId").value(7))
                .andExpect(jsonPath("$.data[0].holderName").value("Nguyễn An"))
                .andExpect(jsonPath("$.data[0].phone").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data[0].idNumber").doesNotHaveJsonPath());
    }

    @Test
    void landlordExportOk() throws Exception {
        when(service.search(3, null, true)).thenReturn(List.of(person()));
        byte[] file = {80, 75, 3, 4};
        when(exporter.toExcel(any(TableData.class))).thenReturn(file);

        mvc.perform(get(EXPORT).param("propertyId", "3").header("Authorization", bearer("LANDLORD")))
                .andExpect(status().isOk())
                .andExpect(content().contentType(TableExporter.EXCEL_TYPE))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"danh-sach-nguoi-o.xlsx\""))
                .andExpect(content().bytes(file));

        var data = ArgumentCaptor.forClass(TableData.class);
        verify(exporter).toExcel(data.capture());
        int idColumn = data.getValue().headers().indexOf("CCCD");
        assertEquals("079123456789", data.getValue().rows().get(0).get(idColumn));
        verify(activityLogService).log(eq(1), eq("EXPORT_RESIDENTS"), contains("3"), eq("127.0.0.1"));
    }

    private void assertLookupForbidden(String role) throws Exception {
        String bearer = bearer(role);
        mvc.perform(get(PEOPLE).param("propertyId", "3").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(get(EXPORT).param("propertyId", "3").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(get(VEHICLES).param("propertyId", "3").param("plate", "123").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service, activityLogService, exporter);
    }

    private String bearer(String role) {
        var roles = List.of(role);
        when(statusChecker.activeRoles(any())).thenReturn(Optional.of(roles));
        Integer tenantId = "TENANT".equals(role) ? 7 : null;
        return "Bearer " + jwt.generate(new AuthUser(1, "a@b.c", "Người dùng", roles, tenantId));
    }

    private static PersonRow person() {
        return new PersonRow("HOLDER", "Nguyễn An", "P101", 11, null, null, "079123456789",
                "PENDING", false, List.of(), null, 7, "Nguyễn An", null);
    }
}
