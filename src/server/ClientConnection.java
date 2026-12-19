package server;

import model.Client;
import model.ProtocolMessage;

/**
 * Transport-agnostic representation of a connected client (TCP or UDP)
 * used by central client management and cross-protocol broadcasting.
 */
public interface ClientConnection {

    Client getClientInfo();

    void send(ProtocolMessage message);

    void close();

    boolean isActive();
}
