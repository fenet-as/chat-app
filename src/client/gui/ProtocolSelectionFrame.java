package client.gui;

import client.ChatClient;
import client.TCPClient;
import client.UDPClient; 

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

public class ProtocolSelectionFrame extends JFrame {
    private final JTextField hostField;
    private final JTextField tcpPortField;
    private final JTextField udpPortField;
    private final JButton tcpButton;
    private final JButton udpButton;

    public ProtocolSelectionFrame() {
        setTitle("Java Chat - Select Protocol");
        setSize(420, 280);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);
        setResizable(false);

        JPanel mainPanel = new JPanel(new BorderLayout(10, 15));
        mainPanel.setBorder(new EmptyBorder(20, 25, 20, 25));

        JLabel titleLabel = new JLabel("Choose Network Protocol", SwingConstants.CENTER);
        titleLabel.setFont(new Font("SansSerif", Font.BOLD, 18));
        mainPanel.add(titleLabel, BorderLayout.NORTH);

        JPanel formPanel = new JPanel(new GridLayout(3, 2, 10, 10));
        formPanel.add(new JLabel("Server IP Address:"));
        hostField = new JTextField("127.0.0.1");
        formPanel.add(hostField);

        formPanel.add(new JLabel("TCP Port:"));
        tcpPortField = new JTextField("5000");
        formPanel.add(tcpPortField);

        formPanel.add(new JLabel("UDP Port:"));
        udpPortField = new JTextField("5001");
        formPanel.add(udpPortField);

        mainPanel.add(formPanel, BorderLayout.CENTER);

        JPanel buttonPanel = new JPanel(new GridLayout(1, 2, 15, 0));
        tcpButton = new JButton("Connect via TCP");
        udpButton = new JButton("Connect via UDP");
        tcpButton.setFont(new Font("SansSerif", Font.BOLD, 13));
        udpButton.setFont(new Font("SansSerif", Font.BOLD, 13));

        buttonPanel.add(tcpButton);
        buttonPanel.add(udpButton);
        mainPanel.add(buttonPanel, BorderLayout.SOUTH);

        add(mainPanel);

        tcpButton.addActionListener(e -> connectAndProceed("TCP"));
        udpButton.addActionListener(e -> connectAndProceed("UDP"));
    }

    private void connectAndProceed(String protocol) {
        String host = hostField.getText().trim();
        if (host.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Please enter a server IP address.", "Input Error", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int port;
        try {
            port = Integer.parseInt((protocol.equals("TCP") ? tcpPortField : udpPortField).getText().trim());
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Port must be a valid number.", "Input Error", JOptionPane.WARNING_MESSAGE);
            return;
        }

        tcpButton.setEnabled(false);
        udpButton.setEnabled(false);

        // Connect on a background thread so the UI never freezes
        new Thread(() -> {
            try {
                ChatClient client;
                if ("TCP".equals(protocol)) {
                    client = new TCPClient();
                } else {
                    client = new UDPClient();
                }

                client.connect(host, port);

                SwingUtilities.invokeLater(() -> {
                    LoginFrame loginFrame = new LoginFrame(client);
                    loginFrame.setVisible(true);
                    dispose();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    tcpButton.setEnabled(true);
                    udpButton.setEnabled(true);
                    JOptionPane.showMessageDialog(
                            this,
                            "Failed to connect via " + protocol + ":\n" + ex.getMessage(),
                            "Connection Error",
                            JOptionPane.ERROR_MESSAGE
                    );
                });
            }
        }).start();
    }
}
