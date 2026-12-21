package client.gui;

import client.ChatClient;
import common.MessageParser;
import common.MessageType;
import model.ProtocolMessage;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class LoginFrame extends JFrame {
    private final ChatClient chatClient;
    private final JTextField usernameField;
    private final JPasswordField passwordField;
    private final JButton loginButton;
    private final JButton registerNavButton;

    // Buffers messages (like initial USER_LIST or HISTORY) that arrive right after AUTH_RESPONSE
    private final List<ProtocolMessage> pendingMessages = Collections.synchronizedList(new ArrayList<>());
    private volatile boolean authenticated = false;

    public LoginFrame(ChatClient chatClient) {
        this.chatClient = chatClient;

        setTitle("Java Chat - Login (" + chatClient.getProtocol() + ")");
        setSize(400, 260);
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setLocationRelativeTo(null);
        setResizable(false);

        JPanel mainPanel = new JPanel(new BorderLayout(10, 15));
        mainPanel.setBorder(new EmptyBorder(20, 25, 20, 25));

        JLabel titleLabel = new JLabel("Sign In (" + chatClient.getProtocol() + ")", SwingConstants.CENTER);
        titleLabel.setFont(new Font("SansSerif", Font.BOLD, 17));
        mainPanel.add(titleLabel, BorderLayout.NORTH);

        JPanel formPanel = new JPanel(new GridLayout(2, 2, 10, 12));
        formPanel.add(new JLabel("Username:"));
        usernameField = new JTextField();
        formPanel.add(usernameField);

        formPanel.add(new JLabel("Password:"));
        passwordField = new JPasswordField();
        formPanel.add(passwordField);
        mainPanel.add(formPanel, BorderLayout.CENTER);

        JPanel buttonPanel = new JPanel(new GridLayout(1, 2, 12, 0));
        loginButton = new JButton("Login");
        registerNavButton = new JButton("Create Account");
        loginButton.setFont(new Font("SansSerif", Font.BOLD, 13));
        buttonPanel.add(loginButton);
        buttonPanel.add(registerNavButton);
        mainPanel.add(buttonPanel, BorderLayout.SOUTH);

        add(mainPanel);
        attachListener();

        loginButton.addActionListener(e -> attemptLogin());
        passwordField.addActionListener(e -> attemptLogin());

        registerNavButton.addActionListener(e -> {
            RegisterFrame registerFrame = new RegisterFrame(chatClient);
            registerFrame.setVisible(true);
            dispose();
        });

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                chatClient.disconnect();
                System.exit(0);
            }
        });
    }

    private void attachListener() {
        chatClient.setMessageListener(new ChatClient.MessageListener() {
            @Override
            public void onMessageReceived(ProtocolMessage message) {
                if (message.getType() == MessageType.AUTH_RESPONSE) {
                    List<String> fields = MessageParser.parseFields(message);
                    if (!fields.isEmpty() && "OK".equalsIgnoreCase(fields.get(0))) {
                        authenticated = true;
                    }
                    SwingUtilities.invokeLater(() -> handleAuthResponse(fields));
                } else if (authenticated) {
                    pendingMessages.add(message);
                }
            }

            @Override
            public void onDisconnected(String reason) {
                SwingUtilities.invokeLater(() -> {
                    JOptionPane.showMessageDialog(LoginFrame.this, "Disconnected from server: " + reason, "Disconnected", JOptionPane.WARNING_MESSAGE);
                    new ProtocolSelectionFrame().setVisible(true);
                    dispose();
                });
            }

            @Override
            public void onError(String error) {
                SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(LoginFrame.this, error, "Network Error", JOptionPane.ERROR_MESSAGE)
                );
            }
        });
    }

    private void attemptLogin() {
        String username = usernameField.getText().trim();
        String password = new String(passwordField.getPassword());

        if (username.isEmpty() || password.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Username and password are required.", "Validation Error", JOptionPane.WARNING_MESSAGE);
            return;
        }

        loginButton.setEnabled(false);
        registerNavButton.setEnabled(false);
        authenticated = false;
        pendingMessages.clear();

        try {
            chatClient.send(MessageParser.login(username, password));
        } catch (IOException ex) {
            loginButton.setEnabled(true);
            registerNavButton.setEnabled(true);
            JOptionPane.showMessageDialog(this, "Failed to send login request: " + ex.getMessage(), "Send Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void handleAuthResponse(List<String> fields) {
        loginButton.setEnabled(true);
        registerNavButton.setEnabled(true);

        if (!fields.isEmpty() && "OK".equalsIgnoreCase(fields.get(0))) {
            int userId = fields.size() > 1 ? Integer.parseInt(fields.get(1)) : 0;
            String username = fields.size() > 2 ? fields.get(2) : usernameField.getText().trim();

            ChatFrame chatFrame = new ChatFrame(chatClient, userId, username, pendingMessages);
            chatFrame.setVisible(true);
            dispose();
        } else {
            authenticated = false;
            pendingMessages.clear();
            String reason = fields.size() > 1 ? fields.get(1) : "Invalid username or password.";
            JOptionPane.showMessageDialog(this, reason, "Login Failed", JOptionPane.ERROR_MESSAGE);
        }
    }
}
