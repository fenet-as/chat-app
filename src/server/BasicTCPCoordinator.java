package server;

import common.MessageParser;
import common.MessageType;
import model.ChatMessage;
import model.Client;
import model.ProtocolMessage;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Standalone in-memory {@link ServerCoordinator} for TCP routing, authentication,
 * broadcasting, and disconnect handling before Member 4/5 integration.
 */
public class BasicTCPCoordinator implements ServerCoordinator {
    private static final int MAX_HISTORY = 50;

    private static final class UserRecord {
        final int userId;
        final String username;
        final String password;

        UserRecord(int userId, String username, String password) {
            this.userId = userId;
            this.username = username;
            this.password = password;
        }
    }

    private final AtomicInteger nextUserId = new AtomicInteger(1);
    private final AtomicInteger nextMessageId = new AtomicInteger(1);
    private final Map<String, UserRecord> usersByKey = new ConcurrentHashMap<>();
    private final Map<String, ClientConnection> activeClients = new ConcurrentHashMap<>();
    private final List<ChatMessage> history = Collections.synchronizedList(new ArrayList<>());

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
                // TCP maintains connection state natively; ignore heartbeats safely.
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

        String username = fields.get(0).trim();
        String password = fields.get(1);
        if (username.isEmpty() || password.isEmpty()) {
            connection.send(MessageParser.authFailure("Username and password must not be empty."));
            return;
        }

        String key = normalizeKey(username);
        UserRecord newUser = new UserRecord(nextUserId.getAndIncrement(), username, password);
        if (usersByKey.putIfAbsent(key, newUser) != null) {
            connection.send(MessageParser.authFailure("Username already exists."));
            onLog("Registration failed (duplicate username): " + username);
            return;
        }

        completeAuthentication(connection, newUser, "registered and logged in");
    }

    private void handleLogin(ClientConnection connection, ProtocolMessage message) {
        List<String> fields = MessageParser.parseFields(message);
        if (fields.size() < 2) {
            connection.send(MessageParser.authFailure("Username and password are required."));
            return;
        }

        String username = fields.get(0).trim();
        String password = fields.get(1);
        String key = normalizeKey(username);

        UserRecord user = usersByKey.get(key);
        if (user == null || !user.password.equals(password)) {
            connection.send(MessageParser.authFailure("Invalid username or password."));
            onLog("Login failed for username: " + username);
            return;
        }

        completeAuthentication(connection, user, "logged in");
    }

    private void completeAuthentication(ClientConnection connection, UserRecord user, String actionLabel) {
        String key = normalizeKey(user.username);
        ClientConnection existing = activeClients.putIfAbsent(key, connection);
        if (existing != null && existing != connection) {
            connection.send(MessageParser.authFailure("User is already logged in."));
            onLog("Duplicate login rejected for: " + user.username);
            return;
        }

        Client info = connection.getClientInfo();
        info.setUserId(user.userId);
        info.setUsername(user.username);

        connection.send(MessageParser.authSuccess(user.userId, user.username));
        onLog("User " + user.username + " " + actionLabel + " from " + info.getIpAddress() + ":" + info.getPort());

        sendHistory(connection);
        broadcastUserList();
        broadcast(MessageParser.system(user.username + " joined the chat."));
    }

    private void handleChat(ClientConnection connection, ProtocolMessage message) {
        Client sender = connection.getClientInfo();
        String username = sender.getUsername();
        if (username == null || username.isEmpty() || !activeClients.containsValue(connection)) {
            connection.send(MessageParser.system("Please log in before sending chat messages."));
            return;
        }

        if (activeClients.size() < 2) {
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

        long now = System.currentTimeMillis();
        ChatMessage saved = new ChatMessage(
                nextMessageId.getAndIncrement(),
                sender.getUserId(),
                username,
                content,
                new Timestamp(now)
        );
        appendHistory(saved);

        ProtocolMessage outbound = MessageParser.chat(sender.getUserId(), username, now, content);
        broadcast(outbound);
        onLog("CHAT from " + username + ": " + content);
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
            removedAuthenticated = activeClients.remove(normalizeKey(username), connection);
        }

        onLog(info.getProtocol() + " client disconnected (" + describeClient(info) + "): " + reason);

        if (removedAuthenticated) {
            broadcastUserList();
            broadcast(MessageParser.system(username + " left the chat."));
        }
    }

    @Override
    public void onServerStatusChanged(String protocol, boolean running) {
        onLog(protocol + " server status: " + (running ? "RUNNING" : "STOPPED"));
    }

    @Override
    public void onLog(String message) {
        System.out.println("[SERVER] " + message);
    }

    public int getActiveClientCount() {
        return activeClients.size();
    }

    private void sendHistory(ClientConnection connection) {
        List<ChatMessage> snapshot;
        synchronized (history) {
            snapshot = new ArrayList<>(history);
        }
        for (ChatMessage msg : snapshot) {
            connection.send(MessageParser.history(msg));
        }
    }

    private void appendHistory(ChatMessage message) {
        synchronized (history) {
            history.add(message);
            if (history.size() > MAX_HISTORY) {
                history.remove(0);
            }
        }
    }

    private void broadcastUserList() {
        List<String> names = new ArrayList<>();
        for (ClientConnection conn : activeClients.values()) {
            if (conn.isActive() && conn.getClientInfo().getUsername() != null) {
                names.add(conn.getClientInfo().getUsername());
            }
        }
        Collections.sort(names);
        broadcast(MessageParser.userList(names));
    }

    private void broadcast(ProtocolMessage message) {
        for (ClientConnection conn : activeClients.values()) {
            if (conn.isActive()) {
                conn.send(message);
            }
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
}
