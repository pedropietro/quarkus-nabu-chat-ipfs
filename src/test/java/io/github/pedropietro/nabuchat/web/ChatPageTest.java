package io.github.pedropietro.nabuchat.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pedropietro.nabuchat.chat.ChatService;
import io.github.pedropietro.nabuchat.chat.TestPeers;
import io.quarkiverse.ipfs.runtime.IpfsNodeInfo;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
class ChatPageTest {

    private static final Pattern CSRF_FIELD = Pattern
            .compile("<input type=\"hidden\" name=\"([^\"]+)\" value=\"([^\"]+)\"");

    @Inject
    IpfsNodeInfo nodeInfo;

    @TestHTTPResource("/")
    URI baseUri;

    @Inject
    ChatService chat;

    private Map<String, String> cookies;
    private String csrfField;
    private String csrfToken;

    /** Opens the page like a browser: keeps its cookies and the CSRF token of its forms. */
    @BeforeEach
    void openPage() {
        Response page = given().get("/v2");
        page.then().statusCode(200);
        // Only the CSRF cookie: the page also expires the flash cookie, which must not be sent back.
        cookies = Map.of("csrf-token", page.getCookie("csrf-token"));
        Matcher token = CSRF_FIELD.matcher(page.asString());
        assertTrue(token.find(), "the forms carry a CSRF token");
        csrfField = token.group(1);
        csrfToken = token.group(2);
    }

    @AfterEach
    void clearNickname() {
        chat.changeNickname(null);
    }

    @Test
    void showsTheNode() {
        String peerId = nodeInfo.getPeerIdBase58();
        given().get("/v2").then().statusCode(200)
                .body(containsString("data-testid=\"peer-id\">" + peerId + "<"))
                .body(containsString("/p2p/" + peerId))
                .body(containsString("<label for=\"nickname\">Apelido</label>"))
                .body(containsString("<label for=\"multiaddr\">Multiaddr</label>"))
                .body(containsString("for=\"draft\">Mensagem</label>"))
                .body(matchesPattern("(?s).*\\d+ peers? na sala.*"))
                .body(containsString("As mensagens aparecem aqui."))
                .body(containsString("/_static/htmx.org/dist/htmx.min.js"));
    }

    @Test
    void servesHtmx() {
        given().get("/_static/htmx.org/dist/htmx.min.js").then().statusCode(200);
    }

    @Test
    void rejectsFormsWithoutTheCsrfToken() {
        given().cookies(cookies).header("HX-Request", "true").formParam("nickname", "Ana")
                .post("/v2/nickname").then().statusCode(400);
        assertTrue(chat.nickname().isEmpty());
    }

    @Test
    void changesTheNicknameWithHtmx() {
        form().formParam("nickname", "  Ana ").post("/v2/nickname").then().statusCode(200)
                .body(allOf(containsString("id=\"nickname-form\""), containsString("value=\"Ana\""),
                        not(containsString("<html"))));
        assertTrue(chat.nickname().orElseThrow().equals("Ana"));

        form().formParam("nickname", "x".repeat(40)).post("/v2/nickname").then().statusCode(200)
                .body(containsString("O apelido pode ter no máximo 32 caracteres"));
        assertTrue(chat.nickname().orElseThrow().equals("Ana"));
    }

    @Test
    void changesTheNicknameWithoutJavaScript() {
        Response redirect = withCsrf().redirects().follow(false).formParam("nickname", "x".repeat(40))
                .post("/v2/nickname");
        redirect.then().statusCode(303).header("Location", endsWith("/v2"));
        // The error comes back on the page through the flash cookie.
        given().cookies(cookies).cookie("_renarde_flash", redirect.getCookie("_renarde_flash")).get("/v2").then()
                .body(containsString("O apelido pode ter no máximo 32 caracteres"));

        withCsrf().redirects().follow(false).formParam("nickname", "Beto").post("/v2/nickname")
                .then().statusCode(303);
        given().get("/v2").then().body(containsString("value=\"Beto\""));
    }

    @Test
    void remembersTheNicknameInACookie() {
        Response saved = form().formParam("nickname", "Ana").post("/v2/nickname");
        assertEquals("Ana", saved.getCookie(Chat.NICKNAME_COOKIE));

        // The node restarted and forgot it: the page puts it back.
        chat.changeNickname(null);
        given().cookie(Chat.NICKNAME_COOKIE, "Ana").get("/v2").then().body(containsString("value=\"Ana\""));
        assertEquals("Ana", chat.nickname().orElseThrow());

        // A nickname the node already has wins over the cookie.
        given().cookie(Chat.NICKNAME_COOKIE, "Beto").get("/v2").then().body(containsString("value=\"Ana\""));

        Response cleared = form().formParam("nickname", "").post("/v2/nickname");
        assertTrue(cleared.getDetailedCookie(Chat.NICKNAME_COOKIE).getMaxAge() == 0);
    }

    @Test
    void streamsNewMessagesAsHtml() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder(baseUri.resolve("/v2/messages"))
                .header("Accept", "text/event-stream").build();
        HttpResponse<java.util.stream.Stream<String>> response = client.send(request,
                HttpResponse.BodyHandlers.ofLines());
        assertEquals(200, response.statusCode());
        List<String> lines = new CopyOnWriteArrayList<>();
        Thread reader = Thread.ofVirtual().start(() -> response.body().forEach(lines::add));
        try {
            chat.changeNickname("Ana");
            // Sent until the stream is surely subscribed: there is no history to catch up with.
            awaitTrue(() -> {
                form().formParam("text", "<b>olá</b>\nsegunda linha").post("/v2/send");
                return lines.stream().anyMatch(line -> line.contains("segunda linha"));
            });
            String events = String.join("\n", lines);
            assertTrue(events.contains("event:message"), events);
            assertTrue(events.contains("<li class=\"message own\">"), events);
            assertTrue(events.contains("<strong>Você</strong>"), events);
            // HTML in the text is escaped, and the line break survives as two data lines.
            assertTrue(events.contains("&lt;b&gt;olá&lt;/b&gt;"), events);
            assertTrue(events.contains("data:segunda linha</p>"), events);
        } finally {
            response.body().close();
            reader.interrupt();
        }
    }

    @Test
    void reportsBadAddresses() {
        form().formParam("multiaddr", "isto não é um endereço").post("/v2/connect").then().statusCode(200)
                .body(containsString("Multiaddr inválido"))
                .body(containsString("value=\"isto não é um endereço\""));
        form().formParam("multiaddr", "/ip4/127.0.0.1/tcp/1/p2p/12D3KooWEooYUUPGhPPhy5nW6jU6uLa2Yg2PW1z7oAZ2XMNi6U39")
                .post("/v2/connect").then().statusCode(200)
                .body(containsString("Não foi possível conectar ao peer"));
    }

    @Test
    void keepsTheDraftWhenTheMessageIsRejected() {
        form().formParam("text", "   ").post("/v2/send").then().statusCode(200)
                .body(containsString("A mensagem não pode ficar vazia"));
    }

    @Test
    void connectsToAPeerAndSendsAMessage() throws Exception {
        try (TestPeers.Peer peer = TestPeers.startInRoom()) {
            form().formParam("multiaddr", peer.address()).post("/v2/connect").then().statusCode(200)
                    .header("HX-Trigger", "node-changed")
                    .body(containsString("Conectado a " + PeerLabel.shortPeerId(peer.peerId())))
                    .body(containsString("class=\"ok\""));
            awaitTrue(() -> chat.roomPeers().contains(peer.peerId()));
            given().header("HX-Request", "true").get("/v2/peers").then().statusCode(200)
                    .body(containsString(peer.peerId()));
            given().header("HX-Request", "true").get("/v2/status").then().statusCode(200)
                    .body(matchesPattern("(?s).*[1-9]\\d* peers? na sala.*"));

            var received = new CopyOnWriteArrayList<String>();
            var subscription = chat.messages().subscribe().with(message -> received.add(message.text()));
            try {
                form().formParam("text", "primeira linha\nsegunda linha").post("/v2/send").then().statusCode(200)
                        .body(containsString("<textarea"))
                        .body(not(containsString("primeira linha")));
                awaitTrue(() -> received.contains("primeira linha\nsegunda linha"));
            } finally {
                subscription.cancel();
            }
        }
    }

    /** A form post as htmx sends it. */
    private RequestSpecification form() {
        return withCsrf().header("HX-Request", "true");
    }

    private RequestSpecification withCsrf() {
        return given().cookies(cookies).formParam(csrfField, csrfToken);
    }

    private static void awaitTrue(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "timed out");
            Thread.sleep(100);
        }
    }
}
