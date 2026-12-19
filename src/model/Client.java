package model;

import java.util.Objects;

/**
 * Represents a connected chat client across either TCP or UDP.
 */
public class Client {
    private int userId;
    private String username;
    private String ipAddress;
    private int port;
    private String protocol;

    public Client() {
    }

    public Client(int userId, String username, String ipAddress, int port, String protocol) {
        this.userId = userId;
        this.username = username;
        this.ipAddress = ipAddress;
        this.port = port;
        this.protocol = protocol;
    }

    public int getUserId() {
        return userId;
    }

    public void setUserId(int userId) {
        this.userId = userId;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public void setIpAddress(String ipAddress) {
        this.ipAddress = ipAddress;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public String getProtocol() {
        return protocol;
    }

    public void setProtocol(String protocol) {
        this.protocol = protocol;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Client)) return false;
        Client other = (Client) o;
        return userId == other.userId
                && port == other.port
                && Objects.equals(username, other.username)
                && Objects.equals(ipAddress, other.ipAddress)
                && Objects.equals(protocol, other.protocol);
    }

    @Override
    public int hashCode() {
        return Objects.hash(userId, username, ipAddress, port, protocol);
    }

    @Override
    public String toString() {
        return "Client{"
                + "userId=" + userId
                + ", username='" + username + '\''
                + ", ipAddress='" + ipAddress + '\''
                + ", port=" + port
                + ", protocol='" + protocol + '\''
                + '}';
    }
}
