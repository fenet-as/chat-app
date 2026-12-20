# Team Integration Guide: Database & Authentication

This guide explains how the central server coordination layer (Member 4) and networking services (Members 1 & 2) integrate with the PostgreSQL DAO layer (Member 5).

## 1. Key Integration Rules

1. **Server-Only Database Access:** Only server-side classes (`ServerCoordinator` / `ClientManager`) instantiate and call the DAOs in `src/database/`. `TCPClient`, `UDPClient`, and Swing client frames never access PostgreSQL.
2. **Shared Across TCP and UDP:** Instantiate one `UserDAO`, one `MessageDAO`, and one `ConnectionLogDAO` in the central coordinator so both `TCPServer` and `UDPServer` share the same accounts, message history, and connection logs.
3. **Thread Safety:** All DAOs are stateless apart from `DatabaseConnection`. Each method opens and closes its own JDBC `Connection` via try-with-resources, so concurrent calls from `TCPClientHandler` threads and `UDPServer`'s receiver loop are thread-safe.

---

## 2. Public DAO API Reference

### `database.DatabaseConnection`
- `DatabaseConnection()` — reads settings from OS environment variables or `.env`
- `DatabaseConnection(DatabaseConfig config)` — binds an explicit configuration
- `static Connection getConnection() throws SQLException`
- `boolean testConnection() throws SQLException`

### `database.UserDAO`
- `Client registerUser(String username, String password) throws SQLException`
  - Throws `IllegalArgumentException` on invalid username/password.
  - Throws `DuplicateUsernameException` (subclass of `SQLException`) if username already exists (case-insensitive).
  - Returns `model.Client` with `userId` and canonical `username` populated.
- `Client registerUser(String username, String password, String ipAddress, int port, String protocol) throws SQLException`
- `Client authenticateUser(String username, String password) throws SQLException`
  - Returns `model.Client` if credentials are valid, or `null` if empty/unknown/wrong password.
- `Client authenticateUser(String username, String password, String ipAddress, int port, String protocol) throws SQLException`
- `boolean usernameExists(String username) throws SQLException`
- `int findUserId(String username) throws SQLException`

### `database.MessageDAO`
- `ChatMessage saveMessage(int senderId, String content) throws SQLException`
- `ChatMessage saveMessage(ChatMessage message) throws SQLException`
- `List<ChatMessage> getMessageHistory() throws SQLException` (latest 50 messages, chronological order)
- `List<ChatMessage> getMessageHistory(int limit) throws SQLException` (latest `limit` messages, chronological order)
- `int getMessageCount() throws SQLException`

### `database.ConnectionLogDAO`
- `int saveConnectionLog(Client client, String event) throws SQLException`
- `int saveConnectionLog(int userId, String ipAddress, int port, String protocol, String event) throws SQLException`
- `int saveConnectionLog(int userId, String ipAddress, int port, String event) throws SQLException`
- `List<ConnectionLogEntry> getRecentLogs(int limit) throws SQLException`
- `List<ConnectionLogEntry> getLogsForUser(int userId, int limit) throws SQLException`
- Constants: `ConnectionLogDAO.EVENT_CONNECT`, `ConnectionLogDAO.EVENT_DISCONNECT`, `ConnectionLogDAO.PROTOCOL_TCP`, `ConnectionLogDAO.PROTOCOL_UDP`

---

## 3. Example `ServerCoordinator` Integration

```java
// Inside Member 4's central ServerCoordinator implementation:
private final UserDAO userDAO = new UserDAO();
private final MessageDAO messageDAO = new MessageDAO();
private final ConnectionLogDAO connectionLogDAO = new ConnectionLogDAO();
```

### Handling `REGISTER`
```java
try {
    Client info = connection.getClientInfo();
    Client registered = userDAO.registerUser(
            username, password, info.getIpAddress(), info.getPort(), info.getProtocol()
    );
    info.setUserId(registered.getUserId());
    info.setUsername(registered.getUsername());

    connection.send(MessageParser.authSuccess(registered.getUserId(), registered.getUsername()));
    connectionLogDAO.saveConnectionLog(info, ConnectionLogDAO.EVENT_CONNECT);

    for (ChatMessage msg : messageDAO.getMessageHistory()) {
        connection.send(MessageParser.history(msg));
    }
} catch (IllegalArgumentException | DuplicateUsernameException e) {
    connection.send(MessageParser.authFailure(e.getMessage()));
} catch (SQLException e) {
    onLog("Database error during registration: " + e.getMessage());
    connection.send(MessageParser.authFailure("Server database error during registration."));
}
```

### Handling `LOGIN`
```java
try {
    Client info = connection.getClientInfo();
    Client authenticated = userDAO.authenticateUser(
            username, password, info.getIpAddress(), info.getPort(), info.getProtocol()
    );
    if (authenticated == null) {
        connection.send(MessageParser.authFailure("Invalid username or password."));
        return;
    }
    info.setUserId(authenticated.getUserId());
    info.setUsername(authenticated.getUsername());

    connection.send(MessageParser.authSuccess(authenticated.getUserId(), authenticated.getUsername()));
    connectionLogDAO.saveConnectionLog(info, ConnectionLogDAO.EVENT_CONNECT);

    for (ChatMessage msg : messageDAO.getMessageHistory()) {
        connection.send(MessageParser.history(msg));
    }
} catch (SQLException e) {
    onLog("Database error during login: " + e.getMessage());
    connection.send(MessageParser.authFailure("Server database error during login."));
}
```

### Handling `CHAT`
```java
try {
    ChatMessage saved = messageDAO.saveMessage(sender.getUserId(), content);
    long ts = saved.getTimestamp().getTime();
    ProtocolMessage outbound = MessageParser.chat(
            saved.getSenderId(), saved.getSenderName(), ts, saved.getContent()
    );
    broadcast(outbound);
} catch (SQLException e) {
    onLog("Failed to persist chat message: " + e.getMessage());
}
```

### Handling `handleDisconnect`
```java
Client info = connection.getClientInfo();
if (info.getUserId() > 0) {
    try {
        connectionLogDAO.saveConnectionLog(info, ConnectionLogDAO.EVENT_DISCONNECT);
    } catch (SQLException e) {
        onLog("Failed to log disconnect for " + info.getUsername() + ": " + e.getMessage());
    }
}
```
