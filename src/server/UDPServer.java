
package server;

import common.MessageParser;
import common.MessageType;
import model.Client;
import model.ProtocolMessage;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * UDP server supporting multiple clients through one DatagramSocket.
 */
public class UDPServer {
    public static final int DEFAULT_PORT = 5001;

    private static final int BUFFER_SIZE = 65507;
    private static final long DEFAULT_TIMEOUT_MS = 30000;

    private final int configuredPort;
    private final long timeoutMs;
    private final ServerCoordinator coordinator;

    private final Map<Endpoint, UDPClientConnection> clients =
            new ConcurrentHashMap<>();

    private final AtomicBoolean running = new AtomicBoolean(false);

    private DatagramSocket socket;
    private Thread receiverThread;
    private ScheduledExecutorService maintenance;

    public UDPServer() {
        this(DEFAULT_PORT, new BasicTCPCoordinator());
    }

    public UDPServer(int port) {
        this(port, new BasicTCPCoordinator());
    }

    public UDPServer(ServerCoordinator coordinator) {
        this(DEFAULT_PORT, coordinator);
    }

    public UDPServer(int port, ServerCoordinator coordinator) {
        this(port, coordinator, DEFAULT_TIMEOUT_MS);
    }

    public UDPServer(int port, ServerCoordinator coordinator, long timeoutMs) {
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("Invalid UDP port: " + port);
        }
        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("Timeout must be positive");
        }

        this.configuredPort = port;
        this.coordinator = Objects.requireNonNull(
                coordinator, "ServerCoordinator must not be null"
        );
        this.timeoutMs = timeoutMs;
    }

    /**
     * Starts the UDP server and its background receiver.
     */
    public synchronized void start() throws SocketException {
        if (running.get()) {
            return;
        }

        DatagramSocket newSocket = new DatagramSocket(configuredPort);
        socket = newSocket;
        running.set(true);

        int actualPort = socket.getLocalPort();

        coordinator.onServerStatusChanged("UDP", true);
        coordinator.onLog("UDP Server started on port " + actualPort);

        receiverThread = new Thread(
                this::receiveLoop,
                "UDPServer-Receiver-" + actualPort
        );
        receiverThread.start();

        maintenance = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "UDPServer-Maintenance");
            thread.setDaemon(true);
            return thread;
        });

        maintenance.scheduleAtFixedRate(
                this::removeInactiveClients,
                5,
                5,
                TimeUnit.SECONDS
        );
    }

    /**
     * Receives datagrams and passes parsed messages to the shared coordinator.
     */
    private void receiveLoop() {
        while (running.get()) {
            try {
                byte[] buffer = new byte[BUFFER_SIZE];
                DatagramPacket packet =
                        new DatagramPacket(buffer, buffer.length);

                socket.receive(packet);

                String raw = new String(
                        packet.getData(),
                        packet.getOffset(),
                        packet.getLength(),
                        StandardCharsets.UTF_8
                );

                if (raw.trim().isEmpty()) {
                    continue;
                }

                Endpoint endpoint = new Endpoint(
                        packet.getAddress(),
                        packet.getPort()
                );

                ProtocolMessage message;
                try {
                    message = MessageParser.parse(raw);
                } catch (IllegalArgumentException e) {
                    coordinator.onLog(
                            "Malformed UDP message from "
                                    + endpoint + ": " + e.getMessage()
                    );
                    sendRaw(
                            packet.getAddress(),
                            packet.getPort(),
                            MessageParser.system("Invalid message format.")
                    );
                    continue;
                }

                if (message.getType() == MessageType.DISCONNECT) {
                    UDPClientConnection existing = clients.get(endpoint);
                    if (existing != null) {
                        existing.close();
                    }
                    continue;
                }

                UDPClientConnection connection =
                        clients.computeIfAbsent(
                                endpoint,
                                key -> new UDPClientConnection(
                                        this,
                                        key.address,
                                        key.port
                                )
                        );

                connection.touch();
                coordinator.handleMessage(connection, message);

            } catch (SocketException e) {
                if (running.get()) {
                    coordinator.onLog(
                            "UDP socket error: " + e.getMessage()
                    );
                }
                break;
            } catch (IOException e) {
                if (running.get()) {
                    coordinator.onLog(
                            "UDP receive error: " + e.getMessage()
                    );
                }
            }
        }
    }

    /**
     * Broadcasts a protocol message to all active UDP clients.
     */
    public void broadcast(ProtocolMessage message) {
        if (!running.get() || message == null) {
            return;
        }
        for (UDPClientConnection connection : clients.values()) {
            if (connection.isActive()) {
                connection.send(message);
            }
        }
    }

    /**
     * Sends a protocol message to one UDP endpoint.
     */
    private void sendTo(
            UDPClientConnection connection,
            ProtocolMessage message
    ) {
        if (!running.get() || message == null || !connection.isActive()) {
            return;
        }

        try {
            sendRaw(connection.address, connection.port, message);
        } catch (IOException e) {
            coordinator.onLog(
                    "UDP send failed: " + e.getMessage()
            );
            connection.close();
        }
    }

    private void sendRaw(
            InetAddress address,
            int port,
            ProtocolMessage message
    ) throws IOException {
        DatagramSocket currentSocket = socket;
        if (currentSocket == null || currentSocket.isClosed()) {
            return;
        }
        byte[] data = MessageParser.serialize(message)
                .getBytes(StandardCharsets.UTF_8);

        DatagramPacket packet = new DatagramPacket(
                data,
                data.length,
                address,
                port
        );

        currentSocket.send(packet);
    }

    /**
     * Removes clients that have stopped sending heartbeats.
     */
    private void removeInactiveClients() {
        long now = System.currentTimeMillis();

        for (UDPClientConnection connection : clients.values()) {
            if (now - connection.getLastSeen() > timeoutMs) {
                connection.expire();
            }
        }
    }

    /**
     * Called when a UDP client disconnects or expires.
     */
    private void connectionClosed(
            UDPClientConnection connection,
            String reason
    ) {
        Endpoint endpoint = new Endpoint(
                connection.address,
                connection.port
        );

        clients.remove(endpoint, connection);
        coordinator.handleDisconnect(connection, reason);
    }

    /**
     * Stops the server and closes all registered UDP connections.
     */
    public synchronized void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }

        if (socket != null && !socket.isClosed()) {
            socket.close();
        }

        if (maintenance != null) {
            maintenance.shutdownNow();
            maintenance = null;
        }

        for (UDPClientConnection connection : clients.values()) {
            connection.close();
        }
        clients.clear();

        if (receiverThread != null) {
            try {
                receiverThread.join(1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            receiverThread = null;
        }

        coordinator.onServerStatusChanged("UDP", false);
        coordinator.onLog("UDP Server stopped.");
    }

    public boolean isRunning() {
        return running.get();
    }

    public int getPort() {
        return socket != null ? socket.getLocalPort() : configuredPort;
    }

    public int getConnectedClientCount() {
        return clients.size();
    }

    /**
     * Identifies a UDP client by its network endpoint.
     */
    private static final class Endpoint {
        private final InetAddress address;
        private final int port;

        Endpoint(InetAddress address, int port) {
            this.address = address;
            this.port = port;
        }

        @Override
        public boolean equals(Object object) {
            if (this == object) return true;
            if (!(object instanceof Endpoint)) return false;

            Endpoint other = (Endpoint) object;

            return port == other.port
                    && address.equals(other.address);
        }

        @Override
        public int hashCode() {
            return Objects.hash(address, port);
        }

        @Override
        public String toString() {
            return address.getHostAddress() + ":" + port;
        }
    }

    /**
     * Server-side representation of one UDP client.
     */
    private static final class UDPClientConnection
            implements ClientConnection {

        private final UDPServer server;
        private final InetAddress address;
        private final int port;
        private final Client clientInfo;

        private final AtomicBoolean active = new AtomicBoolean(true);

        private volatile long lastSeen = System.currentTimeMillis();

        UDPClientConnection(
                UDPServer server,
                InetAddress address,
                int port
        ) {
            this.server = server;
            this.address = address;
            this.port = port;

            this.clientInfo = new Client(
                    0,
                    null,
                    address.getHostAddress(),
                    port,
                    "UDP"
            );
        }

        @Override
        public Client getClientInfo() {
            return clientInfo;
        }

        @Override
        public void send(ProtocolMessage message) {
            server.sendTo(this, message);
        }

        @Override
        public void close() {
            if (active.compareAndSet(true, false)) {
                server.connectionClosed(
                        this,
                        "UDP client disconnected"
                );
            }
        }

        void expire() {
            if (active.compareAndSet(true, false)) {
                server.connectionClosed(
                        this,
                        "UDP heartbeat timeout"
                );
            }
        }

        void touch() {
            lastSeen = System.currentTimeMillis();
        }

        long getLastSeen() {
            return lastSeen;
        }

        @Override
        public boolean isActive() {
            return active.get() && server.isRunning();
        }
    }

    public static void main(String[] args) throws Exception {
        int port = DEFAULT_PORT;

        if (args.length > 0) {
            port = Integer.parseInt(args[0]);
        }

        UDPServer server = new UDPServer(port);

        Runtime.getRuntime().addShutdownHook(
                new Thread(server::stop, "UDPServer-Shutdown")
        );

        server.start();
    }
}
