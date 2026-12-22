package server;

import common.MessageParser;
import model.Client;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public class ClientManager {
    private final Map<String, Client> activeClients = new ConcurrentHashMap<>();
    private Consumer<List<Client>> onClientListChanged;

    public static String keyOf(Client client) {
        return client.getProtocol() + ":" + client.getIpAddress() + ":" + client.getPort();
    }

    public static String keyOf(String protocol, String ipAddress, int port) {
        return protocol + ":" + ipAddress + ":" + port;
    }

    public void setOnClientListChanged(Consumer<List<Client>> listener) {
        this.onClientListChanged = listener;
    }

    public void addClient(Client client) {
        if (client == null) return;
        activeClients.put(keyOf(client), client);
        notifyListener();
    }

    public void removeClient(String protocol, String ipAddress, int port) {
        activeClients.remove(keyOf(protocol, ipAddress, port));
        notifyListener();
    }

    public void removeClient(Client client) {
        if (client == null) return;
        activeClients.remove(keyOf(client));
        notifyListener();
    }

    public List<Client> getAllClients() {
        return new ArrayList<>(activeClients.values());
    }

    public List<Client> getClientsByProtocol(String protocol) {
        List<Client> filtered = new ArrayList<>();
        for (Client c : activeClients.values()) {
            if (protocol != null && protocol.equalsIgnoreCase(c.getProtocol())) {
                filtered.add(c);
            }
        }
        return filtered;
    }

    public String buildUserListPayload() {
        List<String> usernames = new ArrayList<>();
        for (Client c : activeClients.values()) {
            if (c.getUsername() != null && !c.getUsername().isBlank()) {
                usernames.add(c.getUsername());
            }
        }
        Collections.sort(usernames);
        return MessageParser.serialize(MessageParser.userList(usernames));
    }

    public int getClientCount() {
        return activeClients.size();
    }

    private void notifyListener() {
        if (onClientListChanged != null) {
            onClientListChanged.accept(getAllClients());
        }
    }
}