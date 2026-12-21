# Java TCP and UDP Chat Application

Client-server chat application built with Java, Java Swing, TCP (`Socket` / `ServerSocket`), UDP (`DatagramSocket`), and PostgreSQL (JDBC).

See [docs/Java TCP and UDP Chat Application.md](docs/Java%20TCP%20and%20UDP%20Chat%20Application.md) for the full team technical specification.

## Project Structure

- `src/model/` – Shared data structures (`Client`, `ChatMessage`, `ProtocolMessage`)
- `src/common/` – Shared message types and parser (`MessageType`, `MessageParser`)
- `src/client/` – TCP/UDP client networking and Swing GUI (`client/gui/`)
- `src/server/` – TCP/UDP servers, client management, broadcaster, and Swing dashboard (`server/gui/`)
- `src/database/` – JDBC connection manager (`DatabaseConnection`, `DatabaseConfig`), BCrypt utility (`PasswordUtil`), and DAO classes (`UserDAO`, `MessageDAO`, `ConnectionLogDAO`)
- `lib/` – Required runtime JARs (`postgresql-42.7.3.jar`, `jbcrypt-0.4.jar`)
- `database/` – PostgreSQL schema (`schema.sql`)
- `docs/` – Technical specification, database architecture ([database.md](docs/database.md)), and server integration guide ([database-integration.md](docs/database-integration.md))

## Database Setup

1. Create a PostgreSQL database (for example, `chat_app`) and apply the schema:
   ```bash
   psql -h localhost -p 5432 -U postgres -d chat_app -f database/schema.sql
   ```
2. Copy `.env.example` to `.env` (or export environment variables `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`).

## Compile and Run Tests

**Windows (PowerShell):**
```powershell
javac -cp "lib/*" -d bin (Get-ChildItem -Recurse -Path src, test -Filter *.java | ForEach-Object { $_.FullName })
java -cp "bin;lib/*" test.TCPIntegrationTest
java -cp "bin;lib/*" test.DatabaseUnitTest
java -cp "bin;lib/*" test.DatabaseIntegrationTest   # requires running PostgreSQL + .env
```

**Linux / macOS:**
```bash
javac -cp "lib/*" -d bin $(find src test -name "*.java")
java -cp "bin:lib/*" test.TCPIntegrationTest
java -cp "bin:lib/*" test.DatabaseUnitTest
java -cp "bin:lib/*" test.DatabaseIntegrationTest   # requires running PostgreSQL + .env
```
