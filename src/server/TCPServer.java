package server;

import common.MessageParser;
import model.Client;
import model.ProtocolMessage;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Multi-threaded TCP server accepting client socket connections and delegating
 * message handling and broadcasting through {@link ServerCoordinator}.
 */
public class TCPServer {
    public static final int DEFAULT_PORT = 5000;

    private final int configuredPort;
    private final ServerCoordinator coordinator;
    private final Set<TCPClientHandler> handlers = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean running = new AtomicBoolean(false);

    private ServerSocket serverSocket;
    private Thread acceptThread;
    private ExecutorService clientPool;

    public TCPServer() {
        this(DEFAULT_PORT, new BasicTCPCoordinator());
    }

    public TCPServer(int port) {
        this(port, new BasicTCPCoordinator());
    }

    public TCPServer(ServerCoordinator coordinator) {
        this(DEFAULT_PORT, coordinator);
    }

    public TCPServer(int port, ServerCoordinator coordinator) {
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("Invalid TCP port: " + port);
        }
        this.configuredPort = port;
        this.coordinator = Objects.requireNonNull(coordinator, "ServerCoordinator must not be null");
    }

    /**
     * Binds the {@link ServerSocket} and starts accepting TCP clients in a background thread.
     */
    public synchronized void start() throws IOException {
        if (running.get()) {
            return;
        }
        ServerSocket socket = new ServerSocket(configuredPort);
        this.serverSocket = socket;
        this.clientPool = Executors.newCachedThreadPool();
        this.running.set(true);

        int actualPort = socket.getLocalPort();
        coordinator.onServerStatusChanged("TCP", true);
        coordinator.onLog("TCP Server started on port " + actualPort);

        this.acceptThread = new Thread(() -> acceptLoop(socket), "TCPServer-Accept-" + actualPort);
        this.acceptThread.start();
    }

    /**
     * Stops the TCP server, disconnects all active TCP clients, and releases the listening socket.
     */
    public synchronized void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }

        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
            } catch (IOException e) {
                coordinator.onLog("Error closing TCP ServerSocket: " + e.getMessage());
            }
        }

        for (TCPClientHandler handler : handlers) {
            handler.close();
        }
        handlers.clear();

        if (clientPool != null) {
            clientPool.shutdownNow();
            clientPool = null;
        }

        if (acceptThread != null) {
            try {
                acceptThread.join(1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            acceptThread = null;
        }

        coordinator.onServerStatusChanged("TCP", false);
        coordinator.onLog("TCP Server stopped.");
    }

    private void acceptLoop(ServerSocket socket) {
        while (running.get() && !socket.isClosed()) {
            try {
                Socket clientSocket = socket.accept();
                if (!running.get()) {
                    closeSocketQuietly(clientSocket);
                    break;
                }
                TCPClientHandler handler = new TCPClientHandler(clientSocket, this, coordinator);
                handlers.add(handler);
                ExecutorService pool = clientPool;
                if (pool != null && !pool.isShutdown()) {
                    pool.execute(handler);
                } else {
                    handlers.remove(handler);
                    handler.close();
                }
            } catch (SocketException e) {
                if (running.get()) {
                    coordinator.onLog("TCP accept socket error: " + e.getMessage());
                }
                break;
            } catch (IOException e) {
                if (running.get()) {
                    coordinator.onLog("TCP accept I/O error: " + e.getMessage());
                }
            }
        }
    }

    /**
     * Broadcasts a message directly to every active TCP handler.
     */
    public void broadcast(ProtocolMessage message) {
        for (TCPClientHandler handler : handlers) {
            if (handler.isActive()) {
                handler.send(message);
            }
        }
    }

    void removeHandler(TCPClientHandler handler) {
        handlers.remove(handler);
    }

    public boolean isRunning() {
        return running.get();
    }

    public int getPort() {
        ServerSocket socket = this.serverSocket;
        return (socket != null) ? socket.getLocalPort() : configuredPort;
    }

    public int getConnectedSocketCount() {
        return handlers.size();
    }

    public ServerCoordinator getCoordinator() {
        return coordinator;
    }

    private static void closeSocketQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    /**
     * Convenience entry point for quick standalone TCP server testing.
     */
    public static void main(String[] args) throws IOException {
        int port = DEFAULT_PORT;
        if (args.length > 0) {
            port = Integer.parseInt(args[0]);
        }
        TCPServer server = new TCPServer(port);
        Runtime.getRuntime().addShutdownHook(new Thread(server::stop, "TCPServer-Shutdown"));
        server.start();
    }
}
