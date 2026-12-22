package test;

import client.ChatClient;
import client.TCPClient;
import client.UDPClient;
import common.MessageParser;
import common.MessageType;
import model.Client;
import model.ProtocolMessage;
import server.CentralServerCoordinator;
import server.ClientManager;
import server.MessageBroadcaster;
import server.TCPServer;
import server.UDPServer;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * End-to-end integration test verifying TCP + UDP cross-protocol communication,
 * ClientManager tracking, MessageBroadcaster delivery, 1-client guard, and independent disconnects.
 */
public class CrossProtocolIntegrationTest {

    public static void main(String[] args) throws Exception {
        ClientManager clientManager = new ClientManager();
        MessageBroadcaster broadcaster = new MessageBroadcaster(clientManager);
        CentralServerCoordinator coordinator = CentralServerCoordinator.createInMemory(clientManager, broadcaster);

        TCPServer tcpServer = new TCPServer(0, coordinator);
        UDPServer udpServer = new UDPServer(0, coordinator);

        broadcaster.setTcpBroadcastHandler(raw -> tcpServer.broadcast(MessageParser.parse(raw)));
        broadcaster.setUdpBroadcastHandler(raw -> udpServer.broadcast(MessageParser.parse(raw)));

        tcpServer.start();
        udpServer.start();

        int tcpPort = tcpServer.getPort();
        int udpPort = udpServer.getPort();

        try {
            BlockingQueue<ProtocolMessage> qTcp1 = new LinkedBlockingQueue<>();
            BlockingQueue<ProtocolMessage> qTcp2 = new LinkedBlockingQueue<>();
            BlockingQueue<ProtocolMessage> qUdp1 = new LinkedBlockingQueue<>();
            BlockingQueue<ProtocolMessage> qUdp2 = new LinkedBlockingQueue<>();

            TCPClient tcp1 = new TCPClient();
            tcp1.setMessageListener(listener(qTcp1));
            tcp1.connect("127.0.0.1", tcpPort);
            tcp1.send(MessageParser.register("tcp_alice", "pass1"));
            assertAuthOk(qTcp1, "tcp_alice");

            // 1. Verify 1-client send guard
            tcp1.send(MessageParser.chat(1, "tcp_alice", 0L, "Hello?"));
            ProtocolMessage guardNotice = pollUntil(
                    qTcp1,
                    m -> m.getType() == MessageType.SYSTEM && m.getData().contains("no other clients"),
                    "1-client guard"
            );
            assertTrue(guardNotice != null, "1-client guard received");

            // 2. Connect 2nd TCP client and 2 UDP clients (4 mixed clients total)
            TCPClient tcp2 = new TCPClient();
            tcp2.setMessageListener(listener(qTcp2));
            tcp2.connect("127.0.0.1", tcpPort);
            tcp2.send(MessageParser.register("tcp_bob", "pass2"));
            assertAuthOk(qTcp2, "tcp_bob");

            UDPClient udp1 = new UDPClient();
            udp1.setMessageListener(listener(qUdp1));
            udp1.connect("127.0.0.1", udpPort);
            udp1.send(MessageParser.register("udp_carol", "pass3"));
            assertAuthOk(qUdp1, "udp_carol");

            UDPClient udp2 = new UDPClient();
            udp2.setMessageListener(listener(qUdp2));
            udp2.connect("127.0.0.1", udpPort);
            udp2.send(MessageParser.register("udp_dave", "pass4"));
            assertAuthOk(qUdp2, "udp_dave");

            assertEq(4, clientManager.getClientCount(), "Total tracked clients");
            List<Client> tracked = clientManager.getAllClients();
            assertEq(4, tracked.size(), "ClientManager list size");
            assertEq(
                    "USER_LIST|tcp_alice|tcp_bob|udp_carol|udp_dave",
                    clientManager.buildUserListPayload(),
                    "Pipe-delimited USER_LIST payload"
            );

            // 3. TCP -> all 4 (TCP + UDP, including sender)
            String tcpText = "TCP | message\nline2";
            tcp1.send(MessageParser.chat(1, "tcp_alice", 0L, tcpText));
            for (BlockingQueue<ProtocolMessage> q : Arrays.asList(qTcp1, qTcp2, qUdp1, qUdp2)) {
                ProtocolMessage msg = pollUntil(
                        q,
                        m -> m.getType() == MessageType.CHAT
                                && MessageParser.parseFields(m).get(1).equals("tcp_alice"),
                        "TCP->all chat"
                );
                assertEq(tcpText, MessageParser.parseFields(msg).get(3), "TCP->all content");
            }

            // 4. UDP -> all 4 (TCP + UDP, including sender)
            String udpText = "UDP | reply!";
            udp1.send(MessageParser.chat(3, "udp_carol", 0L, udpText));
            for (BlockingQueue<ProtocolMessage> q : Arrays.asList(qTcp1, qTcp2, qUdp1, qUdp2)) {
                ProtocolMessage msg = pollUntil(
                        q,
                        m -> m.getType() == MessageType.CHAT
                                && MessageParser.parseFields(m).get(1).equals("udp_carol"),
                        "UDP->all chat"
                );
                assertEq(udpText, MessageParser.parseFields(msg).get(3), "UDP->all content");
            }

            // 5. Disconnect one TCP and one UDP client independently
            tcp2.disconnect();
            udp2.disconnect();
            Thread.sleep(200);
            assertEq(2, clientManager.getClientCount(), "Remaining clients after disconnects");

            // Remaining tcp1 and udp1 still communicate cleanly
            udp1.send(MessageParser.chat(3, "udp_carol", 0L, "Still connected!"));
            for (BlockingQueue<ProtocolMessage> q : Arrays.asList(qTcp1, qUdp1)) {
                ProtocolMessage msg = pollUntil(
                        q,
                        m -> m.getType() == MessageType.CHAT
                                && MessageParser.parseFields(m).get(3).equals("Still connected!"),
                        "post-disconnect cross-protocol chat"
                );
                assertTrue(msg != null, "post-disconnect chat delivered");
            }

            tcp1.disconnect();
            udp1.disconnect();
            System.out.println("ALL CROSS-PROTOCOL INTEGRATION TESTS PASSED!");
        } finally {
            tcpServer.stop();
            udpServer.stop();
        }
    }

    private static ChatClient.MessageListener listener(BlockingQueue<ProtocolMessage> q) {
        return new ChatClient.MessageListener() {
            @Override
            public void onMessageReceived(ProtocolMessage m) {
                q.offer(m);
            }

            @Override
            public void onDisconnected(String reason) {
            }

            @Override
            public void onError(String error) {
                throw new AssertionError("Unexpected client error: " + error);
            }
        };
    }

    private static void assertAuthOk(BlockingQueue<ProtocolMessage> q, String expectedUser) throws InterruptedException {
        ProtocolMessage auth = pollUntil(q, m -> m.getType() == MessageType.AUTH_RESPONSE, "AUTH_RESPONSE for " + expectedUser);
        List<String> fields = MessageParser.parseFields(auth);
        assertEq("OK", fields.get(0), "auth status");
        assertEq(expectedUser, fields.get(2), "auth username");
    }

    private static ProtocolMessage pollUntil(
            BlockingQueue<ProtocolMessage> q,
            Predicate<ProtocolMessage> matcher,
            String label
    ) throws InterruptedException {
        long end = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < end) {
            ProtocolMessage m = q.poll(200, TimeUnit.MILLISECONDS);
            if (m != null && matcher.test(m)) {
                return m;
            }
        }
        throw new AssertionError("Timed out waiting for: " + label);
    }

    private static void assertTrue(boolean condition, String label) {
        if (!condition) {
            throw new AssertionError("Assertion failed: " + label);
        }
    }

    private static void assertEq(Object expected, Object actual, String label) {
        if (!expected.equals(actual)) {
            throw new AssertionError(label + ": expected [" + expected + "] but got [" + actual + "]");
        }
    }
}
