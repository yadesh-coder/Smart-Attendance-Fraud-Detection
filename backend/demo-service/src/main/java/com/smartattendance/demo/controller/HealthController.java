package com.smartattendance.demo.controller;

import com.smartattendance.demo.repository.DemoReadRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);

    private final DemoReadRepository repo;

    public HealthController(DemoReadRepository repo) {
        this.repo = repo;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("service", "demo-service");
        body.put("mode", "READ_ONLY_CLOUD_DEMO");
        body.put("status", "UP");
        body.put("originalMicroservicesOnline", false);
        return ResponseEntity.ok(body);
    }

    @GetMapping("/ready")
    public ResponseEntity<Map<String, Object>> ready() {
        boolean dbOk = false;
        try {
            dbOk = repo.pingDatabase();
        } catch (Exception ex) {
            log.warn("Readiness DB ping failed ({})", ex.getClass().getSimpleName());
            dbOk = false;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("service", "demo-service");
        body.put("mode", "READ_ONLY_CLOUD_DEMO");
        body.put("database", dbOk ? "UP" : "DOWN");
        body.put("status", dbOk ? "READY" : "NOT_READY");
        return ResponseEntity.status(dbOk ? 200 : 503).body(body);
    }
}
