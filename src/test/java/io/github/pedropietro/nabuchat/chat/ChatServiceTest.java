package io.github.pedropietro.nabuchat.chat;

import static io.github.pedropietro.nabuchat.chat.ChatRoomTest.awaitTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pedropietro.nabuchat.discovery.PeerDiscovery;
import io.quarkiverse.ipfs.runtime.IpfsNodeInfo;
import io.quarkus.test.junit.QuarkusTest;
import io.smallrye.mutiny.subscription.Cancellable;
import jakarta.inject.Inject;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.peergos.EmbeddedIpfs;

@QuarkusTest
class ChatServiceTest {

    @Inject
    ChatService chat;

    @Inject
    PeerDiscovery discovery;

    @Inject
    IpfsNodeInfo nodeInfo;

    @Inject
    EmbeddedIpfs ipfs;

    @Test
    void chatsWithAPeerConnectedByMultiaddr() throws Exception {
        List<ChatMessage> seenByApp = new CopyOnWriteArrayList<>();
        Cancellable subscription = chat.messages().subscribe().with(seenByApp::add);
        List<ChatMessage> seenByPeer = new CopyOnWriteArrayList<>();
        try (TestNodes.Node peer = TestNodes.start();
                ChatRoom peerRoom = new ChatRoom(peer.ipfs().node, peer.key(), seenByPeer::add, Clock.systemUTC(),
                        Duration.ofMillis(500))) {
            String peerId = discovery.connect(peer.address().toString()).toCompletableFuture().join();
            assertEquals(peer.ipfs().node.getPeerId().toBase58(), peerId);
            awaitTrue(() -> chat.roomPeers().contains(peerId), "peer in the app's room");
            awaitTrue(() -> peerRoom.roomPeers().contains(nodeInfo.getPeerIdBase58()), "app in the peer's room");

            chat.changeNickname("  Pedro ");
            ChatMessage sent = chat.send("oi do app").toCompletableFuture().join();
            peerRoom.send(null, "oi do peer").join();

            awaitTrue(() -> seenByPeer.stream().anyMatch(m -> m.text().equals("oi do app")), "app message at peer");
            awaitTrue(() -> seenByApp.stream().anyMatch(m -> m.text().equals("oi do peer")), "peer message at app");
            ChatMessage atPeer = seenByPeer.stream().filter(m -> m.text().equals("oi do app")).findFirst().orElseThrow();
            assertEquals(Optional.of("Pedro"), atPeer.nickname());
            assertEquals(nodeInfo.getPeerIdBase58(), atPeer.peerId());
            assertTrue(seenByApp.contains(sent), "the app's stream includes its own messages");
        } finally {
            subscription.cancel();
            chat.changeNickname(null);
        }
    }

    @Test
    void rejectsBadInput() {
        assertThrows(IllegalArgumentException.class, () -> discovery.connect("not a multiaddr"));
        assertThrows(IllegalArgumentException.class, () -> discovery.connect("/ip4/127.0.0.1/tcp/4001"));
        assertThrows(IllegalArgumentException.class, () -> chat.changeNickname("x".repeat(40)));
    }
}
