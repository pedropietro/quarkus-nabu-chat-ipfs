package io.github.pedropietro.nabuchat.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.libp2p.core.crypto.PrivKey;
import io.libp2p.crypto.keys.Ed25519Kt;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ChatRoomTest {

    private TestNodes.Node alice;
    private TestNodes.Node bob;
    private TestNodes.Node carol;
    private final List<ChatMessage> aliceInbox = new CopyOnWriteArrayList<>();
    private final List<ChatMessage> bobInbox = new CopyOnWriteArrayList<>();
    private final List<ChatMessage> carolInbox = new CopyOnWriteArrayList<>();
    private ChatRoom aliceRoom;
    private ChatRoom bobRoom;
    private ChatRoom carolRoom;

    @BeforeEach
    void startThreeNodes() {
        alice = TestNodes.start();
        bob = TestNodes.start();
        carol = TestNodes.start();
        // Alice connects to Bob before Bob joins the room, as happens while a node is starting.
        aliceRoom = room(alice, aliceInbox);
        alice.connect(bob);
        bobRoom = room(bob, bobInbox);
        carolRoom = room(carol, carolInbox);
        carol.connect(bob);
        awaitTrue(() -> aliceRoom.roomPeers().contains(peerId(bob))
                && carolRoom.roomPeers().contains(peerId(bob))
                && bobRoom.roomPeers().containsAll(List.of(peerId(alice), peerId(carol))), "room peers");
    }

    private static ChatRoom room(TestNodes.Node node, List<ChatMessage> inbox) {
        return new ChatRoom(node.ipfs().node, node.key(), inbox::add, Clock.systemUTC(), Duration.ofMillis(500));
    }

    @AfterEach
    void stop() throws Exception {
        for (AutoCloseable c : new AutoCloseable[] { aliceRoom, bobRoom, carolRoom, alice, bob, carol }) {
            if (c != null) {
                c.close();
            }
        }
    }

    @Test
    void deliversSignedMessagesToEveryPeerInTheRoom() {
        ChatMessage sent = aliceRoom.send("alice", "olá, rede").join();

        awaitTrue(() -> count(carolInbox, "olá, rede") == 1 && count(bobInbox, "olá, rede") == 1, "delivery");
        ChatMessage received = carolInbox.getFirst();
        assertEquals(sent.id(), received.id());
        assertEquals(peerId(alice), received.peerId());
        assertEquals(Optional.of("alice"), received.nickname());
        assertEquals(sent.sentAt(), received.sentAt());
        assertTrue(sent.own());
        assertFalse(received.own());
        assertTrue(aliceInbox.isEmpty(), "own messages are not echoed back");
    }

    @Test
    void deliversEachMessageOnceEvenWithRedundantPaths() throws InterruptedException {
        alice.connect(carol); // a triangle: every relayed message also has a direct path
        awaitTrue(() -> aliceRoom.roomPeers().contains(peerId(carol))
                && carolRoom.roomPeers().contains(peerId(alice)), "triangle");

        for (int i = 0; i < 5; i++) {
            bobRoom.send(null, "mensagem " + i).join();
        }

        awaitTrue(() -> count(aliceInbox, "mensagem ") == 5 && count(carolInbox, "mensagem ") == 5, "delivery");
        Thread.sleep(1_000); // give duplicates a chance to arrive
        assertEquals(5, count(aliceInbox, "mensagem "));
        assertEquals(5, count(carolInbox, "mensagem "));
        assertTrue(carolInbox.stream().allMatch(m -> m.nickname().isEmpty()));
    }

    @Test
    void relaysMessagesToPeersTheAuthorIsNotConnectedTo() throws Exception {
        try (TestNodes.Node dave = TestNodes.start()) {
            List<ChatMessage> daveInbox = new CopyOnWriteArrayList<>();
            try (ChatRoom daveRoom = room(dave, daveInbox)) {
                dave.connect(carol);
                awaitTrue(() -> carolRoom.roomPeers().contains(peerId(dave)), "dave in room");
                // Alice only knows Bob and Carol: Dave joined through Carol.
                awaitTrue(() -> !aliceRoom.roomPeers().contains(peerId(dave)), "alice not linked to dave");

                aliceRoom.send(null, "para todos").join();

                awaitTrue(() -> count(daveInbox, "para todos") == 1, "relayed delivery");
                assertEquals(peerId(alice), daveInbox.getFirst().peerId());
            }
        }
    }

    @Test
    void rejectsForgedOrTamperedMessages() {
        String genuine = envelope(alice.key(), peerId(alice), "oi");
        assertTrue(aliceRoom.verify(bytes(genuine)).isPresent());

        String tampered = genuine.replace("\"text\":\"oi\"", "\"text\":\"tchau\"");
        assertTrue(aliceRoom.verify(bytes(tampered)).isEmpty(), "text changed after signing");

        PrivKey mallory = Ed25519Kt.generateEd25519KeyPair().getFirst();
        String impostor = envelope(mallory, peerId(alice), "sou a alice");
        assertTrue(aliceRoom.verify(bytes(impostor)).isEmpty(), "key does not match the claimed Peer ID");

        assertTrue(aliceRoom.verify(bytes("not json")).isEmpty());
    }

    @Test
    void rejectsInvalidMessagesBeforeSending() {
        assertThrows(IllegalArgumentException.class, () -> aliceRoom.send("a", " "));
        assertThrows(IllegalArgumentException.class,
                () -> aliceRoom.send("a", "x".repeat(ChatLimits.MAX_TEXT_LENGTH + 1)));
        assertThrows(IllegalArgumentException.class,
                () -> aliceRoom.send("n".repeat(ChatLimits.MAX_NICKNAME_LENGTH + 1), "oi"));
    }

    /** Builds an envelope signed by {@code key} that claims to come from {@code from}. */
    private static String envelope(PrivKey key, String from, String text) {
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        var signed = new ChatEnvelope.Signed(ChatEnvelope.Signed.DOMAIN, ChatEnvelope.VERSION, "id-1", from, null, text,
                1L);
        String sig = java.util.Base64.getEncoder().encodeToString(key.sign(json.writeValueAsBytes(signed)));
        String pub = java.util.Base64.getEncoder()
                .encodeToString(io.libp2p.core.crypto.KeyKt.marshalPublicKey(key.publicKey()));
        return json.writeValueAsString(new ChatEnvelope(ChatEnvelope.VERSION, "id-1", from, pub, null, text, 1L, sig, 0));
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static String peerId(TestNodes.Node node) {
        return node.ipfs().node.getPeerId().toBase58();
    }

    private static long count(List<ChatMessage> inbox, String prefix) {
        return inbox.stream().filter(m -> m.text().startsWith(prefix)).count();
    }

    static void awaitTrue(BooleanSupplier condition, String what) {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
        }
        throw new AssertionError("Timed out waiting for " + what);
    }
}
