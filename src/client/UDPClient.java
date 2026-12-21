
package client;

import common.MessageParser;
import model.ProtocolMessage;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * UDP implementation of ChatClient using DatagramSocket.
 */
public class UDPClient implements ChatClient {
    private static final int BUFFER_SIZE = 65507;
    private static final long HEARTBEAT_INTERVAL_SECONDS = 10;

    private final AtomicBoolean connected = new AtomicBoolean(false);
    private final AtomicBoolean disconnectNotified = new AtomicBoolean(false);

    private volatile DatagramSocket socket;
    private volatile InetAddress serverAddress;
    private volatile int serverPort;

    private volatile Thread listenerThread;
    private volatile ScheduledExecutorService heartbeatExecutor;
    private volatile MessageListener messageListener;

    @Override
    public synchronized void connect(String host, int port)
            throws IOException {

        if (host == null || host.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Server host must not be empty"
            );
        }

        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException(
                    "Invalid UDP server port: " + port
            );
        }

        if (isConnected()) {
            disconnect();
        }

        InetAddress address = InetAddress.getByName(host.trim());
        DatagramSocket newSocket = new DatagramSocket();

        newSocket.connect(address, port);

        this.socket = newSocket;
        this.serverAddress = address;
        this.serverPort = port;

        disconnectNotified.set(false);
        connected.set(true);

        Thread thread = new Thread(
                this::listenLoop,
                "UDPClient-Listener"
        );

        thread.setDaemon(true);
        listenerThread = thread;
        thread.start();

        heartbeatExecutor =
                Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread heartbeatThread =
                            new Thread(r, "UDPClient-Heartbeat");

                    heartbeatThread.setDaemon(true);
                    return heartbeatThread;
                });

        heartbeatExecutor.scheduleAtFixedRate(
                this::sendHeartbeat,
                HEARTBEAT_INTERVAL_SECONDS,
                HEARTBEAT_INTERVAL_SECONDS,
                TimeUnit.SECONDS
        );
    }

    /**
     * Sends a protocol message to the UDP server.
     */
    @Override
    public void send(ProtocolMessage message) throws IOException {
        if (message == null) {
            throw new IllegalArgumentException(
                    "ProtocolMessage must not be null"
            );
        }

        if (!isConnected()) {
            throw new IOException("Not connected to UDP server");
        }

        sendRaw(MessageParser.serialize(message));
    }

    private void sendRaw(String wire) throws IOException {
        byte[] data = wire.getBytes(StandardCharsets.UTF_8);

        if (data.length > BUFFER_SIZE) {
            throw new IOException("UDP message is too large");
        }

        DatagramSocket currentSocket = socket;

        if (currentSocket == null || currentSocket.isClosed()) {
            throw new IOException("UDP socket is closed");
        }

        DatagramPacket packet = new DatagramPacket(
                data,
                data.length,
                serverAddress,
                serverPort
        );

        currentSocket.send(packet);
    }

    /**
     * Sends periodic heartbeat messages to keep the server-side
     * client registration active.
     */
    private void sendHeartbeat() {
        if (!isConnected()) {
            return;
        }

        try {
            send(MessageParser.heartbeat(""));
        } catch (IOException e) {
            MessageListener listener = messageListener;

            if (listener != null) {
                listener.onError(
                        "UDP heartbeat failed: " + e.getMessage()
                );
            }
        }
    }

    /**
     * Receives messages from the UDP server in a background thread.
     */
    private void listenLoop() {
        String disconnectReason = "UDP socket closed";

        try {
            while (connected.get()) {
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

                try {
                    ProtocolMessage message = MessageParser.parse(raw);

                    MessageListener listener = messageListener;

                    if (listener != null) {
                        listener.onMessageReceived(message);
                    }

                } catch (IllegalArgumentException e) {
                    MessageListener listener = messageListener;

                    if (listener != null) {
                        listener.onError(
                                "Malformed UDP message: " + e.getMessage()
                        );
                    }
                }
            }

        } catch (SocketException e) {
            if (connected.get()) {
                disconnectReason =
                        "UDP socket error: " + e.getMessage();
            }
        } catch (IOException e) {
            if (connected.get()) {
                disconnectReason =
                        "UDP receive error: " + e.getMessage();
            }
        } finally {
            connected.set(false);
            stopHeartbeat();
            closeSocketQuietly();
            notifyDisconnected(disconnectReason);
        }
    }

    /**
     * Disconnects from the server.
     */
    @Override
    public synchronized void disconnect() {
        boolean wasConnected = connected.getAndSet(false);

        if (wasConnected) {
            try {
                sendRaw(
                        MessageParser.serialize(
                                MessageParser.disconnect("")
                        )
                );
            } catch (IOException ignored) {
                // Best-effort disconnect.
            }
        }

        stopHeartbeat();
        closeSocketQuietly();

        Thread thread = listenerThread;

        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }

            listenerThread = null;
        }

        if (wasConnected) {
            notifyDisconnected("Disconnected");
        }
    }

    private void stopHeartbeat() {
        ScheduledExecutorService executor = heartbeatExecutor;

        if (executor != null) {
            executor.shutdownNow();
            heartbeatExecutor = null;
        }
    }

    private void closeSocketQuietly() {
        DatagramSocket currentSocket = socket;

        if (currentSocket != null && !currentSocket.isClosed()) {
            currentSocket.close();
        }
    }

    private void notifyDisconnected(String reason) {
        if (disconnectNotified.compareAndSet(false, true)) {
            MessageListener listener = messageListener;

            if (listener != null) {
                listener.onDisconnected(reason);
            }
        }
    }

    @Override
    public boolean isConnected() {
        DatagramSocket currentSocket = socket;

        return connected.get()
                && currentSocket != null
                && !currentSocket.isClosed();
    }

    @Override
    public String getProtocol() {
        return "UDP";
    }

    @Override
    public void setMessageListener(MessageListener listener) {
        this.messageListener = listener;
    }
}
