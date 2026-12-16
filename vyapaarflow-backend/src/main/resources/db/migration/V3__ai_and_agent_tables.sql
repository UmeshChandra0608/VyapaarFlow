-- Phase 8/9 Foundation: Generative AI Interactions & Controlled Agentic Automation Tables

CREATE TABLE IF NOT EXISTS ai_interaction (
    id BIGINT NOT NULL AUTO_INCREMENT,
    business_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    question TEXT NOT NULL,
    intent VARCHAR(60) NOT NULL,
    data_mode VARCHAR(30) NOT NULL,
    provider_used VARCHAR(40) NOT NULL,
    answer TEXT NOT NULL,
    recommended_actions TEXT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_ai_interaction_business_created (business_id, created_at),
    CONSTRAINT fk_ai_interaction_business FOREIGN KEY (business_id) REFERENCES business (id),
    CONSTRAINT fk_ai_interaction_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS agent_config (
    id BIGINT NOT NULL AUTO_INCREMENT,
    business_id BIGINT NOT NULL,
    agent_type VARCHAR(50) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    last_run_at TIMESTAMP NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_agent_config_business_type (business_id, agent_type),
    CONSTRAINT fk_agent_config_business FOREIGN KEY (business_id) REFERENCES business (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS agent_task (
    id BIGINT NOT NULL AUTO_INCREMENT,
    business_id BIGINT NOT NULL,
    agent_type VARCHAR(50) NOT NULL,
    dedup_key VARCHAR(140) NOT NULL,
    status VARCHAR(30) NOT NULL,
    requires_owner_approval BOOLEAN NOT NULL DEFAULT FALSE,
    title VARCHAR(180) NOT NULL,
    summary TEXT NOT NULL,
    recommended_action TEXT NULL,
    data_mode VARCHAR(30) NOT NULL DEFAULT 'DEMO_SAMPLE',
    retry_count INT NOT NULL DEFAULT 0,
    error_message VARCHAR(500) NULL,
    approved_by_user_id BIGINT NULL,
    approved_at TIMESTAMP NULL,
    executed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_agent_task_dedup (business_id, dedup_key),
    KEY idx_agent_task_business_executed (business_id, executed_at),
    CONSTRAINT fk_agent_task_business FOREIGN KEY (business_id) REFERENCES business (id),
    CONSTRAINT fk_agent_task_approved_by FOREIGN KEY (approved_by_user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
