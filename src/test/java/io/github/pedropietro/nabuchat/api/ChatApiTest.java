package io.github.pedropietro.nabuchat.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pedropietro.nabuchat.chat.TestPeers;
import io.quarkiverse.ipfs.runtime.IpfsNodeInfo;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.websockets.next.BasicWebSocketConnector;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
class ChatApiTest {

    @TestHTTPResource("/")
    URI baseUri;

    @Inject
    BasicWebSocketConnector connector;

    @Inject
    IpfsNodeInfo nodeInfo;

    @AfterEach
    void clearNickname() {
        given().contentType(ContentType.JSON).body("{\"nickname\":null}").put("/api/nickname");
    }

    @Test
    void describesTheNode() {
        given().get("/api/node").then().statusCode(200)
                .body("peerId", equalTo(nodeInfo.getPeerIdBase58()))
                .body("addresses", everyItem(containsString("/p2p/" + nodeInfo.getPeerIdBase58())))
                .body("addresses", everyItem(not(startsWith("/ip4/0.0.0.0/"))))
                .body("nickname", nullValue());
    }

    @Test
    void changesTheNickname() {
        given().contentType(ContentType.JSON).body("{\"nickname\":\"  Ana \"}").put("/api/nickname")
                .then().statusCode(200).body("nickname", equalTo("Ana"));
        given().get("/api/node").then().body("nickname", equalTo("Ana"));
        given().contentType(ContentType.JSON).body("{\"nickname\":\"" + "x".repeat(40) + "\"}").put("/api/nickname")
                .then().statusCode(400).body("message", containsString("apelido"));
    }

    @Test
    void rejectsBadMessagesAndAddresses() {
        given().contentType(ContentType.JSON).body("{\"text\":\"  \"}").post("/api/messages")
                .then().statusCode(400);
        given().contentType(ContentType.JSON).body("{\"multiaddr\":\"nada\"}").post("/api/peers")
                .then().statusCode(400);
        given().contentType(ContentType.JSON).body("{\"multiaddr\":\"/ip4/127.0.0.1/tcp/1/p2p/"
                + "12D3KooWEooYUUPGhPPhy5nW6jU6uLa2Yg2PW1z7oAZ2XMNi6U39\"}").post("/api/peers")
                .then().statusCode(502);
    }

    @Test
    void connectsToAPeerAndStreamsTheConversation() throws Exception {
        List<String> frames = new CopyOnWriteArrayList<>();
        var socket = connector.baseUri(baseUri).path("/ws/chat")
                .onTextMessage((connection, text) -> frames.add(text))
                .connectAndAwait();
        try (TestPeers.Peer peer = TestPeers.startInRoom()) {
            given().contentType(ContentType.JSON).body("{\"multiaddr\":\"" + peer.address() + "\"}")
                    .post("/api/peers").then().statusCode(200).body("peerId", equalTo(peer.peerId()));
            awaitTrue(() -> given().get("/api/node").jsonPath().getList("roomPeers").contains(peer.peerId()));

            given().contentType(ContentType.JSON).body("{\"nickname\":\"Ana\"}").put("/api/nickname");
            given().contentType(ContentType.JSON).body("{\"text\":\"olá\"}").post("/api/messages")
                    .then().statusCode(201).body("own", equalTo(true)).body("nickname", equalTo("Ana"));
            peer.room().send("Beto", "oi, Ana").join();

            awaitTrue(() -> frames.stream().anyMatch(f -> f.contains("\"text\":\"olá\"") && f.contains("\"own\":true")));
            awaitTrue(() -> frames.stream().anyMatch(f -> f.contains("\"text\":\"oi, Ana\"")
                    && f.contains("\"nickname\":\"Beto\"") && f.contains(peer.peerId())));
            given().get("/api/node").then().body("roomPeers", hasItem(peer.peerId()));
        } finally {
            socket.closeAndAwait();
        }
    }

    private static void awaitTrue(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "timed out");
            Thread.sleep(100);
        }
    }
}
