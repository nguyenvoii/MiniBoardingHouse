package com.group7.minihouse.shared.controller;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /actuator/health: dinh dang JSON theo yeu cau cua thay (status + jvm + memory), khong boc trong "details".
 * Actuator chuan tat health (management.endpoint.health.enabled=false) de cong nay phuc vu duong dan do.
 * shortcut: chi kiem JVM va bo nho, khong kiem DB; muon kiem DB thi them component "db" o day.
 */
@RestController
public class HealthController {

    /** Bo nho dung tu nguong nay tro len coi la DOWN (503). */
    static final double MEMORY_DOWN_PERCENT = 95.0;

    @GetMapping("/actuator/health")
    public ResponseEntity<Map<String, Object>> health() {
        Runtime rt = Runtime.getRuntime();
        return build(rt.totalMemory() - rt.freeMemory(), rt.maxMemory());
    }

    static ResponseEntity<Map<String, Object>> build(long used, long max) {
        double percent = Math.round(used * 10000.0 / max) / 100.0;
        String memoryStatus = percent >= MEMORY_DOWN_PERCENT ? "DOWN" : "UP";

        Map<String, Object> jvm = new LinkedHashMap<>();
        jvm.put("status", "UP");
        Map<String, Object> memory = new LinkedHashMap<>();
        memory.put("status", memoryStatus);
        memory.put("used", used);
        memory.put("max", max);
        memory.put("usagePercent", percent);
        Map<String, Object> components = new LinkedHashMap<>();
        components.put("jvm", jvm);
        components.put("memory", memory);

        boolean up = "UP".equals(memoryStatus);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", up ? "UP" : "DOWN");
        body.put("components", components);
        return ResponseEntity.status(up ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }
}
