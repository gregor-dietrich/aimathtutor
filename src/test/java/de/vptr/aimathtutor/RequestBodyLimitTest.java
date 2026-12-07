package de.vptr.aimathtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.regex.Pattern;

import jakarta.annotation.Nullable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.util.AppConstants;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Pins the limit on one browser request (#445): the {@code maxRequestBodySize} context parameter in
 * {@code META-INF/web.xml} must answer 413 above it and must still admit the largest exercise a user can save.
 */
@QuarkusTest
@DisplayName("Request body limit")
class RequestBodyLimitTest {

    private static final Pattern LIMIT =
            Pattern.compile("<param-name>maxRequestBodySize</param-name>\\s*<param-value>(\\d+)</param-value>");

    /** Characters of the largest exercise's fields, each escaped to six, plus 205 per changed field (measured). */
    private static final int LARGEST_EXERCISE = 6
            * (AppConstants.EXERCISE_TITLE_MAX_LENGTH + AppConstants.EXERCISE_CONTENT_MAX_LENGTH
                    + 2 * AppConstants.EXERCISE_EXPRESSION_MAX_LENGTH + AppConstants.EXERCISE_HINTS_MAX_LENGTH)
            + 5 * 205;

    @TestHTTPResource("/")
    @Nullable
    private URI root;

    private static int configuredLimit() throws IOException {
        try (final var in = RequestBodyLimitTest.class.getResourceAsStream("/META-INF/web.xml")) {
            final var matcher =
                    LIMIT.matcher(new String(Objects.requireNonNull(in).readAllBytes(), StandardCharsets.UTF_8));
            assertTrue(matcher.find(), "web.xml should set maxRequestBodySize");
            return Integer.parseInt(matcher.group(1));
        }
    }

    private int post(final int length) throws IOException, InterruptedException {
        final var base = Objects.requireNonNull(this.root);
        final var cookies = new CookieManager();
        try (final var client =
                HttpClient.newBuilder().cookieHandler(cookies).connectTimeout(Duration.ofSeconds(10)).build()) {
            // The page itself may fail without a frontend bundle; only the session it starts matters here.
            client.send(HttpRequest.newBuilder(base.resolve("login")).timeout(Duration.ofSeconds(10)).GET().build(),
                    HttpResponse.BodyHandlers.discarding());
            assertFalse(cookies.getCookieStore().getCookies().isEmpty(), "the sign-in page should start a session");
            final var request = HttpRequest.newBuilder(base.resolve("?v-r=uidl&v-uiId=0"))
                    .timeout(Duration.ofSeconds(30)).header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString("x".repeat(length))).build();
            return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        }
    }

    @Test
    @DisplayName("a request above the limit is refused with 413, and the largest exercise is not")
    void testRequestAboveLimitRefused() throws IOException, InterruptedException {
        final var limit = configuredLimit();
        assertTrue(limit >= LARGEST_EXERCISE, "the limit must admit the largest exercise: " + limit);
        assertEquals(413, this.post(limit + 1));
        assertNotEquals(413, this.post(LARGEST_EXERCISE));
    }
}
