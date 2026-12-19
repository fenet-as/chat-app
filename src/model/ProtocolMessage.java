package model;

import common.MessageType;

/**
 * Represents a structured protocol frame sent between clients and the server.
 */
public class ProtocolMessage {
    private MessageType type;
    private String data;

    public ProtocolMessage() {
    }

    public ProtocolMessage(MessageType type, String data) {
        this.type = type;
        this.data = data;
    }

    public MessageType getType() {
        return type;
    }

    public void setType(MessageType type) {
        this.type = type;
    }

    public String getData() {
        return data;
    }

    public void setData(String data) {
        this.data = data;
    }

    @Override
    public String toString() {
        return "ProtocolMessage{type=" + type + ", data='" + data + "'}";
    }
}
