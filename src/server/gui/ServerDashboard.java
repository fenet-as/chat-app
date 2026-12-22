package server.gui;

import model.Client;
import server.ClientManager;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

public class ServerDashboard extends JFrame {
    private final JLabel tcpStatusLabel = new JLabel("TCP (5000): STOPPED");
    private final JLabel udpStatusLabel = new JLabel("UDP (5001): STOPPED");

    private final JButton startTcpBtn = new JButton("Start TCP Server");
    private final JButton stopTcpBtn = new JButton("Stop TCP Server");
    private final JButton startUdpBtn = new JButton("Start UDP Server");
    private final JButton stopUdpBtn = new JButton("Stop UDP Server");

    private final DefaultTableModel clientTableModel;
    private final JTextArea logArea = new JTextArea();

    private Runnable onStartTcp;
    private Runnable onStopTcp;
    private Runnable onStartUdp;
    private Runnable onStopUdp;

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    public ServerDashboard(ClientManager clientManager) {
        super("Central Chat Server Dashboard (TCP & UDP)");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(850, 560);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout(10, 10));

        JPanel topPanel = new JPanel(new GridLayout(2, 1, 5, 5));
        topPanel.setBorder(BorderFactory.createEmptyBorder(10, 10, 0, 10));

        JPanel statusPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 20, 5));
        tcpStatusLabel.setForeground(Color.RED);
        udpStatusLabel.setForeground(Color.RED);
        tcpStatusLabel.setFont(new Font("SansSerif", Font.BOLD, 13));
        udpStatusLabel.setFont(new Font("SansSerif", Font.BOLD, 13));
        statusPanel.add(tcpStatusLabel);
        statusPanel.add(udpStatusLabel);

        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 5));
        stopTcpBtn.setEnabled(false);
        stopUdpBtn.setEnabled(false);
        buttonPanel.add(startTcpBtn);
        buttonPanel.add(stopTcpBtn);
        buttonPanel.add(startUdpBtn);
        buttonPanel.add(stopUdpBtn);

        topPanel.add(statusPanel);
        topPanel.add(buttonPanel);
        add(topPanel, BorderLayout.NORTH);

        String[] columns = {"Username", "IP Address", "Port", "Protocol"};
        clientTableModel = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) { return false; }
        };
        JTable clientTable = new JTable(clientTableModel);
        JScrollPane tableScroll = new JScrollPane(clientTable);
        tableScroll.setBorder(BorderFactory.createTitledBorder("Connected Clients"));

        logArea.setEditable(false);
        logArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        JScrollPane logScroll = new JScrollPane(logArea);
        logScroll.setBorder(BorderFactory.createTitledBorder("Activity Log"));

        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tableScroll, logScroll);
        splitPane.setDividerLocation(220);
        splitPane.setBorder(BorderFactory.createEmptyBorder(0, 10, 10, 10));
        add(splitPane, BorderLayout.CENTER);

        startTcpBtn.addActionListener(e -> {
            if (onStartTcp != null) {
                onStartTcp.run();
            } else {
                setTcpRunning(true);
                appendLog("TCP server started on port 5000.");
            }
        });
        stopTcpBtn.addActionListener(e -> {
            if (onStopTcp != null) {
                onStopTcp.run();
            } else {
                setTcpRunning(false);
                appendLog("TCP server stopped.");
            }
        });
        startUdpBtn.addActionListener(e -> {
            if (onStartUdp != null) {
                onStartUdp.run();
            } else {
                setUdpRunning(true);
                appendLog("UDP server started on port 5001.");
            }
        });
        stopUdpBtn.addActionListener(e -> {
            if (onStopUdp != null) {
                onStopUdp.run();
            } else {
                setUdpRunning(false);
                appendLog("UDP server stopped.");
            }
        });

        clientManager.setOnClientListChanged(this::updateClientTable);
    }

    public void setTcpActions(Runnable onStart, Runnable onStop) {
        this.onStartTcp = onStart;
        this.onStopTcp = onStop;
    }

    public void setUdpActions(Runnable onStart, Runnable onStop) {
        this.onStartUdp = onStart;
        this.onStopUdp = onStop;
    }

    public void setTcpRunning(boolean running) {
        SwingUtilities.invokeLater(() -> {
            tcpStatusLabel.setText("TCP (5000): " + (running ? "RUNNING" : "STOPPED"));
            tcpStatusLabel.setForeground(running ? new Color(0, 140, 0) : Color.RED);
            startTcpBtn.setEnabled(!running);
            stopTcpBtn.setEnabled(running);
        });
    }

    public void setUdpRunning(boolean running) {
        SwingUtilities.invokeLater(() -> {
            udpStatusLabel.setText("UDP (5001): " + (running ? "RUNNING" : "STOPPED"));
            udpStatusLabel.setForeground(running ? new Color(0, 140, 0) : Color.RED);
            startUdpBtn.setEnabled(!running);
            stopUdpBtn.setEnabled(running);
        });
    }

    public void updateClientTable(List<Client> clients) {
        SwingUtilities.invokeLater(() -> {
            clientTableModel.setRowCount(0);
            for (Client c : clients) {
                clientTableModel.addRow(new Object[]{
                    c.getUsername(), c.getIpAddress(), c.getPort(), c.getProtocol()
                });
            }
        });
    }

    public void appendLog(String message) {
        String time = LocalTime.now().format(TIME_FMT);
        SwingUtilities.invokeLater(() -> {
            logArea.append("[" + time + "] " + message + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }
}