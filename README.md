# Java TCP and UDP Chat Application

Client-server chat application built with Java, Java Swing, TCP (`Socket` / `ServerSocket`), UDP (`DatagramSocket`), and PostgreSQL (JDBC).

See [docs/Java TCP and UDP Chat Application.md](docs/Java%20TCP%20and%20UDP%20Chat%20Application.md) for the full team technical specification.

## Project Structure

- `src/model/` – Shared data structures (`Client`, `ChatMessage`, `ProtocolMessage`)
- `src/common/` – Shared message types and parser (`MessageType`, `MessageParser`)
- `src/client/` – TCP/UDP client networking and Swing GUI (`client/gui/`)
- `src/server/` – TCP/UDP servers, client management, broadcaster, and Swing dashboard (`server/gui/`)
- `src/database/` – JDBC connection and DAO classes
- `database/` – PostgreSQL schema (`schema.sql`)
- `docs/` – Technical specification and architecture documentation
