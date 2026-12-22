package client.gui;

import client.ChatClient;
import common.MessageParser;
import model.ProtocolMessage;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;

public class ChatFrame extends JFrame {
    private final ChatClient chatClient;
    private final int userId;
    private final String username;

    private final JLabel statusLabel;
    private final JTextArea chatArea;
    private final DefaultListModel<String> onlineUsersModel;
    private final JTextField messageInputField;
    private final JButton sendButton;
    private final JButton disconnectButton;

    private final SimpleDateFormat timeFormatter = new SimpleDateFormat("HH:mm");
    private boolean manualDisconnect = false;

    public ChatFrame(ChatClient chatClient, int userId, String username) {
        this(chatClient, userId, username, Collections.emptyList());
    }

    public ChatFrame(ChatClient chatClient, int userId, String username, List<ProtocolMessage> initialMessages) {
        this.chatClient = chatClient;
        this.userId = userId;
        this.username = username;

        setTitle("Java Chat Room - " + username + " [" + chatClient.getProtocol() + "]");
        setSize(760, 520);
        setMinimumSize(new Dimension(600, 400));
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setLocationRelativeTo(null);

        JPanel rootPanel = new JPanel(new BorderLayout(10, 10));
        rootPanel.setBorder(new EmptyBorder(10, 12, 10, 12));

        // --- TOP BAR: User info, Protocol, Connection Status & Disconnect ---
        JPanel topPanel = new JPanel(new BorderLayout(10, 0));
        topPanel.setBorder(new EmptyBorder(4, 6, 8, 6));

        JLabel userInfoLabel = new JLabel("User: " + username + "  |  Protocol: " + chatClient.getProtocol());
        userInfoLabel.setFont(new Font("SansSerif", Font.BOLD, 14));

        JPanel rightTopPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
        statusLabel = new JLabel("● Connected");
        statusLabel.setForeground(new Color(0, 140, 60));
        statusLabel.setFont(new Font("SansSerif", Font.BOLD, 13));

        disconnectButton = new JButton("Disconnect");
        rightTopPanel.add(statusLabel);
        rightTopPanel.add(disconnectButton);

        topPanel.add(userInfoLabel, BorderLayout.WEST);
        topPanel.add(rightTopPanel, BorderLayout.EAST);
        rootPanel.add(topPanel, BorderLayout.NORTH);

        // --- CENTER: Main Chat Display Area ---
        chatArea = new JTextArea();
        chatArea.setEditable(false);
        chatArea.setLineWrap(true);
        chatArea.setWrapStyleWord(true);
        chatArea.setFont(new Font("SansSerif", Font.PLAIN, 14));
        chatArea.setMargin(new Insets(8, 10, 8, 10));

        JScrollPane chatScrollPane = new JScrollPane(chatArea);
        chatScrollPane.setBorder(new TitledBorder("Public Chat Room"));
        rootPanel.add(chatScrollPane, BorderLayout.CENTER);

        // --- RIGHT: Online Users Panel ---
        onlineUsersModel = new DefaultListModel<>();
        JList<String> onlineUsersList = new JList<>(onlineUsersModel);
        onlineUsersList.setFont(new Font("SansSerif", Font.PLAIN, 13));

        JScrollPane usersScrollPane = new JScrollPane(onlineUsersList);
        usersScrollPane.setPreferredSize(new Dimension(180, 0));
        usersScrollPane.setBorder(new TitledBorder("Online Users"));
        rootPanel.add(usersScrollPane, BorderLayout.EAST);

        // --- BOTTOM: Message Input & Send Button ---
        JPanel bottomPanel = new JPanel(new BorderLayout(8, 0));
        messageInputField = new JTextField();
        messageInputField.setFont(new Font("SansSerif", Font.PLAIN, 14));
        sendButton = new JButton("Send");
        sendButton.setFont(new Font("SansSerif", Font.BOLD, 13));
        sendButton.setPreferredSize(new Dimension(95, 34));

        bottomPanel.add(messageInputField, BorderLayout.CENTER);
        bottomPanel.add(sendButton, BorderLayout.EAST);
        rootPanel.add(bottomPanel, BorderLayout.SOUTH);

        add(rootPanel);

        // Wire incoming network events FIRST
        attachListener();

        // Replay any messages (USER_LIST, HISTORY, SYSTEM) that arrived right after login
        if (initialMessages != null) {
            synchronized (initialMessages) {
                for (ProtocolMessage msg : initialMessages) {
                    processIncomingMessage(msg);
                }
                initialMessages.clear();
            }
        }
        updateSendAvailability();

        // Wire UI actions
        sendButton.addActionListener(e -> sendChatMessage());
        messageInputField.addActionListener(e -> sendChatMessage());
        disconnectButton.addActionListener(e -> handleDisconnect());

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                handleDisconnect();
            }
        });
    }

    private void attachListener() {
        chatClient.setMessageListener(new ChatClient.MessageListener() {
            @Override
            public void onMessageReceived(ProtocolMessage message) {
                SwingUtilities.invokeLater(() -> processIncomingMessage(message));
            }

            @Override
            public void onDisconnected(String reason) {
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setText("● Disconnected");
                    statusLabel.setForeground(Color.RED);
                    sendButton.setEnabled(false);
                    messageInputField.setEnabled(false);

                    if (!manualDisconnect) {
                        JOptionPane.showMessageDialog(
                                ChatFrame.this,
                                "Connection to server lost: " + reason,
                                "Disconnected",
                                JOptionPane.WARNING_MESSAGE
                        );
                        new ProtocolSelectionFrame().setVisible(true);
                        dispose();
                    }
                });
            }

            @Override
            public void onError(String error) {
                SwingUtilities.invokeLater(() -> appendLine("[Error] " + error));
            }
        });
    }

    private void processIncomingMessage(ProtocolMessage message) {
        List<String> fields = MessageParser.parseFields(message);

        switch (message.getType()) {
            case CHAT:
                if (fields.size() >= 4) {
                    String sender = fields.get(1);
                    String timeStr = formatTimestamp(fields.get(2));
                    String content = fields.get(3);
                    appendLine("[" + timeStr + "] " + sender + ": " + content);
                }
                break;

            case HISTORY:
                if (fields.size() >= 5) {
                    String sender = fields.get(2);
                    String timeStr = formatTimestamp(fields.get(3));
                    String content = fields.get(4);
                    appendLine("[" + timeStr + "] " + sender + ": " + content);
                }
                break;

            case USER_LIST:
                onlineUsersModel.clear();
                for (String user : fields) {
                    if (!user.trim().isEmpty()) {
                        onlineUsersModel.addElement(user);
                    }
                }
                updateSendAvailability();
                break;

            case SYSTEM:
                if (!fields.isEmpty()) {
                    appendLine("*** " + fields.get(0) + " ***");
                }
                break;

            default:
                break;
        }
    }

    private void sendChatMessage() {
        if (onlineUsersModel.getSize() < 2) {
            appendLine("*** Cannot send message: waiting for other clients to connect. ***");
            return;
        }
        String text = messageInputField.getText().trim();
        if (text.isEmpty()) {
            return;
        }

        try {
            ProtocolMessage chatMsg = MessageParser.chat(userId, username, System.currentTimeMillis(), text);
            chatClient.send(chatMsg);
            messageInputField.setText("");
            messageInputField.requestFocusInWindow();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Could not send message: " + ex.getMessage(), "Send Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void updateSendAvailability() {
        boolean canSend = onlineUsersModel.getSize() >= 2;
        sendButton.setEnabled(canSend);
        sendButton.setToolTipText(canSend ? "Send message" : "At least 2 connected users required to chat");
    }

    private void handleDisconnect() {
        manualDisconnect = true;
        try {
            if (chatClient.isConnected()) {
                chatClient.send(MessageParser.disconnect(username));
            }
        } catch (IOException ignored) {
        }
        chatClient.disconnect();

        ProtocolSelectionFrame selectionFrame = new ProtocolSelectionFrame();
        selectionFrame.setVisible(true);
        dispose();
    }

    private void appendLine(String line) {
        chatArea.append(line + "\n");
        chatArea.setCaretPosition(chatArea.getDocument().getLength());
    }

    private String formatTimestamp(String millisText) {
        try {
            long millis = Long.parseLong(millisText);
            return timeFormatter.format(new Date(millis));
        } catch (NumberFormatException e) {
            return "--:--";
        }
    }
}
