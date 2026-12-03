package de.vptr.aimathtutor.service.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.service.security.LoginAttemptServiceTest.MutableClock;
import de.vptr.aimathtutor.util.TestLogCapture;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class RateLimitServiceTest {

    @Inject
    RateLimitService rateLimitService;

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
    @DisplayName("Should throw for null or blank user IDs")
    @SuppressWarnings("NullAway")
    void shouldRejectNullOrBlankUserIds() {
        assertThrows(IllegalArgumentException.class, () -> this.rateLimitService.tryConsume(null));
        assertThrows(IllegalArgumentException.class, () -> this.rateLimitService.tryConsume(""));
        assertThrows(IllegalArgumentException.class, () -> this.rateLimitService.tryConsume("   "));
    }

    /** A private service on a controllable clock that records the outcome of each {@link #call()}. */
    private static final class Run implements AutoCloseable {
        private static final String USER = UUID.randomUUID().toString();
        private final MutableClock clock = new MutableClock();
        private final RateLimitService service = new RateLimitService();
        private final List<String> steps = new ArrayList<>();

        Run() {
            this.service.clock = this.clock;
        }

        /** Makes ten allowed calls, the user's whole allowance. */
        void fill() {
            this.consume(10);
        }

        /** Makes {@code calls} calls, each of which must be allowed. */
        void consume(final int calls) {
            for (int i = 0; i < calls; i++) {
                assertTrue(this.service.tryConsume(USER));
            }
        }

        void advance(final long seconds) {
            this.clock.advance(Duration.ofSeconds(seconds));
        }

        /** One call, recorded as ALLOWED (no record logged), or as the level of the one record its refusal logged. */
        void call() {
            final var allowed = new boolean[1];
            final var records =
                    TestLogCapture.capture(RateLimitService.class, () -> allowed[0] = this.service.tryConsume(USER));
            assertEquals(allowed[0] ? 0 : 1, records.size(), records.toString());
            this.steps.add(allowed[0] ? "ALLOWED" : records.getFirst().getLevel().getName());
        }

        @Override
        public void close() {
            this.service.shutdown();
        }
    }

    @Test
    @DisplayName("Should include the user ID in the WARN for the first refusal")
    void shouldWarnWithUserIdOnFirstRefusal() {
        final String userId = UUID.randomUUID().toString();
        for (int i = 0; i < 10; i++) {
            assertTrue(this.rateLimitService.tryConsume(userId));
        }

        final var first =
                TestLogCapture.warnings(RateLimitService.class, () -> this.rateLimitService.tryConsume(userId));
        assertEquals(1, first.size());
        assertTrue(first.getFirst().contains(userId));
    }

    @Test
    @DisplayName("Should warn again for a refusal more than a minute after the previous one")
    void shouldWarnAgainAfterQuietMinute() {
        try (var run = new Run()) {
            run.fill();
            run.advance(1);
            run.call();
            run.advance(61);
            run.fill();
            run.call();
            assertEquals(List.of("WARN", "WARN"), run.steps);
        }
    }

    @Test
    @DisplayName("Should keep one WARN while refusals come less than a minute apart")
    void shouldStayAtOneWarnWhileRefusalsContinue() {
        try (var run = new Run()) {
            run.fill();
            run.advance(1);
            run.call();
            run.advance(58);
            run.call();
            run.advance(2);
            run.fill();
            run.advance(1);
            run.call();
            assertEquals(List.of("WARN", "DEBUG", "DEBUG"), run.steps);
        }
    }

    @Test
    @DisplayName("Should keep a user with a recent refusal when cleaning up stale entries")
    void shouldKeepRecentlyRefusedUserOnCleanup() {
        try (var run = new Run()) {
            run.fill();
            run.advance(50);
            run.call();
            run.advance(20);
            run.service.cleanupStaleEntries();
            run.fill();
            run.call();
            assertEquals(List.of("WARN", "DEBUG"), run.steps);
        }
    }

    @Test
    @DisplayName("Should log DEBUG for a refusal exactly a minute after the previous one")
    void shouldStayAtDebugAtExactlyOneMinute() {
        try (var run = new Run()) {
            run.fill();
            run.call();
            run.advance(60);
            run.call();
            assertEquals(List.of("WARN", "DEBUG"), run.steps);
        }
    }

    @Test
    @DisplayName("Should keep a user with a full window when cleaning up stale entries")
    void shouldKeepUserWithFullWindowOnCleanup() {
        try (var run = new Run()) {
            run.fill();
            run.advance(30);
            run.service.cleanupStaleEntries();
            run.call();
            assertEquals(List.of("WARN"), run.steps);
        }
    }

    @Test
    @DisplayName("Should keep a user with calls inside the window and calls outside it when cleaning up")
    void shouldKeepUserWithOnlySomeCallsOutsideWindowOnCleanup() {
        try (var run = new Run()) {
            run.consume(5);
            run.advance(30);
            run.consume(5);
            run.advance(31);
            run.service.cleanupStaleEntries();
            run.consume(5);
            run.call();
            assertEquals(List.of("WARN"), run.steps);
        }
    }

    @Test
    @DisplayName("Should remove an idle user when cleaning up stale entries")
    void shouldRemoveIdleUserOnCleanup() {
        try (var run = new Run()) {
            run.fill();
            run.advance(61);
            assertEquals(1, run.service.trackedUsers());
            run.service.cleanupStaleEntries();
            assertEquals(0, run.service.trackedUsers());
        }
    }
}
