package com.group7.minihouse.shared.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.group7.minihouse.shared.controller.HealthController;
import com.group7.minihouse.shared.controller.PingController;
import com.group7.minihouse.shared.exception.GlobalExceptionHandler;
import com.group7.minihouse.shared.security.JwtService;
import com.group7.minihouse.shared.security.UserStatusChecker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Kiem tra thuc te khi Actuator bat day du: /actuator/health van do HealthController phuc vu dung JSON va /actuator/metrics/process.uptime hoat dong. */
@SpringBootTest(classes = ActuatorHealthAndMetricsWiringTest.TestApp.class)
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "app.security.enabled=true",
        "app.jwt.secret=unit-test-secret-unit-test-secret-1234567890"
})
class ActuatorHealthAndMetricsWiringTest {

    @Configuration
    @EnableAutoConfiguration(exclude = {
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            JpaRepositoriesAutoConfiguration.class,
            UserDetailsServiceAutoConfiguration.class
    })
    @Import({SecurityConfig.class, JwtService.class, GlobalExceptionHandler.class, HealthController.class, PingController.class})
    static class TestApp {
    }

    @Autowired MockMvc mvc;
    @MockBean UserStatusChecker statusChecker;

    @Test
    void healthUsesCustomJsonAndUptimeMetricIsExposed() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components.jvm.status").value("UP"))
                .andExpect(jsonPath("$.components.memory.status").exists())
                .andExpect(jsonPath("$.components.memory.used").isNumber())
                .andExpect(jsonPath("$.components.memory.max").isNumber())
                .andExpect(jsonPath("$.components.memory.usagePercent").isNumber());

        mvc.perform(get("/actuator/metrics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.names").isArray());

        mvc.perform(get("/actuator/metrics/process.uptime"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("process.uptime"));

        mvc.perform(get("/actuator/info"))
                .andExpect(status().isUnauthorized());
    }
}
