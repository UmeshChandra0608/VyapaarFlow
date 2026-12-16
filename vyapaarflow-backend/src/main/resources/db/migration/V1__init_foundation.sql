-- Phase 1 Foundation Migration for VyapaarFlow
-- Verifies Flyway migration execution on vyapaarflow_db (MySQL 8.0 InnoDB)

CREATE TABLE IF NOT EXISTS app_metadata (
    id BIGINT NOT NULL AUTO_INCREMENT,
    application_name VARCHAR(100) NOT NULL,
    phase_code VARCHAR(30) NOT NULL,
    initialized_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_app_metadata_phase (phase_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO app_metadata (application_name, phase_code)
VALUES ('VyapaarFlow', 'PHASE_1_FOUNDATION')
ON DUPLICATE KEY UPDATE application_name = VALUES(application_name);
