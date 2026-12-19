package test;

import client.ChatClient;
import client.TCPClient;
import common.MessageParser;
import common.MessageType;
import model.ProtocolMessage;
import server.TCPServer;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

/**
 * Standalone verification suite for T8: multi-client TCP chat, 1-client guard,
 * special character escaping, graceful & abrupt disconnects, history, and server restart.
 */
public class TCPIntegrationTest {
    private static final long TIMEOUT_MS = 3000;

    private static final class RecordingClient {
        final TCPClient client = new TCPClient();
        final BlockingQueue<ProtocolMessage> inbox = new LinkedBlockingQueue<>();
        final BlockingQueue<String> errors = new LinkedBlockingQueue<>();
        final CountDownLatch disconnectedLatch = new CountDownLatch(1);
        final AtomicInteger disconnectCount = new AtomicInteger(0);

        RecordingClient() {
            client.setMessageListener(new ChatClient.MessageListener() {
                @Override
                public void onMessageReceived(ProtocolMessage message) {
                    inbox.offer(message);
                }

                @Override
                public void onDisconnected(String reason) {
                    disconnectCount.incrementAndGet();
                    disconnectedLatch.countDown();
                }

                @Override
                public void onError(String error) {
                    errors.offer(error);
                }
            });
        }

        void connect(int port) throws IOException {
            client.connect("127.0.0.1", port);
        }

        ProtocolMessage awaitMessage(Predicate<ProtocolMessage> matcher, String label) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT_MS);
            while (true) {
                long remainingNs = deadline - System.nanoTime();
                if (remainingNs <= 0) {
                    throw new AssertionError("Timed out waiting for: " + label);
                }
                ProtocolMessage msg = inbox.poll(remainingNs, TimeUnit.NANOSECONDS);
                if (msg == null) {
                    throw new AssertionError("Timed out waiting for: " + label);
                }
                if (matcher.test(msg)) {
                    return msg;
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        int port = findFreePort();
        TCPServer server = new TCPServer(port);
        try {
            server.start();
            assertTrue(server.isRunning(), "Server should be running after start()");
            assertEq(port, server.getPort(), "Server bound port");

            // 1. Connect Client 1 (alice) and verify 1-client send guard
            RecordingClient alice = new RecordingClient();
            alice.connect(port);
            alice.client.send(MessageParser.register("alice", "pass1"));
            ProtocolMessage aliceAuth = alice.awaitMessage(
                    m -> m.getType() == MessageType.AUTH_RESPONSE,
                    "alice AUTH_RESPONSE"
            );
            assertEq(Arrays.asList("OK", "1", "alice"), MessageParser.parseFields(aliceAuth), "alice auth fields");

            alice.client.send(MessageParser.chat(1, "alice", 0L, "Anyone there?"));
            ProtocolMessage soloNotice = alice.awaitMessage(
                    m -> m.getType() == MessageType.SYSTEM
                            && m.getData().contains("no other clients are connected"),
                    "1-client send guard SYSTEM notice"
            );
            assertTrue(soloNotice != null, "1-client notice received");

            // 2. Reject duplicate register and duplicate active login
            RecordingClient dup = new RecordingClient();
            dup.connect(port);
            dup.client.send(MessageParser.register("alice", "other"));
            ProtocolMessage dupReg = dup.awaitMessage(
                    m -> m.getType() == MessageType.AUTH_RESPONSE,
                    "duplicate register response"
            );
            assertEq("FAIL", MessageParser.parseFields(dupReg).get(0), "duplicate register FAIL");

            dup.client.send(MessageParser.login("alice", "pass1"));
            ProtocolMessage dupLogin = dup.awaitMessage(
                    m -> m.getType() == MessageType.AUTH_RESPONSE,
                    "duplicate active login response"
            );
            assertEq("FAIL", MessageParser.parseFields(dupLogin).get(0), "duplicate active login FAIL");
            dup.client.disconnect();

            // 3. Connect Clients 2 & 3 (3 simultaneous clients) and broadcast tricky message
            RecordingClient bob = new RecordingClient();
            bob.connect(port);
            bob.client.send(MessageParser.register("bob", "pass2"));
            bob.awaitMessage(m -> m.getType() == MessageType.AUTH_RESPONSE, "bob auth");

            RecordingClient carol = new RecordingClient();
            carol.connect(port);
            carol.client.send(MessageParser.register("carol", "pass3"));
            carol.awaitMessage(m -> m.getType() == MessageType.AUTH_RESPONSE, "carol auth");

            ProtocolMessage users3 = carol.awaitMessage(
                    m -> m.getType() == MessageType.USER_LIST,
                    "3-client USER_LIST"
            );
            assertEq(Arrays.asList("alice", "bob", "carol"), MessageParser.parseFields(users3), "3 online users");

            String tricky = "Hello | team \\ slash\nsecond line";
            alice.client.send(MessageParser.chat(1, "alice", 0L, tricky));

            for (RecordingClient rc : Arrays.asList(alice, bob, carol)) {
                ProtocolMessage chat = rc.awaitMessage(
                        m -> m.getType() == MessageType.CHAT,
                        "tricky CHAT broadcast"
                );
                List<String> fields = MessageParser.parseFields(chat);
                assertEq("alice", fields.get(1), "CHAT senderName");
                assertEq(tricky, fields.get(3), "CHAT unescaped content");
            }

            bob.client.send(MessageParser.chat(2, "bob", 0L, "Loud and clear!"));
            for (RecordingClient rc : Arrays.asList(alice, bob, carol)) {
                ProtocolMessage chat = rc.awaitMessage(
                        m -> m.getType() == MessageType.CHAT
                                && MessageParser.parseFields(m).get(1).equals("bob"),
                        "bob CHAT broadcast"
                );
                assertEq("Loud and clear!", MessageParser.parseFields(chat).get(3), "bob CHAT content");
            }

            // 4. Graceful disconnect of carol while alice and bob continue
            carol.client.disconnect();
            assertTrue(carol.disconnectedLatch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS), "carol disconnect callback");
            assertEq(1, carol.disconnectCount.get(), "carol disconnect notified once");

            for (RecordingClient rc : Arrays.asList(alice, bob)) {
                ProtocolMessage left = rc.awaitMessage(
                        m -> m.getType() == MessageType.SYSTEM && m.getData().contains("carol left"),
                        "carol left SYSTEM notice"
                );
                assertTrue(left != null, "carol left notice");
            }

            // 5. Abrupt raw socket drop of dave without DISCONNECT frame
            Socket rawDave = new Socket("127.0.0.1", port);
            BufferedWriter daveOut = new BufferedWriter(new OutputStreamWriter(rawDave.getOutputStream(), StandardCharsets.UTF_8));
            BufferedReader daveIn = new BufferedReader(new InputStreamReader(rawDave.getInputStream(), StandardCharsets.UTF_8));
            daveOut.write(MessageParser.serialize(MessageParser.register("dave", "pass4")) + "\n");
            daveOut.flush();
            String daveAuthLine = daveIn.readLine();
            assertTrue(daveAuthLine != null && daveAuthLine.startsWith("AUTH_RESPONSE|OK|"), "dave registered");

            alice.awaitMessage(
                    m -> m.getType() == MessageType.SYSTEM && m.getData().contains("dave joined"),
                    "dave joined notice"
            );
            rawDave.close(); // abrupt drop without DISCONNECT

            for (RecordingClient rc : Arrays.asList(alice, bob)) {
                rc.awaitMessage(
                        m -> m.getType() == MessageType.SYSTEM && m.getData().contains("dave left"),
                        "dave abrupt disconnect notice"
                );
            }

            // Remaining clients still chat fine
            alice.client.send(MessageParser.chat(1, "alice", 0L, "Still working after drops"));
            ProtocolMessage afterDrop = bob.awaitMessage(
                    m -> m.getType() == MessageType.CHAT
                            && MessageParser.parseFields(m).get(3).equals("Still working after drops"),
                    "chat after abrupt drop"
            );
            assertTrue(afterDrop != null, "post-drop chat delivered");

            // 6. History replay when a new client (eve) logs in
            RecordingClient eve = new RecordingClient();
            eve.connect(port);
            eve.client.send(MessageParser.register("eve", "pass5"));
            eve.awaitMessage(m -> m.getType() == MessageType.AUTH_RESPONSE, "eve auth");
            ProtocolMessage historyItem = eve.awaitMessage(
                    m -> m.getType() == MessageType.HISTORY
                            && MessageParser.parseFields(m).get(4).equals(tricky),
                    "eve HISTORY replay"
            );
            assertTrue(historyItem != null, "history item replayed");

            assertTrue(alice.errors.isEmpty() && bob.errors.isEmpty() && eve.errors.isEmpty(), "no parse errors");

            // 7. Server stop and clean restart
            server.stop();
            assertTrue(!server.isRunning(), "Server stopped");
            assertTrue(alice.disconnectedLatch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS), "alice notified on server stop");
            assertTrue(bob.disconnectedLatch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS), "bob notified on server stop");
            assertTrue(eve.disconnectedLatch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS), "eve notified on server stop");

            server.start();
            assertTrue(server.isRunning(), "Server restarted cleanly");
            RecordingClient postRestart = new RecordingClient();
            postRestart.connect(port);
            postRestart.client.send(MessageParser.login("alice", "pass1"));
            ProtocolMessage restartAuth = postRestart.awaitMessage(
                    m -> m.getType() == MessageType.AUTH_RESPONSE,
                    "post-restart login"
            );
            assertEq("OK", MessageParser.parseFields(restartAuth).get(0), "post-restart login OK");
            postRestart.client.disconnect();

            System.out.println("ALL T8 TCP INTEGRATION TESTS PASSED!");
        } finally {
            server.stop();
        }
    }

    private static int findFreePort() throws IOException {
        try (ServerSocket ss = new ServerSocket(0)) {
            return ss.getLocalPort();
        }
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
