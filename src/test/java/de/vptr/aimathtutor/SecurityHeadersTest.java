package de.vptr.aimathtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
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

    @TestHTTPResource("/session-probe")
    private URI probeUri;

    static Stream<Arguments> headers() {
        return Stream.of(
                Arguments.of("Content-Security-Policy",
                        "default-src 'self'; script-src 'self' 'unsafe-inline' 'unsafe-eval' https://cdn.jsdelivr.net "
                                + "https://graspablemath.com https://www.youtube.com; style-src 'self' 'unsafe-inline' "
                                + "https://cdn.jsdelivr.net https://graspablemath.com https://fonts.googleapis.com; "
                                + "font-src 'self' data: https://cdn.jsdelivr.net https://graspablemath.com "
                                + "https://fonts.gstatic.com; connect-src 'self' https://graspablemath.com; "
                                + "frame-src https://graspablemath.com https://www.youtube.com; "
                                + "img-src 'self' data: https://graspablemath.com; object-src 'none'; "
                                + "base-uri 'self'; frame-ancestors 'none';"),
                Arguments.of("X-Frame-Options", "DENY"), Arguments.of("X-Content-Type-Options", "nosniff"),
                Arguments.of("Referrer-Policy", "strict-origin-when-cross-origin"),
                Arguments.of("Strict-Transport-Security", "max-age=31536000; includeSubDomains"));
    }

    private HttpResponse<String> probe(final String query, final HttpClient.Version version, final String... headers)
            throws IOException, InterruptedException {
        final var uri = URI.create(query.isEmpty() ? this.probeUri.toString() : this.probeUri + "?" + query);
        try (final var client =
                HttpClient.newBuilder().version(version).connectTimeout(Duration.ofSeconds(10)).build()) {
            final var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).GET();
            if (headers.length > 0) {
                request.headers(headers);
            }
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static List<String> attributes(final String setCookie) {
        return Arrays.stream(setCookie.split(";")).map(a -> a.strip().toLowerCase(Locale.ROOT)).toList();
    }

    private static List<String> sessionCookies(final HttpResponse<String> response) {
        return response.headers().allValues("Set-Cookie").stream().filter(c -> c.startsWith("JSESSIONID=")).toList();
    }

    static Stream<Arguments> modesAndVersions() {
        return Stream
                .of(Arguments.of("", 204), Arguments.of("renew", 200), Arguments.of("error", 500),
                        Arguments.of("senderror", 500))
                .flatMap(mode -> Stream.of(HttpClient.Version.HTTP_1_1, HttpClient.Version.HTTP_2)
                        .map(v -> Arguments.of(mode.get()[0], mode.get()[1], v)));
    }

    static Stream<Arguments> headersAndModes() {
        return headers().flatMap(header -> modesAndVersions()
                .map(mode -> Arguments.of(header.get()[0], header.get()[1], mode.get()[0], mode.get()[2])));
    }

    @ParameterizedTest(name = "{0}, mode \"{2}\", {3}")
    @MethodSource("headersAndModes")
    @DisplayName("a servlet response carries each security header with its expected value, error responses included")
    void testResponseCarriesSecurityHeader(final String name, final String expected, final String mode,
            final HttpClient.Version version) throws IOException, InterruptedException {
        assertEquals(List.of(expected), this.probe(mode, version).headers().allValues(name));
    }

    @ParameterizedTest(name = "mode \"{0}\", {2}")
    @MethodSource("modesAndVersions")
    @DisplayName("every session cookie is sent with SameSite=Lax and HttpOnly, without Secure, and the other cookie "
            + "is left alone")
    void testSessionCookieAttributes(final String mode, final int status, final HttpClient.Version version)
            throws IOException, InterruptedException {
        final var response = this.probe(mode, version);
        assertEquals(version, response.version(), "the protocol must not fall back");
        assertEquals(status, response.statusCode(), "the probe should answer as its mode does");
        final var cookies = sessionCookies(response);
        assertFalse(cookies.isEmpty(), "the probe should set a JSESSIONID cookie");
        assertPlainHttpAttributes(cookies);
        assertTrue(response.headers().allValues("Set-Cookie").contains("probe=1"),
                "the other cookie should be sent as the servlet set it");
    }

    private static void assertPlainHttpAttributes(final List<String> cookies) {
        for (final var cookie : cookies) {
            final var attributes = attributes(cookie);
            assertTrue(attributes.contains("samesite=lax"), "SameSite=Lax missing in " + attributes);
            assertTrue(attributes.contains("httponly"), "HttpOnly missing in " + attributes);
            assertFalse(attributes.contains("secure"), "Secure must not be set over plain HTTP: " + attributes);
        }
    }

    private static String sessionId(final HttpResponse<String> response) {
        final var cookies = sessionCookies(response);
        assertEquals(1, cookies.size(), "exactly one JSESSIONID cookie expected: " + cookies);
        final var cookie = cookies.get(0);
        return cookie.substring("JSESSIONID=".length(), cookie.indexOf(';'));
    }

    @Test
    @DisplayName("renewing an existing session's ID moves it to the new ID and leaves the old ID without a session")
    void testSessionIdRenewalMovesSession() throws IOException, InterruptedException {
        final var http = HttpClient.Version.HTTP_1_1;
        final var oldId = sessionId(this.probe("", http));

        final var renewed = this.probe("renew", http, "Cookie", "JSESSIONID=" + oldId);
        final var newCookies = sessionCookies(renewed);
        final var newId = sessionId(renewed);
        assertNotEquals(oldId, newId, "the session ID should change");
        assertPlainHttpAttributes(newCookies);

        assertEquals("absent", this.probe("check", http, "Cookie", "JSESSIONID=" + oldId).body(),
                "the old ID should no longer find the session");
        assertEquals("present", this.probe("check", http, "Cookie", "JSESSIONID=" + newId).body(),
                "the new ID should find the session");
    }

    @Test
    @DisplayName("over HTTPS behind a proxy, every session cookie is also Secure and the other cookie is not")
    void testSessionCookieSecure() throws IOException, InterruptedException {
        final var response = this.probe("", HttpClient.Version.HTTP_1_1, "X-Forwarded-Proto", "https");
        final var cookies = sessionCookies(response);
        assertFalse(cookies.isEmpty(), "the probe should set a JSESSIONID cookie");
        for (final var cookie : cookies) {
            assertTrue(attributes(cookie).contains("secure"), "Secure missing in " + cookie);
        }
        assertTrue(response.headers().allValues("Set-Cookie").contains("probe=1"),
                "the other cookie should be sent as the servlet set it");
    }
}
