package io.github.pedropietro.nabuchat.it;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pedropietro.nabuchat.chat.TestPeers;
import io.github.pedropietro.nabuchat.discovery.Rendezvous;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.peergos.PeerAddresses;

/** DHT discovery in the packaged application (the native executable with {@code -Dnative}). */
@QuarkusIntegrationTest
@TestProfile(PackagedDhtIT.DhtOn.class)
class PackagedDhtIT {

    public static class DhtOn implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("nabu-chat.discovery.dht.enabled", "true", "nabu-chat.discovery.dht.interval", "2s");
        }
    }

    @Test
    void findsChatNodesThroughTheDht() throws Exception {
        try (TestPeers.Peer relay = TestPeers.start(); TestPeers.Peer chatNode = TestPeers.startInRoom()) {
            given().contentType(ContentType.JSON).body("{\"multiaddr\":\"" + relay.address() + "\"}")
                    .post("/api/peers").then().statusCode(200);
            chatNode.connect(relay);
            chatNode.ipfs().dht.provideBlock(Rendezvous.CID, chatNode.ipfs().node,
                    PeerAddresses.fromHost(chatNode.ipfs().node)).get();

            PackagedAppIT.awaitTrue(() -> roomPeers().contains(chatNode.peerId()));
            assertTrue(!roomPeers().contains(relay.peerId()), "the relay is not a chat node");
        }
    }

    private static List<String> roomPeers() {
        return given().get("/api/node").jsonPath().getList("roomPeers");
    }
}
