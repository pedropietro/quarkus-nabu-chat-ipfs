package io.github.pedropietro.nabuchat.it;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pedropietro.nabuchat.chat.TestPeers;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.restassured.http.ContentType;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

/**
 * Runs against the packaged application, which with {@code -Dnative} is the native executable. Only
 * goes through HTTP, WebSocket and libp2p, so it catches what the native image leaves out, such as
 * reflection metadata.
 */
@QuarkusIntegrationTest
class PackagedAppIT {

    @TestHTTPResource("/")
    URI baseUri;

    @Test
    void servesTheUi() {
        given().get("/").then().statusCode(200).body(containsString("Nabu Chat"));
    }

    @Test
    void rejectsBadInput() {
        given().contentType(ContentType.JSON).body("{\"text\":\"  \"}").post("/api/messages")
                .then().statusCode(400).body("message", containsString("mensagem"));
        given().contentType(ContentType.JSON).body("{\"multiaddr\":\"nada\"}").post("/api/peers")
                .then().statusCode(400);
        given().contentType(ContentType.JSON).body("{\"nickname\":\"" + "x".repeat(40) + "\"}")
                .put("/api/nickname").then().statusCode(400);
    }

    @Test
    void chatsWithAPeer() throws Exception {
        List<String> frames = new CopyOnWriteArrayList<>();
        URI ws = URI.create(baseUri.toString().replaceFirst("^http", "ws") + "ws/chat");
        try (HttpClient client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
                TestPeers.Peer peer = TestPeers.startInRoom()) {
            WebSocket socket = client.newWebSocketBuilder().buildAsync(ws, new WebSocket.Listener() {
                private final StringBuilder text = new StringBuilder();

                @Override
                public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                    text.append(data);
                    if (last) {
                        frames.add(text.toString());
                        text.setLength(0);
                    }
                    webSocket.request(1);
                    return null;
                }
            }).join();
            try {
                given().contentType(ContentType.JSON).body("{\"multiaddr\":\"" + peer.address() + "\"}")
                        .post("/api/peers").then().statusCode(200).body("peerId", equalTo(peer.peerId()));
                awaitTrue(() -> given().get("/api/node").jsonPath().getList("roomPeers").contains(peer.peerId()));

                given().contentType(ContentType.JSON).body("{\"nickname\":\"Ana\"}").put("/api/nickname")
                        .then().statusCode(200);
                given().contentType(ContentType.JSON).body("{\"text\":\"olá\"}").post("/api/messages")
                        .then().statusCode(201).body("nickname", equalTo("Ana"));
                peer.room().send("Beto", "oi, Ana").join();

                awaitTrue(() -> frames.stream().anyMatch(f -> f.contains("\"text\":\"olá\"") && f.contains("\"own\":true")));
                awaitTrue(() -> frames.stream().anyMatch(f -> f.contains("\"text\":\"oi, Ana\"")
                        && f.contains("\"nickname\":\"Beto\"")));
                given().get("/api/node").then().body("roomPeers", hasItem(peer.peerId()));
            } finally {
                socket.sendClose(WebSocket.NORMAL_CLOSURE, "").join();
            }
        }
    }

    static void awaitTrue(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "timed out");
            Thread.sleep(200);
        }
    }
}
