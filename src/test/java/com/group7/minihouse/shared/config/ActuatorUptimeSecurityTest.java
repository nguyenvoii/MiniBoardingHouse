package com.group7.minihouse.shared.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.group7.minihouse.shared.controller.PingController;
import com.group7.minihouse.shared.exception.GlobalExceptionHandler;
import com.group7.minihouse.shared.security.JwtService;
import com.group7.minihouse.shared.security.UserStatusChecker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Uptime mo cong khai de kiem tra song/chet; cac metrics khac van can token. Test chi kiem luat bao mat (khong co endpoint that nen qua cua = 404). */
@WebMvcTest(controllers = {PingController.class, com.group7.minihouse.shared.controller.HealthController.class})
@Import({SecurityConfig.class, JwtService.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "app.security.enabled=true",
        "app.jwt.secret=unit-test-secret-unit-test-secret-1234567890"})
class ActuatorUptimeSecurityTest {

    @Autowired MockMvc mvc;
    @MockBean UserStatusChecker statusChecker;

    @Test
    void healthIsPublicAndHasTheAgreedJsonShape() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.status").value("UP"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.components.jvm.status").value("UP"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.components.memory.usagePercent").isNumber());
    }

    @Test
    void uptimeIsPublicButOtherMetricsNeedToken() throws Exception {
        mvc.perform(get("/actuator/metrics/process.uptime")).andExpect(status().isNotFound());
        mvc.perform(get("/actuator/metrics/process.start.time")).andExpect(status().isNotFound());
        mvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/metrics/jvm.memory.used")).andExpect(status().isUnauthorized());
    }
}
