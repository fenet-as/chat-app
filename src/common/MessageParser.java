package common;

import model.ChatMessage;
import model.ProtocolMessage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Serializes and parses structured text protocol messages shared by TCP and UDP.
 *
 * <p>Wire format: {@code TYPE|FIELD1|FIELD2|...}
 * <p>Escaping rules inside fields:
 * {@code \} -> {@code \\}, {@code |} -> {@code \|}, {@code \n} -> {@code \n}, {@code \r} -> {@code \r}.
 */
public final class MessageParser {
    private static final char DELIMITER = '|';
    private static final char ESCAPE = '\\';

    private MessageParser() {
    }

    /**
     * Escapes special delimiter and line-break characters inside a single field.
     */
    public static String escapeField(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case ESCAPE:
                    sb.append("\\\\");
                    break;
                case DELIMITER:
                    sb.append("\\|");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                default:
                    sb.append(c);
                    break;
            }
        }
        return sb.toString();
    }

    /**
     * Builds a ProtocolMessage by escaping and joining fields with {@code |}.
     */
    public static ProtocolMessage build(MessageType type, String... fields) {
        if (type == null) {
            throw new IllegalArgumentException("MessageType must not be null");
        }
        if (fields == null || fields.length == 0) {
            return new ProtocolMessage(type, "");
        }
        StringBuilder data = new StringBuilder();
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) {
                data.append(DELIMITER);
            }
            data.append(escapeField(fields[i]));
        }
        return new ProtocolMessage(type, data.toString());
    }

    /**
     * Serializes a ProtocolMessage into {@code TYPE|...} text (without trailing newline).
     */
    public static String serialize(ProtocolMessage message) {
        if (message == null || message.getType() == null) {
            throw new IllegalArgumentException("ProtocolMessage and its type must not be null");
        }
        String data = message.getData();
        if (data == null || data.isEmpty()) {
            return message.getType().name();
        }
        return message.getType().name() + DELIMITER + data;
    }

    /**
     * Parses a raw {@code TYPE|...} wire message into a ProtocolMessage.
     */
    public static ProtocolMessage parse(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("Raw message must not be null");
        }
        String trimmed = stripTrailingLineBreaks(raw);
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Raw message must not be empty");
        }

        int sepIndex = trimmed.indexOf(DELIMITER);
        String typeToken = (sepIndex == -1) ? trimmed : trimmed.substring(0, sepIndex);
        String data = (sepIndex == -1) ? "" : trimmed.substring(sepIndex + 1);

        MessageType type;
        try {
            type = MessageType.valueOf(typeToken.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown message type: " + typeToken, e);
        }
        return new ProtocolMessage(type, data);
    }

    /**
     * Splits and unescapes the {@code data} payload of a ProtocolMessage into ordered fields.
     */
    public static List<String> parseFields(ProtocolMessage message) {
        if (message == null) {
            return Collections.emptyList();
        }
        return parseFields(message.getData());
    }

    /**
     * Splits and unescapes a {@code |}-delimited payload string in a single pass.
     */
    public static List<String> parseFields(String data) {
        if (data == null || data.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean escaping = false;

        for (int i = 0; i < data.length(); i++) {
            char c = data.charAt(i);
            if (escaping) {
                switch (c) {
                    case ESCAPE:
                        current.append(ESCAPE);
                        break;
                    case DELIMITER:
                        current.append(DELIMITER);
                        break;
                    case 'n':
                        current.append('\n');
                        break;
                    case 'r':
                        current.append('\r');
                        break;
                    default:
                        current.append(c);
                        break;
                }
                escaping = false;
            } else if (c == ESCAPE) {
                escaping = true;
            } else if (c == DELIMITER) {
                fields.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        if (escaping) {
            current.append(ESCAPE);
        }
        fields.add(current.toString());
        return fields;
    }

    // --- Typed factory helpers for consistent field order across the team ---

    public static ProtocolMessage register(String username, String password) {
        return build(MessageType.REGISTER, username, password);
    }

    public static ProtocolMessage login(String username, String password) {
        return build(MessageType.LOGIN, username, password);
    }

    public static ProtocolMessage authSuccess(int userId, String username) {
        return build(MessageType.AUTH_RESPONSE, "OK", String.valueOf(userId), username);
    }

    public static ProtocolMessage authFailure(String reason) {
        return build(MessageType.AUTH_RESPONSE, "FAIL", reason);
    }

    public static ProtocolMessage chat(int senderId, String senderName, long timestampMillis, String content) {
        return build(
                MessageType.CHAT,
                String.valueOf(senderId),
                senderName,
                String.valueOf(timestampMillis),
                content
        );
    }

    public static ProtocolMessage disconnect(String username) {
        return build(MessageType.DISCONNECT, username);
    }

    public static ProtocolMessage userList(List<String> usernames) {
        if (usernames == null || usernames.isEmpty()) {
            return build(MessageType.USER_LIST);
        }
        return build(MessageType.USER_LIST, usernames.toArray(new String[0]));
    }

    public static ProtocolMessage history(ChatMessage msg) {
        long ts = (msg.getTimestamp() != null) ? msg.getTimestamp().getTime() : 0L;
        return build(
                MessageType.HISTORY,
                String.valueOf(msg.getMessageId()),
                String.valueOf(msg.getSenderId()),
                msg.getSenderName(),
                String.valueOf(ts),
                msg.getContent()
        );
    }

    public static ProtocolMessage system(String text) {
        return build(MessageType.SYSTEM, text);
    }

    public static ProtocolMessage heartbeat(String username) {
        return build(MessageType.HEARTBEAT, username);
    }

    private static String stripTrailingLineBreaks(String raw) {
        int end = raw.length();
        while (end > 0) {
            char c = raw.charAt(end - 1);
            if (c == '\n' || c == '\r') {
                end--;
            } else {
                break;
            }
        }
        return raw.substring(0, end);
    }
}
