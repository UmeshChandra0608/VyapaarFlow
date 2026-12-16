package com.vyapaarflow.dto;

/**
 * Health status snapshot returned by /api/health.
 */
public record HealthResponse(
        String application,
        String status,
        String databaseStatus,
        String databaseName,
        String databaseVersion,
        String javaVersion
) {
}
