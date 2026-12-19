package server;

import common.MessageParser;
import common.MessageType;
import model.Client;
import model.ProtocolMessage;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Handles a single connected TCP client on its own dedicated thread.
 */
public class TCPClientHandler implements Runnable, ClientConnection {
    private final Socket socket;
    private final TCPServer server;
    private final ServerCoordinator coordinator;
    private final Client clientInfo;
    private final Object writeLock = new Object();
    private final AtomicBoolean active = new AtomicBoolean(true);
    private final AtomicBoolean disconnectNotified = new AtomicBoolean(false);

    private BufferedReader reader;
    private BufferedWriter writer;

    public TCPClientHandler(Socket socket, TCPServer server, ServerCoordinator coordinator) throws IOException {
        this.socket = socket;
        this.server = server;
        this.coordinator = coordinator;
        this.clientInfo = new Client(
                0,
                null,
                socket.getInetAddress().getHostAddress(),
                socket.getPort(),
                "TCP"
        );
        this.reader = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)
        );
        this.writer = new BufferedWriter(
                new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8)
        );
    }

    @Override
    public Client getClientInfo() {
        return clientInfo;
    }

    @Override
    public void send(ProtocolMessage message) {
        if (message == null || !isActive()) {
            return;
        }
        String wire = MessageParser.serialize(message);
        synchronized (writeLock) {
            if (!isActive()) {
                return;
            }
            try {
                writer.write(wire);
                writer.write('\n');
                writer.flush();
            } catch (IOException e) {
                if (isActive()) {
                    coordinator.onLog("TCP send failed for " + describeEndpoint() + ": " + e.getMessage());
                }
                close();
            }
        }
    }

    @Override
    public boolean isActive() {
        return active.get() && !socket.isClosed();
    }

    @Override
    public void close() {
        if (!active.compareAndSet(true, false)) {
            return;
        }
        closeQuietly();
    }

    @Override
    public void run() {
        String disconnectReason = "Connection closed";
        coordinator.onLog("TCP socket connected: " + describeEndpoint());

        try {
            String line;
            while (active.get() && (line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) {
                    continue;
                }
                ProtocolMessage message;
                try {
                    message = MessageParser.parse(line);
                } catch (IllegalArgumentException e) {
                    coordinator.onLog("Malformed TCP message from " + describeEndpoint() + ": " + e.getMessage());
                    send(MessageParser.system("Invalid message format: " + e.getMessage()));
                    continue;
                }

                if (message.getType() == MessageType.DISCONNECT) {
                    disconnectReason = "Client requested disconnect";
                    break;
                }
                coordinator.handleMessage(this, message);
            }
        } catch (IOException e) {
            if (active.get()) {
                disconnectReason = "Connection lost: " + e.getMessage();
            } else {
                disconnectReason = "Server closed connection";
            }
        } finally {
            active.set(false);
            server.removeHandler(this);
            closeQuietly();
            if (disconnectNotified.compareAndSet(false, true)) {
                coordinator.handleDisconnect(this, disconnectReason);
            }
        }
    }

    private void closeQuietly() {
        try {
            if (!socket.isClosed()) {
                socket.close();
            }
        } catch (IOException ignored) {
        }
    }

    private String describeEndpoint() {
        String name = clientInfo.getUsername();
        String addr = clientInfo.getIpAddress() + ":" + clientInfo.getPort();
        return (name != null && !name.isEmpty()) ? (name + " (" + addr + ")") : addr;
    }
}
