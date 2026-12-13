package io.github.pedropietro.nabuchat.discovery;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pedropietro.nabuchat.chat.ChatService;
import io.github.pedropietro.nabuchat.chat.TestPeers;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.peergos.EmbeddedIpfs;
import org.peergos.PeerAddresses;

/** What this node announces in the DHT when it listens on every interface, as in production. */
@QuarkusTest
@TestProfile(DhtAnnouncementTest.ListenEverywhere.class)
class DhtAnnouncementTest {

    public static class ListenEverywhere implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.ipfs.swarm-addresses", "/ip4/0.0.0.0/tcp/0",
                    "nabu-chat.discovery.announce", "/ip4/203.0.113.7/tcp/4001");
        }
    }

    @Inject
    PeerDiscovery discovery;

    @Inject
    ChatService chat;

    @Inject
    EmbeddedIpfs ipfs;

    @Test
    void announcesDialableAddresses() throws Exception {
        try (TestPeers.Peer relay = TestPeers.start(); TestPeers.Peer other = TestPeers.start()) {
            connectToRelay(relay);
            other.connect(relay);
            discovery.announce();

            List<String> announced = List.of();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            while (announced.isEmpty() && System.nanoTime() < deadline) {
                List<PeerAddresses> providers = other.ipfs().dht
                        .findProviders(Rendezvous.CID, other.ipfs().node, 10).get(30, TimeUnit.SECONDS);
                announced = providers.stream()
                        .filter(p -> p.peerId.toBase58().equals(chat.peerId()))
                        .flatMap(p -> p.addresses.stream())
                        .map(Object::toString)
                        .toList();
                if (announced.isEmpty()) {
                    Thread.sleep(500);
                }
            }

            assertFalse(announced.isEmpty(), "this node is a provider");
            assertTrue(announced.stream().noneMatch(a -> a.startsWith("/ip4/0.0.0.0/") || a.startsWith("/ip6/::/")),
                    "no wildcard addresses: " + announced);
            assertTrue(announced.stream().anyMatch(a -> a.startsWith("/ip4/127.0.0.1/tcp/")), "local address: " + announced);
            assertTrue(announced.contains("/ip4/203.0.113.7/tcp/4001"), "configured public address: " + announced);
        }
    }

    /**
     * The app listens on every interface here, so mDNS may already be dialling the relay; when both
     * sides dial at once one handshake can fail even though a connection ends up open.
     */
    private void connectToRelay(TestPeers.Peer relay) throws InterruptedException {
        try {
            discovery.connect(relay.address()).toCompletableFuture().join();
            return;
        } catch (RuntimeException e) {
            // checked below
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (ipfs.node.getNetwork().getConnections().stream()
                    .anyMatch(c -> c.secureSession().getRemoteId().toBase58().equals(relay.peerId()))) {
                return;
            }
            Thread.sleep(200);
        }
        discovery.connect(relay.address()).toCompletableFuture().join();
    }
}
