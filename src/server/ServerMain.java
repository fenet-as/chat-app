package server;

import common.MessageParser;
import database.ConnectionLogDAO;
import database.DatabaseConnection;
import database.MessageDAO;
import database.UserDAO;
import server.gui.ServerDashboard;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.sql.SQLException;

/**
 * Entry point for the central server application managing both TCP and UDP services,
 * shared client tracking, cross-protocol broadcasting, database persistence, and the
 * Swing management dashboard.
 */
public class ServerMain {
    public static void main(String[] args) {
        ClientManager clientManager = new ClientManager();
        MessageBroadcaster broadcaster = new MessageBroadcaster(clientManager);

        String startupStorageMessage;
        CentralServerCoordinator coordinator;
        try {
            DatabaseConnection dbConnection = new DatabaseConnection();
            dbConnection.testConnection();
            coordinator = new CentralServerCoordinator(
                    clientManager,
                    broadcaster,
                    new UserDAO(dbConnection),
                    new MessageDAO(dbConnection),
                    new ConnectionLogDAO(dbConnection)
            );
            startupStorageMessage = "PostgreSQL database connected successfully.";
        } catch (SQLException | LinkageError e) {
            coordinator = CentralServerCoordinator.createInMemory(clientManager, broadcaster);
            startupStorageMessage = "WARNING: PostgreSQL unavailable (" + e.getMessage()
                    + "). Running with in-memory fallback storage for this session.";
        }

        final CentralServerCoordinator activeCoordinator = coordinator;
        final String initialNotice = startupStorageMessage;

        TCPServer tcpServer = new TCPServer(TCPServer.DEFAULT_PORT, activeCoordinator);
        UDPServer udpServer = new UDPServer(UDPServer.DEFAULT_PORT, activeCoordinator);

        broadcaster.setTcpBroadcastHandler(raw -> tcpServer.broadcast(MessageParser.parse(raw)));
        broadcaster.setUdpBroadcastHandler(raw -> udpServer.broadcast(MessageParser.parse(raw)));

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            tcpServer.stop();
            udpServer.stop();
        }, "ServerMain-Shutdown"));

        SwingUtilities.invokeLater(() -> {
            ServerDashboard dashboard = new ServerDashboard(clientManager);
            broadcaster.setLogHandler(dashboard::appendLog);
            activeCoordinator.setLogListener(dashboard::appendLog);
            activeCoordinator.setStatusListener((protocol, running) -> {
                if ("TCP".equalsIgnoreCase(protocol)) {
                    dashboard.setTcpRunning(running);
                } else if ("UDP".equalsIgnoreCase(protocol)) {
                    dashboard.setUdpRunning(running);
                }
            });

            dashboard.setTcpActions(
                    () -> startTcp(tcpServer, dashboard),
                    tcpServer::stop
            );
            dashboard.setUdpActions(
                    () -> startUdp(udpServer, dashboard),
                    udpServer::stop
            );

            dashboard.addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosing(WindowEvent e) {
                    tcpServer.stop();
                    udpServer.stop();
                }
            });

            dashboard.setVisible(true);
            dashboard.appendLog("Server Dashboard initialized.");
            dashboard.appendLog(initialNotice);
            dashboard.appendLog("Click 'Start TCP Server' and/or 'Start UDP Server' to begin.");
        });
    }

    private static void startTcp(TCPServer tcpServer, ServerDashboard dashboard) {
        try {
            tcpServer.start();
        } catch (IOException ex) {
            dashboard.setTcpRunning(false);
            String msg = "Failed to start TCP server on port " + tcpServer.getPort() + ": " + ex.getMessage();
            dashboard.appendLog("[ERROR] " + msg);
            JOptionPane.showMessageDialog(dashboard, msg, "TCP Server Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static void startUdp(UDPServer udpServer, ServerDashboard dashboard) {
        try {
            udpServer.start();
        } catch (IOException ex) {
            dashboard.setUdpRunning(false);
            String msg = "Failed to start UDP server on port " + udpServer.getPort() + ": " + ex.getMessage();
            dashboard.appendLog("[ERROR] " + msg);
            JOptionPane.showMessageDialog(dashboard, msg, "UDP Server Error", JOptionPane.ERROR_MESSAGE);
        }
    }
}
