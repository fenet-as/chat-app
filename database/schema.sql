-- =============================================================================
-- PostgreSQL Database Schema: Java TCP and UDP Chat Application
-- Author: Member 5 (Database & Authentication)
-- =============================================================================
-- Stores registered user accounts, persistent public chat messages, and
-- client connection/disconnection audit logs for both TCP and UDP services.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. Users Table
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS users (
    id            SERIAL PRIMARY KEY,
    username      VARCHAR(50)  NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_users_username_length
        CHECK (char_length(trim(username)) BETWEEN 3 AND 30),
    CONSTRAINT chk_users_password_hash_nonempty
        CHECK (char_length(password_hash) >= 50)
);

-- Enforce case-insensitive username uniqueness (e.g., "Alice" and "alice" conflict).
CREATE UNIQUE INDEX IF NOT EXISTS idx_users_username_lower
    ON users (LOWER(username));

-- -----------------------------------------------------------------------------
-- 2. Messages Table
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS messages (
    id         SERIAL PRIMARY KEY,
    sender_id  INTEGER   NOT NULL,
    content    TEXT      NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_messages_sender
        FOREIGN KEY (sender_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT chk_messages_content_nonempty
        CHECK (char_length(trim(content)) > 0)
);

-- Optimize chronological recent-history queries and sender joins.
CREATE INDEX IF NOT EXISTS idx_messages_created_at_id
    ON messages (created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_messages_sender_id
    ON messages (sender_id);

-- -----------------------------------------------------------------------------
-- 3. Connection Logs Table
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS connection_logs (
    id         SERIAL PRIMARY KEY,
    user_id    INTEGER     NOT NULL,
    ip_address VARCHAR(45) NOT NULL,
    port       INTEGER     NOT NULL,
    protocol   VARCHAR(10) NOT NULL DEFAULT 'UNKNOWN',
    event      VARCHAR(20) NOT NULL,
    created_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_connection_logs_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT chk_connection_logs_ip_nonempty
        CHECK (char_length(trim(ip_address)) > 0),
    CONSTRAINT chk_connection_logs_port_range
        CHECK (port BETWEEN 1 AND 65535),
    CONSTRAINT chk_connection_logs_protocol
        CHECK (protocol IN ('TCP', 'UDP', 'UNKNOWN')),
    CONSTRAINT chk_connection_logs_event
        CHECK (event IN ('CONNECT', 'DISCONNECT'))
);

-- Optimize user audit trails and chronological log inspection.
CREATE INDEX IF NOT EXISTS idx_connection_logs_user_id
    ON connection_logs (user_id);

CREATE INDEX IF NOT EXISTS idx_connection_logs_created_at
    ON connection_logs (created_at DESC, id DESC);
