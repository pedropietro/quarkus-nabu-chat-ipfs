package io.github.pedropietro.nabuchat.it;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.restassured.response.Response;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.stream.Stream;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The server-rendered page against the packaged application, which with {@code -Dnative} is the native
 * executable: templates, static web libraries and CSRF must all make it into the image.
 */
@QuarkusIntegrationTest
class PackagedPageIT {

    @TestHTTPResource("/")
    URI baseUri;

    private static final Pattern CSRF_FIELD = Pattern
            .compile("<input type=\"hidden\" name=\"([^\"]+)\" value=\"([^\"]+)\"");

    @Test
    void rendersThePageAndPostsForms() {
        Response page = given().get("/v2");
        page.then().statusCode(200)
                .body(containsString("data-testid=\"peer-id\">12D3KooW"))
                .body(containsString("hx-post=\"/v2/send\""));
        Matcher token = CSRF_FIELD.matcher(page.asString());
        assertTrue(token.find(), "the forms carry a CSRF token");

        given().cookie("csrf-token", page.getCookie("csrf-token")).header("HX-Request", "true")
                .formParam(token.group(1), token.group(2)).formParam("multiaddr", "nada")
                .post("/v2/connect").then().statusCode(200).body(containsString("Multiaddr inválido"));
        given().header("HX-Request", "true").formParam("multiaddr", "nada")
                .post("/v2/connect").then().statusCode(400);
    }

    @Test
    void streamsSentMessages() throws Exception {
        Response page = given().get("/v2");
        Matcher token = CSRF_FIELD.matcher(page.asString());
        assertTrue(token.find());
        HttpResponse<Stream<String>> stream = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(baseUri.resolve("/v2/messages")).header("Accept", "text/event-stream").build(),
                HttpResponse.BodyHandlers.ofLines());
        List<String> lines = new CopyOnWriteArrayList<>();
        Thread reader = Thread.ofVirtual().start(() -> stream.body().forEach(lines::add));
        try {
            long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
            while (lines.stream().noneMatch(line -> line.contains("pelo SSE"))) {
                assertTrue(System.nanoTime() < deadline, "no message on the stream: " + lines);
                given().cookie("csrf-token", page.getCookie("csrf-token")).header("HX-Request", "true")
                        .formParam(token.group(1), token.group(2)).formParam("text", "pelo SSE")
                        .post("/v2/send").then().statusCode(200);
                Thread.sleep(200);
            }
            assertTrue(lines.contains("event:message"), String.join("\n", lines));
        } finally {
            stream.body().close();
            reader.interrupt();
        }
    }

    @Test
    void servesTheWebLibraries() {
        given().get("/_static/htmx.org/dist/htmx.min.js").then().statusCode(200);
        given().get("/_static/htmx-ext-sse/dist/sse.min.js").then().statusCode(200);
    }
}
