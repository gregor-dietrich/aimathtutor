package de.vptr.aimathtutor.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ProviderExceptionTest {

    @ParameterizedTest
    @ValueSource(ints = { 400, 401, 403, 404, 407, 409, 422, 499 })
    @DisplayName("httpFailure classifies client errors other than 408 and 429 as permanent")
    void testHttpFailurePermanent(final int status) {
        final var ex = ProviderException.httpFailure("TestProvider", status, "Request rejected");
        assertEquals(NonRetryableProviderException.class, ex.getClass());
        assertEquals("TestProvider API error (HTTP " + status + "): Request rejected", ex.getMessage());
        assertNull(ex.getCause());
    }

    @ParameterizedTest
    @ValueSource(ints = { 408, 429, 500, 502, 503, 504 })
    @DisplayName("httpFailure keeps timeouts, rate limits and server errors retryable")
    void testHttpFailureRetryable(final int status) {
        final var ex = ProviderException.httpFailure("TestProvider", status, "Try again later");
        assertEquals(ProviderException.class, ex.getClass());
        assertEquals("TestProvider API error (HTTP " + status + "): Try again later", ex.getMessage());
        assertNull(ex.getCause());
    }

    @Test
    @DisplayName("transportFailure names no HTTP status and wraps cause")
    void testTransportFailure() {
        final var cause = new RuntimeException("network failure");
        final var ex = ProviderException.transportFailure("TestProvider", "Transport failed", cause);
        assertEquals(ProviderException.class, ex.getClass());
        assertEquals(cause, ex.getCause());
        assertEquals("TestProvider: Transport failed", ex.getMessage());
    }

    @Test
    @DisplayName("httpFailure and transportFailure escape line breaks in the message")
    void testMessageLineBreaksEscaped() {
        final var http = ProviderException.httpFailure("TestProvider", 500, "bad\r\nINFO forged");
        final var transport =
                ProviderException.transportFailure("TestProvider", "bad\r\nINFO forged", new RuntimeException());
        assertEquals("TestProvider API error (HTTP 500): bad\\r\\nINFO forged", http.getMessage());
        assertEquals("TestProvider: bad\\r\\nINFO forged", transport.getMessage());
    }

    @Test
    @DisplayName("NonRetryableProviderException two-arg constructor builds the message without a status")
    void testNonRetryable_twoArgs() {
        final var ex = new NonRetryableProviderException("MyProvider", "Key missing");
        assertEquals("MyProvider: Key missing", ex.getMessage());
    }

    @Test
    @DisplayName("NonRetryableProviderException three-arg constructor wraps cause")
    void testNonRetryable_threeArgs() {
        final var cause = new IllegalArgumentException("bad config");
        final var ex = new NonRetryableProviderException("MyProvider", "Config error", cause);
        assertEquals("MyProvider: Config error", ex.getMessage());
        assertEquals(cause, ex.getCause());
    }
}
