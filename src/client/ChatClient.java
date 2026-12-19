package client;

import model.ProtocolMessage;

import java.io.IOException;

/**
 * Common client networking interface implemented by both TCPClient and UDPClient
 * so the Swing GUI works identically across both protocols.
 */
public interface ChatClient {

    /**
     * Callback interface for asynchronous incoming messages and connection state changes.
     * Note: Implementations invoke these from a background network thread; Swing GUIs
     * should wrap UI updates in {@code SwingUtilities.invokeLater(...)}.
     */
    interface MessageListener {
        void onMessageReceived(ProtocolMessage message);

        void onDisconnected(String reason);

        void onError(String error);
    }

    void connect(String host, int port) throws IOException;

    void send(ProtocolMessage message) throws IOException;

    void disconnect();

    boolean isConnected();

    /**
     * @return "TCP" or "UDP"
     */
    String getProtocol();

    void setMessageListener(MessageListener listener);
}
