package common;

/**
 * Logical message types shared across both TCP and UDP protocols.
 */
public enum MessageType {
    REGISTER,
    LOGIN,
    AUTH_RESPONSE,
    CHAT,
    DISCONNECT,
    USER_LIST,
    HISTORY,
    SYSTEM,
    HEARTBEAT
}
