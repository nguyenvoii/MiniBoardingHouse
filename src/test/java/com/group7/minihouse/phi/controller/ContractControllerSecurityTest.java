package com.group7.minihouse.phi.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.group7.minihouse.phi.dto.ContractWorkflowDtos.SignatureResponse;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.VersionResponse;
import com.group7.minihouse.phi.service.AddendumService;
import com.group7.minihouse.phi.service.ContractService;
import com.group7.minihouse.phi.service.ContractWorkflowService;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.config.MethodSecurityConfig;
import com.group7.minihouse.shared.config.SecurityConfig;
import com.group7.minihouse.shared.exception.GlobalExceptionHandler;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.security.JwtService;
import com.group7.minihouse.shared.security.UserStatusChecker;
import com.group7.minihouse.shared.storage.FileStorage;
import java.time.LocalDateTime;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = ContractController.class)
@Import({SecurityConfig.class, MethodSecurityConfig.class, JwtService.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "app.security.enabled=true",
        "app.jwt.secret=unit-test-secret-unit-test-secret-1234567890"})
class ContractControllerSecurityTest {

    private static final String ADDENDA = "/api/contracts/11/addenda";
    private static final String ADDENDUM = ADDENDA + "/2";
    private static final String ADDENDUM_BODY = "{\"type\":\"OTHER\",\"note\":\"Nội dung phụ lục\"}";
    private static final String CANCEL_BODY = "{\"reason\":\"Khách đổi kế hoạch thuê\"}";

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockBean ContractService service;
    @MockBean ContractWorkflowService workflow;
    @MockBean AddendumService addenda;
    @MockBean FileStorage fileStorage;
    @MockBean UserStatusChecker statusChecker;

    @Test
    void occupiedRoomIdsChiChoChuTroVaQuanLy() throws Exception {
        String path = "/api/contracts/occupied-room-ids";
        when(service.occupiedRoomIds()).thenReturn(List.of(12, 29));
        mvc.perform(get(path).header("Authorization", bearer(1, "CASHIER")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
        for (String role : List.of("LANDLORD", "MANAGER")) {
            mvc.perform(get(path).header("Authorization", bearer(2, role)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[0]").value(12))
                    .andExpect(jsonPath("$.data[1]").value(29));
        }
    }

    @Test
    void staffVaKhachDocPhienBanQuaHaiDuongDanRieng() throws Exception {
        String staff = "/api/contracts/11/versions";
        String mine = "/api/me/contracts/11/versions";
        LocalDateTime signedAt = LocalDateTime.of(2026, 12, 7, 8, 30);
        var version = new VersionResponse(2, signedAt.minusDays(1), "Theo yêu cầu", "Giá thuê đã sửa",
                List.of(new SignatureResponse("TENANT", signedAt, "REMOTE")));
        when(workflow.listVersions(11)).thenReturn(List.of(version));
        when(workflow.listVersionsOfTenant(11, 22)).thenReturn(List.of(version));
        when(workflow.listVersionsOfTenant(11, 33)).thenThrow(BusinessException.notFound("Hợp đồng 11"));
        String manager = bearer(2, "MANAGER");
        String tenant = bearer(3, "TENANT", 22);
        mvc.perform(get(staff).header("Authorization", tenant)).andExpect(status().isForbidden());
        mvc.perform(get(mine).header("Authorization", manager)).andExpect(status().isForbidden());
        verifyNoInteractions(workflow);

        mvc.perform(get(staff).header("Authorization", manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].versionNo").value(2))
                .andExpect(jsonPath("$.data[0].contentSnapshot").value("Giá thuê đã sửa"));
        mvc.perform(get(mine).header("Authorization", tenant)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].reason").value("Theo yêu cầu"))
                .andExpect(jsonPath("$.data[0].createdAt").exists())
                .andExpect(jsonPath("$.data[0].signatures[0].party").value("TENANT"))
                .andExpect(jsonPath("$.data[0].signatures[0].method").value("REMOTE"))
                .andExpect(jsonPath("$.data[0].signatures[0].signedAt").exists());
        mvc.perform(get(mine).header("Authorization", bearer(4, "TENANT", 33)))
                .andExpect(status().isNotFound());
    }

    @Test
    void cashierKhongKyDuocBenChoThue_managerVaLandlordThiDuoc() throws Exception {
        byte[] bytes = {1, 2};
        var image = new MockMultipartFile("image", "signature.png", "image/png", bytes);
        String path = "/api/contracts/11/landlord-sign";
        mvc.perform(multipart(path).file(image).header("Authorization", bearer(1, "CASHIER")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(workflow);

        mvc.perform(multipart(path).file(image).header("Authorization", bearer(2, "MANAGER")))
                .andExpect(status().isOk());
        mvc.perform(multipart(path).file(image).header("Authorization", bearer(3, "LANDLORD")))
                .andExpect(status().isOk());
        verify(workflow).signAsLandlord(eq(11), aryEq(bytes), isNull(), isNull(), eq(2), any());
        verify(workflow).signAsLandlord(eq(11), aryEq(bytes), isNull(), isNull(), eq(3), any());
    }

    @Test
    void cashierChiDuocLamChungKhiKhachKyPhuLuc() throws Exception {
        byte[] bytes = {1, 2};
        var image = new MockMultipartFile("image", "signature.png", "image/png", bytes);
        String bearer = bearer(1, "CASHIER");
        mvc.perform(post(ADDENDA).header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON).content(ADDENDUM_BODY))
                .andExpect(status().isForbidden());
        mvc.perform(get(ADDENDA).header("Authorization", bearer)).andExpect(status().isForbidden());
        mvc.perform(multipart(ADDENDUM + "/landlord-sign").file(image).header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(post(ADDENDUM + "/cancel").header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON).content(CANCEL_BODY))
                .andExpect(status().isForbidden());
        verifyNoInteractions(addenda);

        mvc.perform(multipart(ADDENDUM + "/sign-in-person").file(image).header("Authorization", bearer))
                .andExpect(status().isOk());
        verify(addenda).signInPerson(eq(11), eq(2), aryEq(bytes), eq(1), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"MANAGER", "LANDLORD"})
    void managerVaLandlordQuanLyVaKyPhuLuc(String role) throws Exception {
        String bearer = bearer(2, role);
        byte[] bytes = {1, 2};
        var image = new MockMultipartFile("image", "signature.png", "image/png", bytes);
        mvc.perform(post(ADDENDA).header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON).content(ADDENDUM_BODY))
                .andExpect(status().isOk());
        mvc.perform(get(ADDENDA).header("Authorization", bearer)).andExpect(status().isOk());
        mvc.perform(multipart(ADDENDUM + "/sign-in-person").file(image).header("Authorization", bearer))
                .andExpect(status().isOk());
        mvc.perform(multipart(ADDENDUM + "/landlord-sign").file(image).header("Authorization", bearer))
                .andExpect(status().isOk());
        mvc.perform(post(ADDENDUM + "/cancel").header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON).content(CANCEL_BODY))
                .andExpect(status().isOk());
        verify(addenda).create(eq(11), any(), eq(2), any());
        verify(addenda).list(11);
        verify(addenda).signInPerson(eq(11), eq(2), aryEq(bytes), eq(2), any());
        verify(addenda).signAsLandlord(eq(11), eq(2), aryEq(bytes), eq(2), any());
        verify(addenda).cancel(eq(11), eq(2), eq("Khách đổi kế hoạch thuê"), eq(2), any());
    }

    @Test
    void meterReaderCannotSubmitReviseWitnessOrCancel() throws Exception {
        String bearer = bearer(4, "METER_READER");
        var image = new MockMultipartFile("image", "signature.png", "image/png", new byte[] {1, 2});
        mvc.perform(post("/api/contracts/11/submit").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/contracts/11/revise").header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"monthlyRentPrice\":3200000}"))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/api/contracts/11/sign-in-person").file(image).header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/contracts/11/cancel").header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Khách đổi kế hoạch thuê\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(workflow);
    }

    @Test
    void cashierCanSubmitAndWitnessButCannotRevise() throws Exception {
        String bearer = bearer(1, "CASHIER");
        byte[] bytes = {1, 2};
        var image = new MockMultipartFile("image", "signature.png", "image/png", bytes);
        mvc.perform(put("/api/contracts/11/revise").header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"monthlyRentPrice\":3200000}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(workflow);

        mvc.perform(post("/api/contracts/11/submit").header("Authorization", bearer))
                .andExpect(status().isOk());
        mvc.perform(multipart("/api/contracts/11/sign-in-person").file(image).header("Authorization", bearer))
                .andExpect(status().isOk());
        verify(workflow).submit(eq(11), eq(1), any());
        verify(workflow).signInPerson(eq(11), aryEq(bytes), isNull(), isNull(), eq(1), any());
    }

    @Test
    void cashierLamChungBangGiayNhungKhongKyBenChoThue() throws Exception {
        String cashier = bearer(1, "CASHIER");
        var image = new MockMultipartFile("image", "ban-ky.png", "image/png", new byte[] {1, 2});
        mvc.perform(multipart("/api/contracts/11/landlord-sign").file(image).param("method", "PAPER")
                .header("Authorization", cashier)).andExpect(status().isForbidden());
        verifyNoInteractions(workflow);
        mvc.perform(multipart("/api/contracts/11/sign-in-person").file(image).param("method", "PAPER")
                .param("versionNo", "2")
                .header("Authorization", cashier)).andExpect(status().isOk());
        verify(workflow).signInPerson(eq(11), aryEq(image.getBytes()), eq("PAPER"), eq(2), eq(1), any());
    }

    @Test
    void anhKyGiayCanDangNhapNhanVien() throws Exception {
        String path = "/api/contracts/11/versions/1/paper-signatures/TENANT";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization", bearer(3, "TENANT", 22)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
        when(service.paperSignature(11, 1, "TENANT")).thenThrow(BusinessException.notFound("Ảnh hợp đồng ký giấy"));
        mvc.perform(get(path).header("Authorization", bearer(2, "MANAGER")))
                .andExpect(status().isNotFound());
    }

    private String bearer(int userId, String role) {
        return bearer(userId, role, null);
    }

    private String bearer(int userId, String role, Integer tenantId) {
        var roles = List.of(role);
        when(statusChecker.activeRoles(userId)).thenReturn(Optional.of(roles));
        return "Bearer " + jwt.generate(new AuthUser(userId, "a@b.c", "A", roles, tenantId));
    }
}
