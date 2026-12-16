package com.vyapaarflow.service;

import com.vyapaarflow.dto.HealthResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Verifies live backend and MySQL database connectivity.
 */
@Service
public class HealthService {

    private final JdbcTemplate jdbcTemplate;
    private final String applicationName;

    public HealthService(
            JdbcTemplate jdbcTemplate,
            @Value("${spring.application.name:VyapaarFlow}") String applicationName) {
        this.jdbcTemplate = jdbcTemplate;
        this.applicationName = applicationName;
    }

    public HealthResponse checkHealth() {
        String dbStatus = "DOWN";
        String dbName = "unavailable";
        String dbVersion = "unavailable";

        try {
            Integer ping = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            if (ping != null && ping == 1) {
                dbStatus = "UP";
                dbName = jdbcTemplate.queryForObject("SELECT DATABASE()", String.class);
                dbVersion = jdbcTemplate.queryForObject("SELECT VERSION()", String.class);
            }
        } catch (Exception ignored) {
            // Keep UP/DOWN status safe without leaking connection credentials.
        }

        String overallStatus = "UP".equals(dbStatus) ? "UP" : "DEGRADED";
        return new HealthResponse(
                applicationName,
                overallStatus,
                dbStatus,
                dbName,
                dbVersion,
                System.getProperty("java.version")
        );
    }
}
