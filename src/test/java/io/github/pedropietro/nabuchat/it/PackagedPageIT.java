package io.github.pedropietro.nabuchat.it;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.restassured.response.Response;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The server-rendered page against the packaged application, which with {@code -Dnative} is the native
 * executable: templates, static web libraries and CSRF must all make it into the image.
 */
@QuarkusIntegrationTest
class PackagedPageIT {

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
    void servesTheWebLibraries() {
        given().get("/_static/htmx.org/dist/htmx.min.js").then().statusCode(200);
        given().get("/_static/htmx-ext-sse/dist/sse.min.js").then().statusCode(200);
    }
}
