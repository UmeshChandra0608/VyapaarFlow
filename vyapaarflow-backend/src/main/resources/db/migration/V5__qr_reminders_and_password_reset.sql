-- Phase 10: Owner Payment QR, Customer Reminder Tracking, Token Versioning & Password Reset

ALTER TABLE business_settings
    ADD COLUMN payment_display_name VARCHAR(120) NULL,
    ADD COLUMN payment_qr_data MEDIUMTEXT NULL,
    ADD COLUMN payment_qr_mime_type VARCHAR(60) NULL,
    ADD COLUMN payment_qr_updated_at TIMESTAMP NULL;

ALTER TABLE users
    ADD COLUMN token_version INT NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS customer_reminder (
    id BIGINT NOT NULL AUTO_INCREMENT,
    business_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    sale_id BIGINT NULL,
    agent_task_id BIGINT NULL,
    invoice_number VARCHAR(60) NULL,
    due_date DATE NULL,
    outstanding_amount DECIMAL(14,2) NOT NULL,
    message_text TEXT NOT NULL,
    qr_included BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(30) NOT NULL,
    delivery_channel VARCHAR(30) NOT NULL DEFAULT 'NONE',
    dedup_key VARCHAR(140) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    approved_at TIMESTAMP NULL,
    shared_at TIMESTAMP NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_customer_reminder_dedup (business_id, dedup_key),
    KEY idx_customer_reminder_biz_status (business_id, status, created_at),
    CONSTRAINT fk_cust_rem_business FOREIGN KEY (business_id) REFERENCES business (id),
    CONSTRAINT fk_cust_rem_customer FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT fk_cust_rem_sale FOREIGN KEY (sale_id) REFERENCES sale (id),
    CONSTRAINT fk_cust_rem_task FOREIGN KEY (agent_task_id) REFERENCES agent_task (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS password_reset_token (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    used_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_password_reset_token_hash (token_hash),
    KEY idx_password_reset_user (user_id, expires_at),
    CONSTRAINT fk_password_reset_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
