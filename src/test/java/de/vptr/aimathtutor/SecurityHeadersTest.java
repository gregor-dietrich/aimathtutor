package de.vptr.aimathtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Pins the response headers and the session cookie's attributes against fixed values, so that a change to the HTTP
 * stack shows up here. The test servlet stands in for a page: a fresh checkout has no Vaadin frontend bundle to serve
 * one.
 */
@QuarkusTest
@DisplayName("HTTP security headers and session cookie")
class SecurityHeadersTest {

    @SuppressWarnings("NullAway.Init")
    @TestHTTPResource("/session-probe")
    URI probe;

    static Stream<Arguments> headers() {
        return Stream.of(
                Arguments.of("Content-Security-Policy",
                        "default-src 'self'; script-src 'self' 'unsafe-inline' 'unsafe-eval' https://cdn.jsdelivr.net "
                                + "https://graspablemath.com https://www.youtube.com; style-src 'self' 'unsafe-inline' "
                                + "https://cdn.jsdelivr.net https://graspablemath.com https://fonts.googleapis.com; "
                                + "font-src 'self' data: https://cdn.jsdelivr.net https://graspablemath.com "
                                + "https://fonts.gstatic.com; connect-src 'self' ws: wss: https://graspablemath.com; "
                                + "frame-src https://graspablemath.com https://www.youtube.com; "
                                + "img-src 'self' data: https://graspablemath.com; object-src 'none'; "
                                + "base-uri 'self'; frame-ancestors 'none';"),
                Arguments.of("X-Frame-Options", "DENY"), Arguments.of("X-Content-Type-Options", "nosniff"),
                Arguments.of("Referrer-Policy", "strict-origin-when-cross-origin"),
                Arguments.of("Strict-Transport-Security", "max-age=31536000; includeSubDomains"));
    }

    private HttpResponse<String> probe() throws IOException, InterruptedException {
        try (final var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            return client.send(HttpRequest.newBuilder(this.probe).GET().build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("headers")
    @DisplayName("a servlet response carries each security header with its expected value")
    void testResponseCarriesSecurityHeader(final String name, final String expected)
            throws IOException, InterruptedException {
        assertEquals(List.of(expected), this.probe().headers().allValues(name));
    }

    @Test
    @DisplayName("the session cookie is sent with SameSite=Lax and HttpOnly")
    void testSessionCookieAttributes() throws IOException, InterruptedException {
        final var cookies = this.probe().headers().allValues("Set-Cookie").stream()
                .filter(c -> c.startsWith("JSESSIONID=")).toList();
        assertEquals(1, cookies.size(), "the probe should set exactly one JSESSIONID cookie");
        final var attributes =
                Arrays.stream(cookies.get(0).split(";")).map(a -> a.strip().toLowerCase(Locale.ROOT)).toList();
        assertTrue(attributes.contains("samesite=lax"), "SameSite=Lax missing in " + attributes);
        assertTrue(attributes.contains("httponly"), "HttpOnly missing in " + attributes);
    }
}
