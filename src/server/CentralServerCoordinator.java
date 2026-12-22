package server;

import common.MessageParser;
import database.ConnectionLogDAO;
import database.DuplicateUsernameException;
import database.MessageDAO;
import database.UserDAO;
import model.ChatMessage;
import model.Client;
import model.ProtocolMessage;

import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Central {@link ServerCoordinator} shared by both {@link TCPServer} and {@link UDPServer}.
 * Coordinates authentication, message persistence, connection auditing, online client
 * tracking ({@link ClientManager}), and cross-protocol broadcasting ({@link MessageBroadcaster}).
 */
public class CentralServerCoordinator implements ServerCoordinator {

    /**
     * Persistence seam allowing production PostgreSQL DAOs or an in-memory test store.
     */
    public interface StorageBackend {
        Client registerUser(String username, String password, String ip, int port, String protocol) throws SQLException;

        Client authenticateUser(String username, String password, String ip, int port, String protocol) throws SQLException;

        ChatMessage saveMessage(int senderId, String senderName, String content) throws SQLException;

        List<ChatMessage> getMessageHistory() throws SQLException;

        void saveConnectionLog(Client client, String event) throws SQLException;
    }

    private final ClientManager clientManager;
    private final MessageBroadcaster broadcaster;
    private final StorageBackend storage;
    private final Map<String, ClientConnection> activeConnections = new ConcurrentHashMap<>();

    private volatile Consumer<String> logListener;
    private volatile BiConsumer<String, Boolean> statusListener;

    public CentralServerCoordinator(
            ClientManager clientManager,
            MessageBroadcaster broadcaster,
            UserDAO userDAO,
            MessageDAO messageDAO,
            ConnectionLogDAO connectionLogDAO
    ) {
        this(clientManager, broadcaster, new PostgresStorageBackend(userDAO, messageDAO, connectionLogDAO));
    }

    public CentralServerCoordinator(
            ClientManager clientManager,
            MessageBroadcaster broadcaster,
            StorageBackend storage
    ) {
        this.clientManager = Objects.requireNonNull(clientManager, "ClientManager must not be null");
        this.broadcaster = Objects.requireNonNull(broadcaster, "MessageBroadcaster must not be null");
        this.storage = Objects.requireNonNull(storage, "StorageBackend must not be null");
    }

    public static CentralServerCoordinator createInMemory(ClientManager clientManager, MessageBroadcaster broadcaster) {
        return new CentralServerCoordinator(clientManager, broadcaster, new InMemoryStorageBackend());
    }

    public void setLogListener(Consumer<String> logListener) {
        this.logListener = logListener;
    }

    public void setStatusListener(BiConsumer<String, Boolean> statusListener) {
        this.statusListener = statusListener;
    }

    public int getActiveClientCount() {
        return activeConnections.size();
    }

    @Override
    public void handleMessage(ClientConnection connection, ProtocolMessage message) {
        if (connection == null || message == null || message.getType() == null) {
            return;
        }

        switch (message.getType()) {
            case REGISTER:
                handleRegister(connection, message);
                break;
            case LOGIN:
                handleLogin(connection, message);
                break;
            case CHAT:
                handleChat(connection, message);
                break;
            case HEARTBEAT:
                // UDPServer updates lastSeen on packet arrival; nothing extra to broadcast.
                break;
            case DISCONNECT:
                connection.close();
                break;
            default:
                onLog("Unhandled message type from " + describeClient(connection.getClientInfo()) + ": " + message.getType());
                break;
        }
    }

    private void handleRegister(ClientConnection connection, ProtocolMessage message) {
        List<String> fields = MessageParser.parseFields(message);
        if (fields.size() < 2) {
            connection.send(MessageParser.authFailure("Username and password are required."));
            return;
        }
        String username = fields.get(0);
        String password = fields.get(1);
        Client info = connection.getClientInfo();

        try {
            Client registered = storage.registerUser(
                    username, password, info.getIpAddress(), info.getPort(), info.getProtocol()
            );
            completeAuthentication(connection, registered, "registered and logged in");
        } catch (IllegalArgumentException | DuplicateUsernameException e) {
            connection.send(MessageParser.authFailure(e.getMessage()));
            onLog("Registration rejected (" + username + "): " + e.getMessage());
        } catch (SQLException e) {
            onLog("Database error during registration: " + e.getMessage());
            connection.send(MessageParser.authFailure("Server database error during registration."));
        }
    }

    private void handleLogin(ClientConnection connection, ProtocolMessage message) {
        List<String> fields = MessageParser.parseFields(message);
        if (fields.size() < 2) {
            connection.send(MessageParser.authFailure("Username and password are required."));
            return;
        }
        String username = fields.get(0);
        String password = fields.get(1);
        Client info = connection.getClientInfo();

        try {
            Client authenticated = storage.authenticateUser(
                    username, password, info.getIpAddress(), info.getPort(), info.getProtocol()
            );
            if (authenticated == null) {
                connection.send(MessageParser.authFailure("Invalid username or password."));
                onLog("Login failed for username: " + username);
                return;
            }
            completeAuthentication(connection, authenticated, "logged in");
        } catch (SQLException e) {
            onLog("Database error during login: " + e.getMessage());
            connection.send(MessageParser.authFailure("Server database error during login."));
        }
    }

    private void completeAuthentication(ClientConnection connection, Client authenticated, String actionLabel) {
        String key = normalizeKey(authenticated.getUsername());
        ClientConnection existing = activeConnections.putIfAbsent(key, connection);
        if (existing != null && existing != connection) {
            connection.send(MessageParser.authFailure("User is already logged in."));
            onLog("Duplicate login rejected for: " + authenticated.getUsername());
            return;
        }

        Client info = connection.getClientInfo();
        info.setUserId(authenticated.getUserId());
        info.setUsername(authenticated.getUsername());

        clientManager.addClient(info);
        try {
            storage.saveConnectionLog(info, ConnectionLogDAO.EVENT_CONNECT);
        } catch (SQLException e) {
            onLog("Failed to log CONNECT for " + info.getUsername() + ": " + e.getMessage());
        }

        connection.send(MessageParser.authSuccess(authenticated.getUserId(), authenticated.getUsername()));
        onLog(info.getProtocol() + " user " + info.getUsername() + " " + actionLabel
                + " from " + info.getIpAddress() + ":" + info.getPort());

        sendHistory(connection);
        broadcaster.broadcastUserList();
        broadcaster.broadcastToAll(
                MessageParser.system(info.getUsername() + " joined the chat (" + info.getProtocol() + ").")
        );
    }

    private void handleChat(ClientConnection connection, ProtocolMessage message) {
        Client sender = connection.getClientInfo();
        String username = sender.getUsername();
        if (username == null || username.isEmpty()
                || activeConnections.get(normalizeKey(username)) != connection) {
            connection.send(MessageParser.system("Please log in before sending chat messages."));
            return;
        }

        if (activeConnections.size() < 2) {
            connection.send(MessageParser.system("Cannot send message: no other clients are connected."));
            return;
        }

        List<String> fields = MessageParser.parseFields(message);
        String content;
        if (fields.size() >= 4) {
            content = fields.get(3);
        } else if (fields.size() == 1) {
            content = fields.get(0);
        } else {
            connection.send(MessageParser.system("Invalid CHAT payload."));
            return;
        }

        if (content == null || content.trim().isEmpty()) {
            return;
        }

        try {
            ChatMessage saved = storage.saveMessage(sender.getUserId(), username, content);
            long ts = (saved.getTimestamp() != null) ? saved.getTimestamp().getTime() : System.currentTimeMillis();
            ProtocolMessage outbound = MessageParser.chat(
                    saved.getSenderId(), saved.getSenderName(), ts, saved.getContent()
            );
            broadcaster.broadcastToAll(outbound);
        } catch (SQLException e) {
            onLog("Failed to persist chat message from " + username + ": " + e.getMessage());
            connection.send(MessageParser.system("Server failed to save your message."));
        }
    }

    @Override
    public void handleDisconnect(ClientConnection connection, String reason) {
        if (connection == null) {
            return;
        }
        Client info = connection.getClientInfo();
        String username = info.getUsername();
        boolean removedAuthenticated = false;

        if (username != null && !username.isEmpty()) {
            removedAuthenticated = activeConnections.remove(normalizeKey(username), connection);
        }

        onLog(info.getProtocol() + " client disconnected (" + describeClient(info) + "): " + reason);

        if (removedAuthenticated) {
            clientManager.removeClient(info);
            if (info.getUserId() > 0) {
                try {
                    storage.saveConnectionLog(info, ConnectionLogDAO.EVENT_DISCONNECT);
                } catch (SQLException e) {
                    onLog("Failed to log DISCONNECT for " + username + ": " + e.getMessage());
                }
            }
            broadcaster.broadcastUserList();
            broadcaster.broadcastToAll(MessageParser.system(username + " left the chat."));
        }
    }

    @Override
    public void onServerStatusChanged(String protocol, boolean running) {
        BiConsumer<String, Boolean> listener = this.statusListener;
        if (listener != null) {
            listener.accept(protocol, running);
        }
        onLog(protocol + " server status: " + (running ? "RUNNING" : "STOPPED"));
    }

    @Override
    public void onLog(String message) {
        Consumer<String> listener = this.logListener;
        if (listener != null) {
            listener.accept(message);
        } else {
            System.out.println("[SERVER] " + message);
        }
    }

    private void sendHistory(ClientConnection connection) {
        try {
            List<ChatMessage> history = storage.getMessageHistory();
            for (ChatMessage msg : history) {
                connection.send(MessageParser.history(msg));
            }
        } catch (SQLException e) {
            onLog("Failed to load message history for " + connection.getClientInfo().getUsername() + ": " + e.getMessage());
        }
    }

    private static String normalizeKey(String username) {
        return username.trim().toLowerCase(Locale.ROOT);
    }

    private static String describeClient(Client info) {
        String endpoint = info.getIpAddress() + ":" + info.getPort();
        if (info.getUsername() != null && !info.getUsername().isEmpty()) {
            return info.getUsername() + " @ " + endpoint;
        }
        return endpoint;
    }

    private static final class PostgresStorageBackend implements StorageBackend {
        private final UserDAO userDAO;
        private final MessageDAO messageDAO;
        private final ConnectionLogDAO connectionLogDAO;

        PostgresStorageBackend(UserDAO userDAO, MessageDAO messageDAO, ConnectionLogDAO connectionLogDAO) {
            this.userDAO = Objects.requireNonNull(userDAO, "UserDAO must not be null");
            this.messageDAO = Objects.requireNonNull(messageDAO, "MessageDAO must not be null");
            this.connectionLogDAO = Objects.requireNonNull(connectionLogDAO, "ConnectionLogDAO must not be null");
        }

        @Override
        public Client registerUser(String username, String password, String ip, int port, String protocol) throws SQLException {
            return userDAO.registerUser(username, password, ip, port, protocol);
        }

        @Override
        public Client authenticateUser(String username, String password, String ip, int port, String protocol) throws SQLException {
            return userDAO.authenticateUser(username, password, ip, port, protocol);
        }

        @Override
        public ChatMessage saveMessage(int senderId, String senderName, String content) throws SQLException {
            return messageDAO.saveMessage(senderId, content);
        }

        @Override
        public List<ChatMessage> getMessageHistory() throws SQLException {
            return messageDAO.getMessageHistory();
        }

        @Override
        public void saveConnectionLog(Client client, String event) throws SQLException {
            connectionLogDAO.saveConnectionLog(client, event);
        }
    }

    private static final class InMemoryStorageBackend implements StorageBackend {
        private static final int MAX_HISTORY = 50;

        private static final class UserRecord {
            final int id;
            final String username;
            final String password;

            UserRecord(int id, String username, String password) {
                this.id = id;
                this.username = username;
                this.password = password;
            }
        }

        private final AtomicInteger nextUserId = new AtomicInteger(1);
        private final AtomicInteger nextMessageId = new AtomicInteger(1);
        private final Map<String, UserRecord> users = new ConcurrentHashMap<>();
        private final List<ChatMessage> history = Collections.synchronizedList(new ArrayList<>());

        @Override
        public Client registerUser(String username, String password, String ip, int port, String protocol) throws SQLException {
            String clean = UserDAO.validateUsername(username);
            if (password == null || password.trim().length() < 4) {
                throw new IllegalArgumentException("Password must be at least 4 characters.");
            }
            String key = clean.toLowerCase(Locale.ROOT);
            UserRecord record = new UserRecord(nextUserId.getAndIncrement(), clean, password);
            if (users.putIfAbsent(key, record) != null) {
                throw new DuplicateUsernameException("Username '" + clean + "' is already taken.");
            }
            return new Client(record.id, record.username, ip, port, protocol);
        }

        @Override
        public Client authenticateUser(String username, String password, String ip, int port, String protocol) {
            if (username == null || username.trim().isEmpty() || password == null || password.isEmpty()) {
                return null;
            }
            UserRecord record = users.get(username.trim().toLowerCase(Locale.ROOT));
            if (record == null || !record.password.equals(password)) {
                return null;
            }
            return new Client(record.id, record.username, ip, port, protocol);
        }

        @Override
        public ChatMessage saveMessage(int senderId, String senderName, String content) {
            ChatMessage msg = new ChatMessage(
                    nextMessageId.getAndIncrement(),
                    senderId,
                    senderName,
                    content,
                    new Timestamp(System.currentTimeMillis())
            );
            synchronized (history) {
                history.add(msg);
                if (history.size() > MAX_HISTORY) {
                    history.remove(0);
                }
            }
            return msg;
        }

        @Override
        public List<ChatMessage> getMessageHistory() {
            synchronized (history) {
                return new ArrayList<>(history);
            }
        }

        @Override
        public void saveConnectionLog(Client client, String event) {
            // No-op in memory mode
        }
    }
}
