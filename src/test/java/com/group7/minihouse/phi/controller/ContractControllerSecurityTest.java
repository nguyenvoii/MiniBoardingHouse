package com.group7.minihouse.phi.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.group7.minihouse.phi.service.AddendumService;
import com.group7.minihouse.phi.service.ContractService;
import com.group7.minihouse.phi.service.ContractWorkflowService;
import com.group7.minihouse.shared.config.MethodSecurityConfig;
import com.group7.minihouse.shared.config.SecurityConfig;
import com.group7.minihouse.shared.exception.GlobalExceptionHandler;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.security.JwtService;
import com.group7.minihouse.shared.security.UserStatusChecker;
import com.group7.minihouse.shared.storage.FileStorage;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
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

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockBean ContractService service;
    @MockBean ContractWorkflowService workflow;
    @MockBean AddendumService addenda;
    @MockBean FileStorage fileStorage;
    @MockBean UserStatusChecker statusChecker;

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
        verify(workflow).signAsLandlord(eq(11), aryEq(bytes), eq(2), any());
        verify(workflow).signAsLandlord(eq(11), aryEq(bytes), eq(3), any());
    }

    @Test
    void cashierKhongKyDuocPhuLucBenChoThue_managerVaLandlordThiDuoc() throws Exception {
        byte[] bytes = {1, 2};
        var image = new MockMultipartFile("image", "signature.png", "image/png", bytes);
        String path = "/api/contracts/11/addenda/2/landlord-sign";
        mvc.perform(multipart(path).file(image).header("Authorization", bearer(1, "CASHIER")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(addenda);

        mvc.perform(multipart(path).file(image).header("Authorization", bearer(2, "MANAGER")))
                .andExpect(status().isOk());
        mvc.perform(multipart(path).file(image).header("Authorization", bearer(3, "LANDLORD")))
                .andExpect(status().isOk());
        verify(addenda).signAsLandlord(eq(11), eq(2), aryEq(bytes), eq(2), any());
        verify(addenda).signAsLandlord(eq(11), eq(2), aryEq(bytes), eq(3), any());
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
        verify(workflow).signInPerson(eq(11), aryEq(bytes), eq(1), any());
    }

    private String bearer(int userId, String role) {
        var roles = List.of(role);
        when(statusChecker.activeRoles(userId)).thenReturn(Optional.of(roles));
        return "Bearer " + jwt.generate(new AuthUser(userId, "a@b.c", "A", roles, null));
    }
}
