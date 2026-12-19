package model;

import java.sql.Timestamp;

/**
 * Represents a persisted or live chat message in the shared public room.
 */
public class ChatMessage {
    private int messageId;
    private int senderId;
    private String senderName;
    private String content;
    private Timestamp timestamp;

    public ChatMessage() {
    }

    public ChatMessage(int messageId, int senderId, String senderName, String content, Timestamp timestamp) {
        this.messageId = messageId;
        this.senderId = senderId;
        this.senderName = senderName;
        this.content = content;
        this.timestamp = timestamp;
    }

    public int getMessageId() {
        return messageId;
    }

    public void setMessageId(int messageId) {
        this.messageId = messageId;
    }

    public int getSenderId() {
        return senderId;
    }

    public void setSenderId(int senderId) {
        this.senderId = senderId;
    }

    public String getSenderName() {
        return senderName;
    }

    public void setSenderName(String senderName) {
        this.senderName = senderName;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public Timestamp getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(Timestamp timestamp) {
        this.timestamp = timestamp;
    }

    @Override
    public String toString() {
        return "ChatMessage{"
                + "messageId=" + messageId
                + ", senderId=" + senderId
                + ", senderName='" + senderName + '\''
                + ", content='" + content + '\''
                + ", timestamp=" + timestamp
                + '}';
    }
}
