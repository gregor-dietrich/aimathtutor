package de.vptr.aimathtutor.service.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import jakarta.annotation.Nullable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.dto.AuthResultDto;
import de.vptr.aimathtutor.dto.AuthResultDto.Status;
import de.vptr.aimathtutor.util.TestLogCapture;

/**
 * Tests of {@link LoginThrottle}'s commit. Most cases drive sign-ins that overlap in one thread, every attempt's
 * {@code check} first and then their commits, so each case fixes the order a race could produce; one runs 32 threads.
 */
@DisplayName("LoginThrottle")
class LoginThrottleTest {

    private static final String CLIENT = "client-a";

    private final LoginAttemptServiceTest.MutableClock clock = new LoginAttemptServiceTest.MutableClock();
    private final LoginAttemptService service = LoginAttemptServiceTest.serviceWith(this.clock);
    private final LoginThrottle throttle = new LoginThrottle(this.service);

    private static String clientWarning(final String client, final long seconds) {
        return "Sign-ins from client " + client + " are locked for " + seconds + "s after repeated failures";
    }

    @Nullable
    private AuthResultDto checkOf(final String username, final String client) {
        return this.throttle.check(username, username + ":" + client, client);
    }

    private AuthResultDto failure(final String username, final String client) {
        return this.throttle.commitFailure(username, username + ":" + client, client);
    }

    @Nullable
    private AuthResultDto success(final String username, final String client) {
        return this.throttle.commitSuccess(username, username + ":" + client, client);
    }

    /** Overlap: every attempt passes {@code check} first, then each commits a failure, in order. */
    private List<Status> overlappingFailures(final List<String> usernames, final String client) {
        usernames.forEach(u -> assertNull(this.checkOf(u, client), "check passes for " + u));
        return usernames.stream().map(u -> this.failure(u, client).getStatus()).toList();
    }

    private static List<String> users(final String prefix, final int count) {
        return IntStream.range(0, count).mapToObj(i -> prefix + i).toList();
    }

    @Test
    @DisplayName("six overlapping failures from one client: five are recorded, the sixth is refused, one warning")
    void overlappingFailuresStopAtTheClientCap() {
        final var warnings = TestLogCapture.warnings(LoginThrottle.class, () -> {
            final var statuses = this.overlappingFailures(users("u", 6), CLIENT);
            assertEquals(List.of(Status.INVALID_CREDENTIALS, Status.INVALID_CREDENTIALS, Status.INVALID_CREDENTIALS,
                    Status.INVALID_CREDENTIALS, Status.INVALID_CREDENTIALS, Status.THROTTLED), statuses);
        });

        assertEquals(30, this.service.getRemainingLockoutSeconds(CLIENT), "the sixth failure did not lengthen it");
        assertEquals(List.of(clientWarning(CLIENT, 30)), warnings);
    }

    private void failTimes(final String username, final String client, final int times) {
        IntStream.range(0, times).forEach(i -> this.failure(username, client));
    }

    @Test
    @DisplayName("a withheld attempt of one account does not lock the client it signs in from")
    void withheldAttemptDoesNotLockTheClient() {
        this.failTimes("u", CLIENT, 5);
        this.clock.advance(Duration.ofSeconds(31));
        for (final var other : List.of("v", "w", "x")) {
            assertNull(this.success(other, CLIENT));
        }
        // The client holds 5 failures less 0 + 1 + 1 forgiven: 3. U's own bucket holds 5, and its lock has ended.

        final var warnings = TestLogCapture.warnings(LoginThrottle.class, () -> {
            assertNull(this.checkOf("u", CLIENT));
            assertNull(this.checkOf("u", CLIENT));
            assertEquals(Status.INVALID_CREDENTIALS, this.failure("u", CLIENT).getStatus());
            assertEquals(Status.THROTTLED, this.failure("u", CLIENT).getStatus(), "the username+client bucket locked");
        });
        assertEquals(List.of("Sign-ins to one account from one client are locked for 60s after repeated failures"),
                warnings, "no warning names the client");

        // The client stands at 4: one more failure locks it for 30 s. At 3 it would not lock, at 5 it would refuse.
        final var next = TestLogCapture.warnings(LoginThrottle.class,
                () -> assertEquals(Status.INVALID_CREDENTIALS, this.failure("y", CLIENT).getStatus()));
        assertEquals(List.of(clientWarning(CLIENT, 30)), next);
    }

    @Test
    @DisplayName("thirty overlapping attempts at one account from one address record five and leave the account open")
    void oneAddressCannotLockAnAccount() {
        final var attempts = Collections.nCopies(30, "acct");
        final var results = this.overlappingFailures(attempts, CLIENT);

        assertEquals(5, results.stream().filter(s -> s == Status.INVALID_CREDENTIALS).count());
        assertEquals(25, results.stream().filter(s -> s == Status.THROTTLED).count());
        assertFalse(this.service.isAccountLockedOut("acct"), "5 failures recorded, not 30");
        assertEquals(0, this.service.getRemainingAccountLockoutSeconds("acct"));
    }

    @Test
    @DisplayName("a success withheld by a locked client leaves the account's failures and the sign-in window alone")
    void withheldSuccessTouchesNothing() {
        // Account "a" holds 3 failures from other clients
        for (final var other : List.of("d1", "d2", "d3")) {
            this.failure("a", other);
        }
        assertNull(this.checkOf("a", CLIENT));
        for (final var other : users("f", 5)) {
            this.failure(other, CLIENT);
        }
        assertTrue(this.service.isLockedOut(CLIENT));

        final var withheld = this.success("a", CLIENT);

        assertNotNull(withheld);
        assertEquals(Status.THROTTLED, Objects.requireNonNull(withheld).getStatus());
        // The account bucket kept its 3: 21 more failures from other clients do not lock it, the 22nd does
        for (final var other : users("e", 21)) {
            this.failure("a", other);
        }
        assertFalse(this.service.isAccountLockedOut("a"), "24 failures");
        this.failure("a", "e-last");
        assertTrue(this.service.isAccountLockedOut("a"), "25 failures: the withheld success cleared none");

        // The sign-in window is untouched: of the next two accounts, the first forgives 0 and the second 1
        this.clock.advance(Duration.ofSeconds(31));
        assertNull(this.success("b", CLIENT));
        assertNull(this.success("c", CLIENT));
        // The client holds 5 less 1: one failure locks it for 30 s. Had "a" entered the window, b and c would have
        // forgiven 1 + 1 and the client would stand at 3.
        final var warnings = TestLogCapture.warnings(LoginThrottle.class,
                () -> assertEquals(Status.INVALID_CREDENTIALS, this.failure("g", CLIENT).getStatus()));
        assertEquals(List.of(clientWarning(CLIENT, 30)), warnings);
    }

    @Test
    @DisplayName("a first-of-window success after a lock ended returns null and leaves the client unlocked")
    void firstOfWindowSuccessDoesNotLockTheClient() {
        this.failTimes("a", CLIENT, 1);
        for (final var other : users("f", 4)) {
            this.failure(other, CLIENT);
        }
        assertTrue(this.service.isLockedOut(CLIENT));
        this.clock.advance(Duration.ofSeconds(31));
        assertEquals(0, this.service.getRemainingLockoutSeconds(CLIENT));

        assertNull(this.success("first", CLIENT));

        assertEquals(0, this.service.getRemainingLockoutSeconds(CLIENT), "a sign-in never locks the client");
        assertFalse(this.service.isLockedOut(CLIENT));
    }

    @Test
    @DisplayName("an account at 25 failures in a window that ended is refused, and the refusal records nothing")
    void accountTimelineThroughTheThrottle() {
        assertEquals(Status.INVALID_CREDENTIALS, this.failure("acct", "c-0").getStatus());
        this.clock.advance(Duration.ofMinutes(15));
        for (var i = 1; i <= 24; i++) {
            assertEquals(Status.INVALID_CREDENTIALS, this.failure("acct", "c-" + i).getStatus());
        }
        assertTrue(this.service.isAccountLockedOut("acct"));
        this.clock.advance(Duration.ofSeconds(1));

        assertEquals(Status.THROTTLED, this.failure("acct", "c-25").getStatus());

        assertEquals(599, this.service.getRemainingAccountLockoutSeconds("acct"),
                "a recorded failure would have restarted the 600 s lock");
    }

    @Test
    @DisplayName("32 concurrent failures from one client: exactly five are recorded, one warning")
    void concurrentFailuresAreAtomic() throws Exception {
        final var threads = 32;
        final var executor = Executors.newFixedThreadPool(threads);
        try {
            final var start = new CountDownLatch(1);
            final var results = new ArrayList<Future<Status>>();
            final var warnings = TestLogCapture.warnings(LoginThrottle.class, () -> {
                for (var i = 0; i < threads; i++) {
                    final var username = "user-" + i;
                    results.add(executor.submit(() -> {
                        start.await();
                        return this.failure(username, CLIENT).getStatus();
                    }));
                }
                start.countDown();
                for (final var result : results) {
                    try {
                        result.get(10, TimeUnit.SECONDS);
                    } catch (final Exception e) {
                        throw new IllegalStateException(e);
                    }
                }
            });
            var recorded = 0;
            var refused = 0;
            for (final var result : results) {
                final var status = result.get();
                recorded += status == Status.INVALID_CREDENTIALS ? 1 : 0;
                refused += status == Status.THROTTLED ? 1 : 0;
            }
            assertEquals(5, recorded);
            assertEquals(27, refused);
            assertEquals(List.of(clientWarning(CLIENT, 30)), warnings);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("a withheld success and a withheld failure log the same message")
    void withheldOutcomesLogIdentically() {
        assertNull(this.checkOf("a", CLIENT));
        this.failTimes("f", CLIENT, 5);

        final var failure = TestLogCapture.debug(LoginThrottle.class, () -> this.failure("a", CLIENT));
        final var success = TestLogCapture.debug(LoginThrottle.class, () -> this.success("a", CLIENT));

        assertEquals(1, failure.size());
        assertTrue(failure.getFirst().startsWith("Authentication outcome withheld: client " + CLIENT),
                failure.toString());
        assertEquals(failure, success, "the log does not record whether the password was right");
    }

    @Test
    @DisplayName("commits at the size cap sweep the lowest and oldest bucket, so a new key's failures restart from 1")
    void commitsSweepAtTheSizeCap() {
        final var victimKey = "victim:unknown";
        this.throttle.commitFailure("victim", victimKey, null);
        this.clock.advance(Duration.ofSeconds(1));
        // After the victim, i floods leave 1 + i entries in each map. Floods 0..9,999 fill them to 10,001 (the sweep at
        // flood 9,999 sees 10,000 and trims nothing); at flood 10,000 the sweep finds 10,001 unlocked entries, all
        // count 1, and evicts the one oldest: the victim, a second older than every flood.
        for (var i = 0; i <= 10_000; i++) {
            this.throttle.commitFailure("flood-" + i, "flood-" + i + ":unknown", null);
        }

        // A kept bucket holds 1, so these four failures would make 5 and lock; an evicted one restarts at 1 and stays
        // at 4
        for (var i = 0; i < 4; i++) {
            assertEquals(Status.INVALID_CREDENTIALS,
                    this.throttle.commitFailure("victim", victimKey, null).getStatus());
        }
        assertFalse(this.service.isLockedOut(victimKey), "the victim's bucket was evicted and restarted from 1");
    }
}
