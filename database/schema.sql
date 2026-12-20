-- =============================================================================
-- PostgreSQL Database Schema: Java TCP and UDP Chat Application
-- Author: Member 5 (Database & Authentication)
-- =============================================================================
-- Stores registered user accounts, persistent public chat messages, and
-- client connection/disconnection audit logs for both TCP and UDP services.
-- =============================================================================

CREATE TABLE IF NOT EXISTS users (
    id            SERIAL PRIMARY KEY,
    username      VARCHAR(50)  NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS messages (
    id         SERIAL PRIMARY KEY,
    sender_id  INTEGER   NOT NULL,
    content    TEXT      NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_messages_sender
        FOREIGN KEY (sender_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS connection_logs (
    id         SERIAL PRIMARY KEY,
    user_id    INTEGER     NOT NULL,
    ip_address VARCHAR(45) NOT NULL,
    port       INTEGER     NOT NULL,
    protocol   VARCHAR(10) NOT NULL DEFAULT 'UNKNOWN',
    event      VARCHAR(20) NOT NULL,
    created_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_connection_logs_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);
