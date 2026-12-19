package client;

import common.MessageParser;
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
 * TCP implementation of {@link ChatClient} using Java {@link Socket} and newline-terminated
 * UTF-8 protocol lines.
 */
public class TCPClient implements ChatClient {
    private final Object writeLock = new Object();
    private final AtomicBoolean connected = new AtomicBoolean(false);
    private final AtomicBoolean disconnectNotified = new AtomicBoolean(false);

    private volatile Socket socket;
    private volatile BufferedReader reader;
    private volatile BufferedWriter writer;
    private volatile Thread listenerThread;
    private volatile MessageListener messageListener;

    @Override
    public void connect(String host, int port) throws IOException {
        if (host == null || host.trim().isEmpty()) {
            throw new IllegalArgumentException("Server host must not be empty");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Invalid server port: " + port);
        }
        if (isConnected()) {
            disconnect();
        }

        Socket newSocket = new Socket(host.trim(), port);
        this.socket = newSocket;
        this.reader = new BufferedReader(
                new InputStreamReader(newSocket.getInputStream(), StandardCharsets.UTF_8)
        );
        this.writer = new BufferedWriter(
                new OutputStreamWriter(newSocket.getOutputStream(), StandardCharsets.UTF_8)
        );
        this.disconnectNotified.set(false);
        this.connected.set(true);

        Thread thread = new Thread(this::listenLoop, "TCPClient-Listener");
        thread.setDaemon(true);
        this.listenerThread = thread;
        thread.start();
    }

    @Override
    public void send(ProtocolMessage message) throws IOException {
        if (message == null) {
            throw new IllegalArgumentException("ProtocolMessage must not be null");
        }
        if (!isConnected()) {
            throw new IOException("Not connected to TCP server");
        }

        String wire = MessageParser.serialize(message);
        synchronized (writeLock) {
            if (!isConnected()) {
                throw new IOException("Not connected to TCP server");
            }
            writer.write(wire);
            writer.write('\n');
            writer.flush();
        }
    }

    /**
     * Disconnects cleanly from the TCP server. Safe to call multiple times.
     */
    @Override
    public void disconnect() {
        boolean wasConnected = connected.getAndSet(false);
        if (wasConnected) {
            tryBestEffortDisconnectFrame();
        }
        closeSocketQuietly();

        Thread thread = this.listenerThread;
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            this.listenerThread = null;
        }

        if (wasConnected) {
            notifyDisconnected("Disconnected");
        }
    }

    @Override
    public boolean isConnected() {
        Socket s = this.socket;
        return connected.get() && s != null && !s.isClosed();
    }

    @Override
    public String getProtocol() {
        return "TCP";
    }

    @Override
    public void setMessageListener(MessageListener listener) {
        this.messageListener = listener;
    }

    private void listenLoop() {
        String disconnectReason = "Server closed connection";
        try {
            String line;
            while (connected.get() && (line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) {
                    continue;
                }
                try {
                    ProtocolMessage msg = MessageParser.parse(line);
                    MessageListener listener = this.messageListener;
                    if (listener != null) {
                        listener.onMessageReceived(msg);
                    }
                } catch (IllegalArgumentException e) {
                    MessageListener listener = this.messageListener;
                    if (listener != null) {
                        listener.onError("Malformed message from server: " + e.getMessage());
                    }
                }
            }
        } catch (IOException e) {
            if (connected.get()) {
                disconnectReason = "Connection lost: " + e.getMessage();
            } else {
                disconnectReason = "Disconnected";
            }
        } finally {
            connected.set(false);
            closeSocketQuietly();
            notifyDisconnected(disconnectReason);
        }
    }

    private void tryBestEffortDisconnectFrame() {
        synchronized (writeLock) {
            BufferedWriter w = this.writer;
            Socket s = this.socket;
            if (w == null || s == null || s.isClosed()) {
                return;
            }
            try {
                w.write(MessageParser.serialize(MessageParser.disconnect("")));
                w.write('\n');
                w.flush();
            } catch (IOException ignored) {
            }
        }
    }

    private void closeSocketQuietly() {
        Socket s = this.socket;
        if (s != null && !s.isClosed()) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void notifyDisconnected(String reason) {
        if (disconnectNotified.compareAndSet(false, true)) {
            MessageListener listener = this.messageListener;
            if (listener != null) {
                listener.onDisconnected(reason);
            }
        }
    }
}
