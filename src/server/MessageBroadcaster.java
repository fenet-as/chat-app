package server;

import common.MessageParser;
import model.ProtocolMessage;

import java.util.function.Consumer;

public class MessageBroadcaster {
    private final ClientManager clientManager;
    private Consumer<String> tcpBroadcastHandler;
    private Consumer<String> udpBroadcastHandler;
    private Consumer<String> logHandler;

    public MessageBroadcaster(ClientManager clientManager) {
        this.clientManager = clientManager;
    }

    public void setTcpBroadcastHandler(Consumer<String> handler) {
        this.tcpBroadcastHandler = handler;
    }

    public void setUdpBroadcastHandler(Consumer<String> handler) {
        this.udpBroadcastHandler = handler;
    }

    public void setLogHandler(Consumer<String> logHandler) {
        this.logHandler = logHandler;
    }

    public void broadcastToAll(ProtocolMessage message) {
        if (message == null) {
            return;
        }
        broadcastToAll(MessageParser.serialize(message));
    }

    public void broadcastToAll(String formattedMessage) {
        if (tcpBroadcastHandler != null) {
            tcpBroadcastHandler.accept(formattedMessage);
        }
        if (udpBroadcastHandler != null) {
            udpBroadcastHandler.accept(formattedMessage);
        }
        log("Broadcasted: " + formattedMessage);
    }

    public void broadcastUserList() {
        String payload = clientManager.buildUserListPayload();
        broadcastToAll(payload);
    }

    private void log(String message) {
        if (logHandler != null) {
            logHandler.accept(message);
        }
    }
}