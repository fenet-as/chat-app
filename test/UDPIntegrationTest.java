
import client.UDPClient;
import common.MessageParser;
import common.MessageType;
import model.ProtocolMessage;
import server.BasicTCPCoordinator;
import server.UDPServer;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public class UDPIntegrationTest {

    public static void main(String[] args) throws Exception {

        BasicTCPCoordinator coordinator =
                new BasicTCPCoordinator();

        UDPServer server = new UDPServer(0, coordinator);

        UDPClient alice = new UDPClient();
        UDPClient bob = new UDPClient();

        CountDownLatch aliceAuth = new CountDownLatch(1);
        CountDownLatch bobAuth = new CountDownLatch(1);

        CountDownLatch aliceChat = new CountDownLatch(1);
        CountDownLatch bobChat = new CountDownLatch(1);

        AtomicReference<String> error = new AtomicReference<>();

        try {
            server.start();

            int port = server.getPort();

            alice.setMessageListener(new UDPClient.MessageListener() {
                @Override
                public void onMessageReceived(ProtocolMessage message) {
                    List<String> fields =
                            MessageParser.parseFields(message);

                    if (message.getType() == MessageType.AUTH_RESPONSE
                            && fields.size() >= 1
                            && "OK".equals(fields.get(0))) {
                        aliceAuth.countDown();
                    }

                    if (message.getType() == MessageType.CHAT
                            && fields.size() >= 4
                            && "Hello from Alice".equals(fields.get(3))) {
                        aliceChat.countDown();
                    }
                }

                @Override
                public void onDisconnected(String reason) {
                    System.out.println("Alice: " + reason);
                }

                @Override
                public void onError(String message) {
                    error.compareAndSet(null, message);
                }
            });

            bob.setMessageListener(new UDPClient.MessageListener() {
                @Override
                public void onMessageReceived(ProtocolMessage message) {
                    List<String> fields =
                            MessageParser.parseFields(message);

                    if (message.getType() == MessageType.AUTH_RESPONSE
                            && fields.size() >= 1
                            && "OK".equals(fields.get(0))) {
                        bobAuth.countDown();
                    }

                    if (message.getType() == MessageType.CHAT
                            && fields.size() >= 4
                            && "Hello from Alice".equals(fields.get(3))) {
                        bobChat.countDown();
                    }
                }

                @Override
                public void onDisconnected(String reason) {
                    System.out.println("Bob: " + reason);
                }

                @Override
                public void onError(String message) {
                    error.compareAndSet(null, message);
                }
            });

            alice.connect("127.0.0.1", port);
            bob.connect("127.0.0.1", port);

            alice.send(MessageParser.register("Alice", "alice123"));
            bob.send(MessageParser.register("Bob", "bob123"));

            if (!aliceAuth.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("Alice authentication failed");
            }

            if (!bobAuth.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("Bob authentication failed");
            }

            System.out.println("Both clients authenticated successfully.");

            alice.send(MessageParser.build(
                    MessageType.CHAT,
                    "0",
                    "Alice",
                    String.valueOf(System.currentTimeMillis()),
                    "Hello from Alice"
            ));

            if (!aliceChat.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError(
                        "Alice did not receive her own message"
                );
            }

            if (!bobChat.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError(
                        "Bob did not receive Alice's message"
                );
            }

            if (error.get() != null) {
                throw new AssertionError(error.get());
            }

            System.out.println("Alice received the chat message.");
            System.out.println("Bob received the chat message.");
            System.out.println("UDP INTEGRATION TEST PASSED!");

        } finally {
            alice.disconnect();
            bob.disconnect();
            server.stop();
        }
    }
}
