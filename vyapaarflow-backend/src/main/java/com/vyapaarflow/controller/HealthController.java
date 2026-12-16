package com.vyapaarflow.controller;

import com.vyapaarflow.dto.ApiResponse;
import com.vyapaarflow.dto.HealthResponse;
import com.vyapaarflow.service.HealthService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes Phase 1 connectivity and health verification endpoints.
 */
@RestController
@RequestMapping("/api")
public class HealthController {

    private final HealthService healthService;

    public HealthController(HealthService healthService) {
        this.healthService = healthService;
    }

    @GetMapping("/health")
    public ResponseEntity<ApiResponse<HealthResponse>> getHealth() {
        HealthResponse health = healthService.checkHealth();
        String message = "UP".equals(health.status())
                ? "VyapaarFlow backend and MySQL database are connected."
                : "VyapaarFlow backend is running, but database connection needs attention.";
        return ResponseEntity.ok(ApiResponse.ok(message, health));
    }
}
