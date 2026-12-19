package server;

import model.ProtocolMessage;

/**
 * Central coordinator boundary between protocol servers (TCPServer / UDPServer)
 * and shared server logic (authentication, database persistence, broadcasting, dashboard).
 */
public interface ServerCoordinator {

    /**
     * Processes a parsed message received from a client connection.
     */
    void handleMessage(ClientConnection connection, ProtocolMessage message);

    /**
     * Handles graceful or unexpected disconnection of a client connection.
     */
    void handleDisconnect(ClientConnection connection, String reason);

    /**
     * Notifies the central server dashboard when TCP or UDP starts or stops.
     */
    void onServerStatusChanged(String protocol, boolean running);

    /**
     * Emits an operational or error log line for the server activity log.
     */
    void onLog(String message);
}
