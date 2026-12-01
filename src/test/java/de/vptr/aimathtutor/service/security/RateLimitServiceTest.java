package de.vptr.aimathtutor.service.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class RateLimitServiceTest {

    @Inject
    RateLimitService rateLimitService;

    @BeforeEach
    void setUp() {
        // Service is stateful; we test against the live instance
    }

    @Test
    @DisplayName("Should allow calls under the limit")
    void shouldAllowCallsUnderLimit() {
        // Must use UUID — RateLimitService is @ApplicationScoped; hardcoded IDs
        // cause state leakage between tests.
        final String userId = UUID.randomUUID().toString();

        for (int i = 0; i < 10; i++) {
            assertTrue(this.rateLimitService.tryConsume(userId), "Call " + i + " should be allowed");
        }

        // 11th call should be rejected
        assertFalse(this.rateLimitService.tryConsume(userId), "Call 10 should be rejected");
    }

    @Test
    @DisplayName("Should reject null or blank user IDs")
    @SuppressWarnings("NullAway")
    void shouldRejectNullOrBlankUserIds() {
        assertFalse(this.rateLimitService.tryConsume(null));
        assertFalse(this.rateLimitService.tryConsume(""));
        assertFalse(this.rateLimitService.tryConsume("   "));
    }
}
