package server;

import server.gui.ServerDashboard;
import javax.swing.SwingUtilities;

public class ServerMain {
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            ClientManager clientManager = new ClientManager();
            MessageBroadcaster broadcaster = new MessageBroadcaster(clientManager);
            ServerDashboard dashboard = new ServerDashboard(clientManager);

            broadcaster.setLogHandler(dashboard::appendLog);

            // Hook Member 1 (TCPServer) & Member 2 (UDPServer) here once merged
            dashboard.setTcpActions(
                () -> dashboard.appendLog("[Integration] Hook TCPServer.start() here."),
                () -> dashboard.appendLog("[Integration] Hook TCPServer.stop() here.")
            );
            dashboard.setUdpActions(
                () -> dashboard.appendLog("[Integration] Hook UDPServer.start() here."),
                () -> dashboard.appendLog("[Integration] Hook UDPServer.stop() here.")
            );

            dashboard.setVisible(true);
            dashboard.appendLog("Server Dashboard initialized. Ready to start services.");
        });
    }
}