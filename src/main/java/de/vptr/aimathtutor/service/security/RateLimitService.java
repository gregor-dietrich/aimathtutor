package de.vptr.aimathtutor.service.security;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import jakarta.annotation.Nullable;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;

import de.vptr.aimathtutor.util.ExecutorShutdownUtil;
import de.vptr.aimathtutor.util.LogUtil;

/**
 * In-memory per-user rate limiting service using a sliding window. Tracks timestamps of user actions and enforces
 * maximum calls per time window. Periodically evicts stale user entries to prevent unbounded memory growth.
 */
@ApplicationScoped
public class RateLimitService {

    private static final Logger LOG = Logger.getLogger(RateLimitService.class);
    private static final int AI_CALLS_PER_MINUTE = 10;
    private static final long WINDOW_SECONDS = 60;
    private static final long CLEANUP_INTERVAL_SECONDS = 300; // Run cleanup every 5 minutes

    private final Map<String, UserState> userStates = new ConcurrentHashMap<>();
    private final ScheduledExecutorService cleanupExecutor;

    /** Time source; replaced in tests to cross the window without waiting. */
    Clock clock = Clock.systemUTC();

    /**
     * Creates a new RateLimitService and starts the cleanup executor.
     */
    public RateLimitService() {
        this.cleanupExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            final Thread t = new Thread(r, "rate-limit-cleanup");
            t.setDaemon(true);
            return t;
        });
        // Schedule periodic cleanup of stale user entries
        final var _ = this.cleanupExecutor.scheduleAtFixedRate(this::cleanupStaleEntries, CLEANUP_INTERVAL_SECONDS,
                CLEANUP_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    /**
     * Removes user entries whose calls and last refusal are all older than the rate window. This prevents unbounded
     * memory growth from one-off user IDs. A recent refusal keeps its entry, so the refusal log level stays right.
     */
    void cleanupStaleEntries() {
        final Instant windowStart = this.clock.instant().minusSeconds(WINDOW_SECONDS);
        this.userStates.values().removeIf(state -> {
            final Instant lastRefusal = state.lastRefusal();
            return state.calls().stream().allMatch(ts -> ts.isBefore(windowStart))
                    && (lastRefusal == null || lastRefusal.isBefore(windowStart));
        });
    }

    /** Number of users with a tracked entry; package-private for tests, as {@link #cleanupStaleEntries()} is. */
    int trackedUsers() {
        return this.userStates.size();
    }

    /**
     * Shuts down the cleanup executor when the service is destroyed.
     */
    @PreDestroy
    public void shutdown() {
        ExecutorShutdownUtil.shutdownGracefully(this.cleanupExecutor, 5);
    }

    /**
     * Atomically checks if the user is allowed to make another AI tutor call, and if so, records it. This prevents race
     * conditions between check and record. Uses map.compute so each user's state is replaced in one step.
     *
     * <p>
     * A refusal is logged at WARN when the user had no refusal in the preceding window, and at DEBUG otherwise, so a
     * user who keeps retrying writes one WARN per limited stretch.
     *
     * @param userId
     *            the user identifier
     * @return true if the call was allowed and recorded, false if rate-limited
     * @throws IllegalArgumentException
     *             if the user ID is null or blank
     */
    public boolean tryConsume(final String userId) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("User ID is required");
        }

        final Instant now = this.clock.instant();
        final Instant windowStart = now.minusSeconds(WINDOW_SECONDS);

        final Outcome[] outcome = { Outcome.REFUSED_AGAIN };

        this.userStates.compute(userId, (ignored, state) -> {
            final List<Instant> recent = (state == null ? List.<Instant>of() : state.calls()).stream()
                    .filter(ts -> !ts.isBefore(windowStart)).toList();
            final Instant lastRefusal = state == null ? null : state.lastRefusal();

            if (recent.size() < AI_CALLS_PER_MINUTE) {
                outcome[0] = Outcome.ALLOWED;
                return new UserState(Stream.concat(recent.stream(), Stream.of(now)).toList(), lastRefusal);
            }
            outcome[0] = lastRefusal == null || lastRefusal.isBefore(windowStart) ? Outcome.REFUSED_FIRST
                    : Outcome.REFUSED_AGAIN;
            return new UserState(recent, now);
        });

        if (outcome[0] == Outcome.REFUSED_FIRST) {
            LOG.warnf("AI tutor rate limit reached for user %s; further refusals are logged at DEBUG until a minute "
                    + "passes without one", LogUtil.safe(userId));
        } else if (outcome[0] == Outcome.REFUSED_AGAIN) {
            LOG.debugf("AI tutor rate limit refused a call for user %s", LogUtil.safe(userId));
        }
        return outcome[0] == Outcome.ALLOWED;
    }

    private enum Outcome {
        ALLOWED, REFUSED_FIRST, REFUSED_AGAIN
    }

    /** A user's calls inside the window (unmodifiable) and the instant of their latest refusal, if any. */
    private record UserState(List<Instant> calls, @Nullable Instant lastRefusal) {
    }
}
