package de.vptr.aimathtutor.service.security;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import jakarta.annotation.Nullable;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;

import de.vptr.aimathtutor.util.ExecutorShutdownUtil;

/**
 * In-memory service for tracking and throttling login attempts. The username+IP and client keys (an IPv4 address or an
 * IPv6 /64 prefix) use exponential backoff to mitigate brute-force attacks: the failure count of a key survives its
 * lock and is forgotten only an hour after the lock ends, so repeated lockouts escalate up to the one-hour cap. The
 * per-account bucket is a fixed window: 25 failures per 15 minutes, then a 10-minute lock. The caches are bounded
 * (10,000 unlocked entries plus the locked ones) with automatic cleanup to prevent DoS via unbounded growth.
 * <p>
 * A successful sign-in forgives the failures a client has recorded: its own account's, plus one for each account beyond
 * the first that signs in from that client within an hour (see {@link #recordSuccessfulLogin(String, String)}).
 * <p>
 * In production code only {@link LoginThrottle} records sign-ins, through the package-private record methods and under
 * its commit lock; {@link #makeRoom} runs the size-cap sweep before that lock.
 */
@ApplicationScoped
public class LoginAttemptService {

    private static final int MAX_ATTEMPTS = 5;
    private static final long BASE_LOCKOUT_SECONDS = 30;
    private static final long MAX_LOCKOUT_SECONDS = 3600; // 1 hour
    // A key's failures are forgotten this long after its lock ends, so that the next lock is longer
    private static final long FORGET_AFTER_SECONDS = 3600;
    // How long the accounts that signed in from one client are collected for the sign-in credit
    private static final long SIGN_IN_WINDOW_SECONDS = 3600;
    private static final int MAX_CACHE_SIZE = 10_000;
    private static final long CLEANUP_INTERVAL_SECONDS = 300; // 5 minutes

    // Windowed limits: at most maxAttempts from the first attempt of a window, then locked for lockSeconds after the
    // last one; the window restarts once it has passed, but a locked bucket restarts only once its lock has passed.
    private static final Policy ACCOUNT_POLICY = new Policy(25, 600, 900); // 10 min lock, 15 min window
    // Password changes, per session: 5 guesses per 15 minutes, so the cap cannot reset every minute
    private static final Policy PASSWORD_CHANGE_POLICY = new Policy(5, 900, 900);

    private final Map<String, LoginAttempt> attempts = new ConcurrentHashMap<>();
    // Per client key: the accounts that signed in within the current window. Holds no lock state.
    private final Map<String, SignInWindow> signIns = new ConcurrentHashMap<>();
    private final Map<String, WindowedAttempt> accountAttempts = new ConcurrentHashMap<>();
    // Own key space: login keys include the client-chosen username, so they must never share a map with the per-session
    // password-change tokens.
    private final Map<String, WindowedAttempt> passwordChangeAttempts = new ConcurrentHashMap<>();

    /** Time source; replaced in tests to cross the throttle windows without waiting. */
    Clock clock = Clock.systemUTC();

    private ScheduledExecutorService cleanupExecutor;

    @PostConstruct
    void init() {
        this.cleanupExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            final Thread t = new Thread(r, "LoginAttemptService-Cleanup");
            t.setDaemon(true);
            return t;
        });
        final var _ = this.cleanupExecutor.scheduleAtFixedRate(this::cleanupExpiredEntries, CLEANUP_INTERVAL_SECONDS,
                CLEANUP_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    @PreDestroy
    void destroy() {
        ExecutorShutdownUtil.shutdownGracefully(this.cleanupExecutor, 5);
    }

    /**
     * Removes expired entries, then evicts unlocked ones down to the size cap, to prevent unbounded memory growth. It
     * runs every 5 minutes and on demand, from {@link #makeRoom} and {@link #tryRecordPasswordChangeAttempt}, when a
     * key would be new to a full map.
     */
    private void cleanupExpiredEntries() {
        final var now = this.clock.instant();
        this.attempts.entrySet().removeIf(entry -> entry.getValue().isExpired(now));
        this.signIns.entrySet().removeIf(entry -> entry.getValue().isExpired(now));
        this.accountAttempts.entrySet().removeIf(entry -> entry.getValue().isExpired(ACCOUNT_POLICY, now));
        this.passwordChangeAttempts.entrySet()
                .removeIf(entry -> entry.getValue().isExpired(PASSWORD_CHANGE_POLICY, now));

        // If still over the limit, evict unlocked entries. The cap counts only unlocked entries; locked ones are kept
        // on top of it, because a size cap must never lift a lock: a locked bucket stops updating, so a flood of fresh
        // keys could wipe it. The locked population stays bounded by bcrypt throughput times lock length, because a
        // locked bucket records nothing. Eviction takes the lowest count first, then the oldest, so a flood of
        // count-1 keys cannot erase the escalation a key has earned.
        trimLowest(this.attempts, attempt -> !attempt.isLocked(now),
                Comparator.comparingInt((final LoginAttempt attempt) -> attempt.count)
                        .thenComparing(attempt -> attempt.lastAttempt));
        // A sign-in window holds no lock, so evicting one only withholds future credit. Fewest accounts go first.
        trimLowest(this.signIns, window -> true,
                Comparator.comparingInt((final SignInWindow window) -> window.accounts().size())
                        .thenComparing(SignInWindow::since));
        trimLowest(this.accountAttempts, attempt -> attempt.count < ACCOUNT_POLICY.maxAttempts,
                Comparator.comparingInt((final WindowedAttempt attempt) -> attempt.count)
                        .thenComparing(attempt -> attempt.lastAttempt));
        trimLowest(this.passwordChangeAttempts, attempt -> attempt.count < PASSWORD_CHANGE_POLICY.maxAttempts,
                Comparator.comparingInt((final WindowedAttempt attempt) -> attempt.count)
                        .thenComparing(attempt -> attempt.lastAttempt));
    }

    private static <V> void trimLowest(final Map<String, V> map, final Predicate<V> evictable,
            final Comparator<V> evictionOrder) {
        if (map.size() <= MAX_CACHE_SIZE) {
            return;
        }
        final var candidates = map.entrySet().stream().filter(entry -> evictable.test(entry.getValue())).toList();
        final var excess = candidates.size() - MAX_CACHE_SIZE;
        if (excess <= 0) {
            return;
        }
        candidates.stream().sorted(Map.Entry.comparingByValue(evictionOrder)).limit(excess)
                .forEach(entry -> map.remove(entry.getKey(), entry.getValue()));
    }

    /**
     * Records a failed login attempt for the given key (a username+client key or a client key). Returns the number of
     * seconds the client should wait before retrying. The count survives the lock (no failure is recorded while a key
     * is locked) and is forgotten only {@value #FORGET_AFTER_SECONDS} seconds after the lock ends, so each lock lasts
     * longer than the one before. {@link #makeRoom} enforces the size cap before it.
     *
     * @param key
     *            a username+client key or a client key (an IPv4 address or an IPv6 /64 prefix)
     * @return lockout duration in seconds
     */
    long recordFailedAttempt(final String key) {
        final var now = this.clock.instant();
        final LoginAttempt attempt = this.attempts.compute(key, (k, v) -> {
            if (v == null || v.isExpired(now)) {
                return new LoginAttempt(1, now);
            }
            return new LoginAttempt(v.count + 1, now);
        });

        return lockoutSeconds(attempt.count);
    }

    /**
     * Runs the size-cap sweep when one of a sign-in's keys would be new to a full map. {@link LoginThrottle} calls it
     * before its commit lock, so the sweep, which can scan and sort every entry, never runs inside the lock.
     * <p>
     * It takes no outcome on purpose. It tests every map either outcome could write, so a withheld right password and a
     * withheld wrong one cost the same at the cap. Do not narrow it to the maps one outcome writes.
     */
    void makeRoom(final String usernameKey, final String usernameIpKey, @Nullable final String clientKey) {
        if (fullAndMissing(this.attempts, usernameIpKey) || fullAndMissing(this.attempts, clientKey)
                || fullAndMissing(this.accountAttempts, usernameKey) || fullAndMissing(this.signIns, clientKey)) {
            this.cleanupExpiredEntries();
        }
    }

    private static boolean fullAndMissing(final Map<String, ?> map, @Nullable final String key) {
        return key != null && map.size() >= MAX_CACHE_SIZE && !map.containsKey(key);
    }

    /**
     * Records a failed login attempt for the account (username only).
     *
     * @param username
     *            the username
     * @return the lockout duration in seconds this failure starts, or 0 if it does not lock the account
     */
    long recordFailedAccountAttempt(final String username) {
        final var now = this.clock.instant();
        final var attempt =
                this.accountAttempts.compute(username, (k, v) -> WindowedAttempt.after(v, ACCOUNT_POLICY, now));
        return attempt.count >= ACCOUNT_POLICY.maxAttempts ? ACCOUNT_POLICY.lockSeconds : 0;
    }

    /**
     * Counts a password-change attempt of a session, unless the session is locked out. Check and count happen in one
     * atomic step, so concurrent attempts cannot exceed the cap. Each session has its own bucket, apart from the login
     * throttles: at most 5 attempts per 15 minutes from the first, and once 5 are used the session is locked until 15
     * minutes after the last.
     *
     * @param sessionToken
     *            the random per-session token
     * @return {@link PasswordChangeAttempt#LOCKED} if the session is locked out (nothing is counted then); otherwise
     *         the attempt may proceed, and it is {@link PasswordChangeAttempt#LAST_GUESS} when it uses the session's
     *         last guess (at most once per window), else {@link PasswordChangeAttempt#ALLOWED}
     */
    public PasswordChangeAttempt tryRecordPasswordChangeAttempt(final String sessionToken) {
        if (fullAndMissing(this.passwordChangeAttempts, sessionToken)) {
            this.cleanupExpiredEntries();
        }
        final var now = this.clock.instant();
        final var result = new AtomicReference<>(PasswordChangeAttempt.LOCKED);
        this.passwordChangeAttempts.compute(sessionToken, (k, v) -> {
            if (v != null && !v.isExpired(PASSWORD_CHANGE_POLICY, now)
                    && v.count >= PASSWORD_CHANGE_POLICY.maxAttempts) {
                return v;
            }
            final var counted = WindowedAttempt.after(v, PASSWORD_CHANGE_POLICY, now);
            result.set(counted.count == PASSWORD_CHANGE_POLICY.maxAttempts ? PasswordChangeAttempt.LAST_GUESS
                    : PasswordChangeAttempt.ALLOWED);
            return counted;
        });
        return Objects.requireNonNull(result.get());
    }

    /**
     * Clears the password-change attempts of a session, after it proved the current password.
     *
     * @param sessionToken
     *            the random per-session token
     */
    public void clearPasswordChangeAttempts(final String sessionToken) {
        this.passwordChangeAttempts.remove(sessionToken);
    }

    /**
     * Records a successful login. It forgives failures of the client bucket in two ways, and never touches a lock
     * beyond lowering that count: the username+client bucket is removed and its count is subtracted (the account's own
     * failures), and one more failure is forgiven for each account beyond the first that signs in from the client
     * within its {@value #SIGN_IN_WINDOW_SECONDS}-second sign-in window, so a school behind one NAT heals as its users
     * sign in. The first account of a window and a repeated account forgive nothing extra: an account holder could
     * otherwise shrink the bound on spraying other usernames by signing in between guesses. The credit is never banked:
     * with no client bucket, or a count already at zero, it does nothing. The client bucket is removed when nothing is
     * left, and keeps its last attempt otherwise. The failures of other usernames stay, beyond the credit.
     *
     * @param usernameIpKey
     *            the username+client key
     * @param clientKey
     *            the client key (IPv4 address or IPv6 /64 prefix), or null if the client is unknown
     */
    void recordSuccessfulLogin(final String usernameIpKey, @Nullable final String clientKey) {
        final var own = this.attempts.remove(usernameIpKey);
        if (clientKey == null) {
            return;
        }
        final var now = this.clock.instant();
        final var forgiven = own == null || own.isExpired(now) ? 0 : own.count;
        final var credit = this.signInCredit(usernameIpKey, clientKey, now);
        if (forgiven + credit == 0) {
            return;
        }
        this.attempts.computeIfPresent(clientKey, (k, v) -> {
            final var remaining = v.isExpired(now) ? 0 : v.count - forgiven - credit;
            return remaining > 0 ? new LoginAttempt(remaining, v.lastAttempt) : null;
        });
    }

    /**
     * Notes the account in the client's sign-in window, atomically per client.
     *
     * @return 1 if the account is new to a window that already holds another, else 0
     */
    private int signInCredit(final String account, final String clientKey, final Instant now) {
        final var credit = new AtomicInteger();
        this.signIns.compute(clientKey, (k, v) -> {
            if (v == null || v.isExpired(now)) {
                return new SignInWindow(now, Set.of(account));
            }
            if (v.accounts().contains(account)) {
                return v;
            }
            credit.set(1);
            final var accounts = new HashSet<>(v.accounts());
            accounts.add(account);
            return new SignInWindow(v.since(), Set.copyOf(accounts));
        });
        return credit.get();
    }

    /**
     * Records a successful login for an account, clearing previous failed account attempts.
     *
     * @param username
     *            the username
     */
    void recordSuccessfulAccountLogin(final String username) {
        this.accountAttempts.remove(username);
    }

    /**
     * Checks whether the given key is currently locked out due to too many failed attempts.
     *
     * @param key
     *            a username+client key or a client key (an IPv4 address or an IPv6 /64 prefix)
     * @return true if the key is locked out
     */
    public boolean isLockedOut(final String key) {
        final LoginAttempt attempt = this.attempts.get(key);
        if (attempt == null) {
            return false;
        }
        final var now = this.clock.instant();
        if (attempt.isExpired(now)) {
            this.attempts.remove(key, attempt);
            return false;
        }
        return attempt.isLocked(now);
    }

    /**
     * Checks whether the account is currently locked out.
     *
     * @param username
     *            the username
     * @return true if locked out
     */
    public boolean isAccountLockedOut(final String username) {
        final WindowedAttempt attempt = this.accountAttempts.get(username);
        if (attempt == null) {
            return false;
        }
        if (attempt.isExpired(ACCOUNT_POLICY, this.clock.instant())) {
            this.accountAttempts.remove(username, attempt);
            return false;
        }
        return attempt.count >= ACCOUNT_POLICY.maxAttempts;
    }

    /**
     * Returns the remaining lockout duration in seconds for the given key.
     *
     * @param key
     *            a username+client key or a client key (an IPv4 address or an IPv6 /64 prefix)
     * @return remaining lockout seconds, or 0 if not locked out
     */
    public long getRemainingLockoutSeconds(final String key) {
        final LoginAttempt attempt = this.attempts.get(key);
        return attempt == null ? 0 : attempt.remainingLockoutSeconds(this.clock.instant());
    }

    /**
     * Returns the remaining lockout duration in seconds for the account.
     *
     * @param username
     *            the username
     * @return remaining lockout seconds, or 0 if not locked out
     */
    public long getRemainingAccountLockoutSeconds(final String username) {
        final var now = this.clock.instant();
        final WindowedAttempt attempt = this.accountAttempts.get(username);
        if (attempt == null || attempt.isExpired(ACCOUNT_POLICY, now) || attempt.count < ACCOUNT_POLICY.maxAttempts) {
            return 0;
        }
        final long elapsed = ChronoUnit.SECONDS.between(attempt.lastAttempt, now);
        return Math.max(0, ACCOUNT_POLICY.lockSeconds - elapsed);
    }

    /** Lock length after {@code count} failures: none below the threshold, then doubling from 30 s up to the cap. */
    private static long lockoutSeconds(final int count) {
        // Any shift of 7 or more already exceeds the cap; 31 keeps 30 * 2^shift inside a long, so 1L << n never wraps
        // (Java masks the shift to 6 bits).
        return count < MAX_ATTEMPTS ? 0
                : Math.min(BASE_LOCKOUT_SECONDS * (1L << Math.min(count - MAX_ATTEMPTS, 31)), MAX_LOCKOUT_SECONDS);
    }

    /** The outcome of counting a password-change attempt. */
    public enum PasswordChangeAttempt {
        /** Counted, may proceed, and guesses remain after it. */
        ALLOWED,
        /** Counted, may proceed, and it uses the session's last guess, so a wrong password locks the session. */
        LAST_GUESS,
        /** The session is locked, nothing is counted. */
        LOCKED
    }

    private static final class LoginAttempt {
        final int count;
        final Instant lastAttempt;

        LoginAttempt(final int count, final Instant lastAttempt) {
            this.count = count;
            this.lastAttempt = lastAttempt;
        }

        long remainingLockoutSeconds(final Instant now) {
            return Math.max(0,
                    lockoutSeconds(this.count) - Math.max(0, ChronoUnit.SECONDS.between(this.lastAttempt, now)));
        }

        boolean isLocked(final Instant now) {
            return this.remainingLockoutSeconds(now) > 0;
        }

        boolean isExpired(final Instant now) {
            return ChronoUnit.SECONDS.between(this.lastAttempt, now) > lockoutSeconds(this.count)
                    + FORGET_AFTER_SECONDS;
        }
    }

    /** The accounts that signed in from one client since {@code since}; immutable, replaced on every change. */
    private record SignInWindow(Instant since, Set<String> accounts) {
        boolean isExpired(final Instant now) {
            return ChronoUnit.SECONDS.between(this.since, now) > SIGN_IN_WINDOW_SECONDS;
        }
    }

    /** Limits of a windowed throttle. */
    private record Policy(int maxAttempts, long lockSeconds, long windowSeconds) {
    }

    private static final class WindowedAttempt {
        final int count;
        final Instant firstAttempt;
        final Instant lastAttempt;

        WindowedAttempt(final int count, final Instant firstAttempt, final Instant lastAttempt) {
            this.count = count;
            this.firstAttempt = firstAttempt;
            this.lastAttempt = lastAttempt;
        }

        /** The state after one more attempt at {@code now}, restarting the window if the previous one is over. */
        static WindowedAttempt after(@Nullable final WindowedAttempt previous, final Policy policy, final Instant now) {
            if (previous == null || previous.isExpired(policy, now)) {
                return new WindowedAttempt(1, now, now);
            }
            return new WindowedAttempt(previous.count + 1, previous.firstAttempt, now);
        }

        boolean isExpired(final Policy policy, final Instant now) {
            if (this.count >= policy.maxAttempts) {
                return ChronoUnit.SECONDS.between(this.lastAttempt, now) > policy.lockSeconds;
            }
            return ChronoUnit.SECONDS.between(this.firstAttempt, now) > policy.windowSeconds;
        }
    }
}
