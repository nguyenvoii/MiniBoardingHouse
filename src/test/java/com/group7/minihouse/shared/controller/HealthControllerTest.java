package com.group7.minihouse.shared.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class HealthControllerTest {

    @SuppressWarnings("unchecked")
    @Test
    void formatMatchesWhatTeacherAsked() {
        var res = HealthController.build(95614952L, 1025507328L);
        assertEquals(HttpStatus.OK, res.getStatusCode());
        // dung thu tu va ten truong cua mau thay dua
        assertEquals("[status, components]", res.getBody().keySet().toString());
        assertEquals("UP", res.getBody().get("status"));
        Map<String, Object> c = (Map<String, Object>) res.getBody().get("components");
        assertEquals("[jvm, memory]", c.keySet().toString());
        assertEquals(Map.of("status", "UP"), c.get("jvm"));
        Map<String, Object> mem = (Map<String, Object>) c.get("memory");
        assertEquals("[status, used, max, usagePercent]", mem.keySet().toString());
        assertEquals(95614952L, mem.get("used"));
        assertEquals(1025507328L, mem.get("max"));
        assertEquals(9.32, mem.get("usagePercent"));
    }

    @Test
    void memoryNearlyFullIsDown503() {
        var res = HealthController.build(960L, 1000L);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, res.getStatusCode());
        assertEquals("DOWN", res.getBody().get("status"));
    }
}
