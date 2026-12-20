# Database Architecture and Setup

This document describes the PostgreSQL database design, setup instructions, and schema rules for the **Java TCP and UDP Chat Application** (Member 5: Database & Authentication).

## 1. Architectural Rule

- **Only the central server communicates directly with PostgreSQL.**
- Clients (`TCPClient` / `UDPClient`) never connect to PostgreSQL; they send `REGISTER`, `LOGIN`, `CHAT`, and `DISCONNECT` protocol messages to the server.
- Both TCP and UDP services share the same database, user accounts, message history, and connection logs.

---

## 2. Entity-Relationship Overview

```
+-----------------------+       1 : N       +-----------------------+
|         users         |------------------>|       messages        |
+-----------------------+                   +-----------------------+
| PK id (SERIAL)        |                   | PK id (SERIAL)        |
|    username (UNIQUE)  |                   | FK sender_id          |
|    password_hash      |                   |    content (TEXT)     |
|    created_at         |                   |    created_at         |
+-----------------------+                   +-----------------------+
          |
          | 1 : N
          v
+-----------------------+
|    connection_logs    |
+-----------------------+
| PK id (SERIAL)        |
| FK user_id            |
|    ip_address         |
|    port               |
|    protocol           |
|    event              |
|    created_at         |
+-----------------------+
```

---

## 3. Tables, Constraints, and Indexes

### 3.1 `users`
Stores registered accounts shared across TCP and UDP clients.

| Column | Type | Constraints | Purpose |
| --- | --- | --- | --- |
| `id` | `SERIAL` | `PRIMARY KEY` | Unique database user ID (`Client.userId`) |
| `username` | `VARCHAR(50)` | `NOT NULL`, `UNIQUE`, `CHECK (char_length(trim(username)) BETWEEN 3 AND 30)` | Display name used in chat and authentication |
| `password_hash` | `VARCHAR(100)` | `NOT NULL`, `CHECK (char_length(password_hash) >= 50)` | BCrypt password hash (never plain text) |
| `created_at` | `TIMESTAMP` | `NOT NULL`, `DEFAULT CURRENT_TIMESTAMP` | Registration timestamp |

**Indexes:**
- `idx_users_username_lower` (`UNIQUE` on `LOWER(username)`): prevents duplicate accounts that differ only by letter case (e.g., `Alice` vs `alice`).

### 3.2 `messages`
Stores all public chat messages sent from either TCP or UDP clients.

| Column | Type | Constraints | Purpose |
| --- | --- | --- | --- |
| `id` | `SERIAL` | `PRIMARY KEY` | Unique message ID (`ChatMessage.messageId`) |
| `sender_id` | `INTEGER` | `NOT NULL`, `FOREIGN KEY REFERENCES users(id) ON DELETE CASCADE` | References the sender account |
| `content` | `TEXT` | `NOT NULL`, `CHECK (char_length(trim(content)) > 0)` | Message text body |
| `created_at` | `TIMESTAMP` | `NOT NULL`, `DEFAULT CURRENT_TIMESTAMP` | Server persistence timestamp |

**Indexes:**
- `idx_messages_created_at_id` (`created_at DESC, id DESC`): supports fast retrieval of the most recent N messages.
- `idx_messages_sender_id` (`sender_id`): speeds up foreign-key joins with `users`.

### 3.3 `connection_logs`
Records client connection and disconnection audit events across TCP and UDP.

| Column | Type | Constraints | Purpose |
| --- | --- | --- | --- |
| `id` | `SERIAL` | `PRIMARY KEY` | Unique log entry ID |
| `user_id` | `INTEGER` | `NOT NULL`, `FOREIGN KEY REFERENCES users(id) ON DELETE CASCADE` | Authenticated user associated with the event |
| `ip_address` | `VARCHAR(45)` | `NOT NULL`, `CHECK (char_length(trim(ip_address)) > 0)` | Client IPv4 or IPv6 address |
| `port` | `INTEGER` | `NOT NULL`, `CHECK (port BETWEEN 1 AND 65535)` | Client remote port |
| `protocol` | `VARCHAR(10)` | `NOT NULL`, `DEFAULT 'UNKNOWN'`, `CHECK (protocol IN ('TCP', 'UDP', 'UNKNOWN'))` | Transport protocol (`TCP` or `UDP`) |
| `event` | `VARCHAR(20)` | `NOT NULL`, `CHECK (event IN ('CONNECT', 'DISCONNECT'))` | Lifecycle event type |
| `created_at` | `TIMESTAMP` | `NOT NULL`, `DEFAULT CURRENT_TIMESTAMP` | Event timestamp |

**Indexes:**
- `idx_connection_logs_user_id` (`user_id`): speeds up per-user audit history queries.
- `idx_connection_logs_created_at` (`created_at DESC, id DESC`): speeds up recent log inspection.

---

## 4. PostgreSQL Setup Instructions

1. Ensure PostgreSQL (14+ / 17 recommended) is installed and running on port `5432`.
2. Create the database (for example, `chat_app`):
   ```sql
   CREATE DATABASE chat_app;
   ```
3. Apply [schema.sql](../database/schema.sql) to the database:
   ```bash
   psql -h localhost -p 5432 -U postgres -d chat_app -f database/schema.sql
   ```
4. Verify the tables exist in `psql`:
   ```sql
   \dt
   ```
   You should see `users`, `messages`, and `connection_logs`.

---

## 5. JDBC Configuration (`DatabaseConfig` & `DatabaseConnection`)

### 5.1 Required Dependency
- PostgreSQL JDBC Driver: `lib/postgresql-42.7.3.jar`

### 5.2 Environment Configuration
Copy `.env.example` to `.env` in the repository root (`.env` is gitignored) or set OS environment variables:

| Variable | Default | Description |
| --- | --- | --- |
| `DB_HOST` | `localhost` | PostgreSQL server hostname or IP |
| `DB_PORT` | `5432` | PostgreSQL server port |
| `DB_NAME` | `chat_app` | Target database name |
| `DB_USER` | `postgres` | PostgreSQL login username |
| `DB_PASSWORD` | *(required)* | PostgreSQL password (no default; never hardcoded) |
| `DB_URL` | *(optional)* | Full JDBC URL override (`jdbc:postgresql://...`) |

OS environment variables take precedence over `.env`. If `DB_PASSWORD` is missing from both, `DatabaseConnection.getConnection()` throws a descriptive `SQLException`.

### 5.3 Connection Lifecycle & Error Handling
- `DatabaseConnection` verifies `org.postgresql.Driver` on class load.
- Each DAO operation obtains a short-lived `Connection` via `openConnection()` and closes it automatically with try-with-resources.
- Connection and login timeouts default to 5 seconds so unreachable hosts fail fast instead of blocking server threads.

