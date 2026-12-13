package io.github.pedropietro.nabuchat.discovery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import io.github.pedropietro.nabuchat.chat.ChatService;
import io.github.pedropietro.nabuchat.chat.TestPeers;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;

@QuarkusTest
class JoinNodeTest {

    @Inject
    ChatService chat;

    @Inject
    PeerDiscovery discovery;

    @Test
    void joinsANodeThroughItsHttpApi() throws Exception {
        try (TestPeers.Peer other = TestPeers.startInRoom()) {
            // The first address is unreachable, so the node must fall back to the next one.
            String body = """
                    {"peerId":"%s","addresses":["/ip4/127.0.0.1/tcp/1/p2p/%s","%s"]}
                    """.formatted(other.peerId(), other.peerId(), other.address());
            HttpServer server = serve(body);
            try {
                String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
                assertEquals(other.peerId(), discovery.joinNode(url));

                long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
                while (!chat.roomPeers().contains(other.peerId()) && System.nanoTime() < deadline) {
                    Thread.sleep(200);
                }
                assertTrue(chat.roomPeers().contains(other.peerId()), "joined node is in the room");
            } finally {
                server.stop(0);
            }
        }
    }

    @Test
    void failsWhenTheNodeListsNoReachableAddress() throws Exception {
        HttpServer server = serve("{\"addresses\":[]}");
        try {
            assertThrows(IOException.class,
                    () -> discovery.joinNode("http://127.0.0.1:" + server.getAddress().getPort()));
        } finally {
            server.stop(0);
        }
    }

    private static HttpServer serve(String body) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/node", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        return server;
    }
}
