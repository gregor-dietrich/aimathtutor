package de.vptr.aimathtutor.service.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.service.security.LoginAttemptServiceTest.MutableClock;
import de.vptr.aimathtutor.util.TestLogCapture;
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

    /** A private service on a controllable clock that records the outcome of each {@link #call()}. */
    private static final class Run implements AutoCloseable {
        private static final String USER = "user";
        private final MutableClock clock = new MutableClock();
        private final RateLimitService service = new RateLimitService();
        private final List<String> steps = new ArrayList<>();

        Run() {
            this.service.clock = this.clock;
        }

        /** Makes ten allowed calls, the user's whole allowance. */
        void fill() {
            for (int i = 0; i < 10; i++) {
                assertTrue(this.service.tryConsume(USER));
            }
        }

        void advance(final long seconds) {
            this.clock.advance(Duration.ofSeconds(seconds));
        }

        /** One call, recorded as ALLOWED, or as the level of the one record its refusal logged. */
        void call() {
            final var allowed = new boolean[1];
            final var records =
                    TestLogCapture.capture(RateLimitService.class, () -> allowed[0] = this.service.tryConsume(USER));
            this.steps.add(allowed[0] ? "ALLOWED" : records.getFirst().getLevel().getName());
        }

        @Override
        public void close() {
            this.service.shutdown();
        }
    }

    @Test
    @DisplayName("Should log one WARN with the user ID for the first refusal and DEBUG for the next")
    void shouldWarnOnceThenDebug() {
        final String userId = UUID.randomUUID().toString();
        for (int i = 0; i < 10; i++) {
            assertTrue(this.rateLimitService.tryConsume(userId));
        }

        final var first =
                TestLogCapture.warnings(RateLimitService.class, () -> this.rateLimitService.tryConsume(userId));
        assertEquals(1, first.size());
        assertTrue(first.getFirst().contains(userId));

        final var logged = new ArrayList<String>();
        final var warned = TestLogCapture.warnings(RateLimitService.class, () -> logged.addAll(TestLogCapture
                .debug(RateLimitService.class, () -> assertFalse(this.rateLimitService.tryConsume(userId)))));
        assertTrue(warned.isEmpty());
        assertEquals(1, logged.size());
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
}
