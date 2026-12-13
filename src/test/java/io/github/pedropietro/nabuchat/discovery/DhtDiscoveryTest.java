package io.github.pedropietro.nabuchat.discovery;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pedropietro.nabuchat.chat.ChatService;
import io.github.pedropietro.nabuchat.chat.TestPeers;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.peergos.PeerAddresses;

@QuarkusTest
class DhtDiscoveryTest {

    @Inject
    ChatService chat;

    @Inject
    PeerDiscovery discovery;

    @Test
    void findsChatNodesAnnouncedAtTheRendezvousKey() throws Exception {
        // The app knows only the relay node; the chat node is connected to the relay and announces
        // itself there, so the app can only learn about it through the DHT.
        try (TestPeers.Peer relay = TestPeers.start(); TestPeers.Peer chatNode = TestPeers.startInRoom()) {
            discovery.connect(relay.address()).toCompletableFuture().join();
            chatNode.connect(relay);
            chatNode.ipfs().dht.provideBlock(Rendezvous.CID, chatNode.ipfs().node,
                    PeerAddresses.fromHost(chatNode.ipfs().node)).get();

            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (!chat.roomPeers().contains(chatNode.peerId()) && System.nanoTime() < deadline) {
                discovery.discoverViaDht();
                Thread.sleep(500);
            }
            assertTrue(chat.roomPeers().contains(chatNode.peerId()), "chat node found through the DHT");
            assertTrue(!chat.roomPeers().contains(relay.peerId()), "the relay is not a chat node");
        }
    }
}
