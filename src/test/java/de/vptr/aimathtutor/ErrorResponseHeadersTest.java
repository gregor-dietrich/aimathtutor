package de.vptr.aimathtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.vertx.core.MultiMap;

@DisplayName("ErrorResponseHeaders")
class ErrorResponseHeadersTest {

    @Test
    @DisplayName("a lost header comes back with all of its values; one the response still has keeps its own")
    void testRestoreMissing() {
        final var early = MultiMap.caseInsensitiveMultiMap().add("X-Frame-Options", "DENY").add("Vary", "Origin")
                .add("Vary", "Accept");
        final var headers = MultiMap.caseInsensitiveMultiMap().add("x-frame-options", "SAMEORIGIN").add("Content-Type",
                "text/plain");

        ErrorResponseHeaders.restoreMissing(headers, early);

        assertEquals(List.of("SAMEORIGIN"), headers.getAll("X-Frame-Options"));
        assertEquals(List.of("Origin", "Accept"), headers.getAll("Vary"));
        assertEquals(List.of("text/plain"), headers.getAll("Content-Type"));
    }
}
