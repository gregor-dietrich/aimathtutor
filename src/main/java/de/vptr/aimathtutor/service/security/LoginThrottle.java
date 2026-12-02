package de.vptr.aimathtutor.service.security;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import de.vptr.aimathtutor.dto.AuthResultDto;
import de.vptr.aimathtutor.util.LogUtil;

/**
 * Applies the sign-in throttle's three buckets in {@link LoginAttemptService} to one sign-in: the account, the account
 * from one client, and the client. {@link #check} refuses a sign-in that a locked bucket already holds, before any
 * password check. After the password check, {@link #commitFailure} or {@link #commitSuccess} tests the buckets again
 * and records the outcome in one step under one lock, so sign-ins that overlap learn no more outcomes than consecutive
 * ones: one that a bucket locked during its password check is refused, and nothing is recorded, whether its password
 * was right or wrong. Refusals are logged only at DEBUG; a failure that leaves a bucket locked is logged as a warning.
 */
@ApplicationScoped
public class LoginThrottle {

    private static final Logger LOG = Logger.getLogger(LoginThrottle.class);

    /** A locked bucket, described for the log, and the seconds until it unlocks. */
    private record LockedBucket(String description, long remainingSeconds) {
    }

    private final LoginAttemptService loginAttemptService;

    /** Makes a commit's test of the three buckets and its record of the outcome one step. */
    private final Object lock = new Object();

    @Inject
    LoginThrottle(final LoginAttemptService loginAttemptService) {
        this.loginAttemptService = loginAttemptService;
    }

    /**
     * Applies the three buckets in order: account, account from one client, client.
     *
     * @return the refusal if one of them is locked, or null if none is
     */
    @Nullable
    AuthResultDto check(final String usernameKey, final String usernameIpKey, @Nullable final String clientKey) {
        final var locked = this.lockedBucket(usernameKey, usernameIpKey, clientKey);
        if (locked == null) {
            return null;
        }
        LOG.debugf("Authentication throttled by %s (%ss remaining)", LogUtil.safe(locked.description()),
                locked.remainingSeconds());
        return AuthResultDto.throttled();
    }

    /**
     * Commits a failed sign-in: THROTTLED, recording nothing, if a bucket locked during its password check; otherwise
     * records the failure in each bucket, logs a warning for each bucket the failure leaves locked, and answers invalid
     * credentials.
     */
    AuthResultDto commitFailure(final String usernameKey, final String usernameIpKey,
            @Nullable final String clientKey) {
        final var lockSeconds = new long[3];
        final var withheld = this.commitUnlessLocked(usernameKey, usernameIpKey, clientKey, () -> {
            lockSeconds[0] = this.loginAttemptService.recordFailedAccountAttempt(usernameKey);
            lockSeconds[1] = this.loginAttemptService.recordFailedAttempt(usernameIpKey);
            if (clientKey != null) {
                lockSeconds[2] = this.loginAttemptService.recordFailedAttempt(clientKey);
            }
        });
        if (withheld) {
            return AuthResultDto.throttled();
        }
        warnOnLock(lockSeconds[0], "to one account");
        warnOnLock(lockSeconds[1], "to one account from one client");
        if (clientKey != null) {
            warnOnLock(lockSeconds[2], "from client " + clientKey);
        }
        return AuthResultDto.invalidCredentials();
    }

    /**
     * Commits a successful sign-in: THROTTLED, recording nothing, if a bucket locked during its password check;
     * otherwise records the success, which clears the account's failures and the username + client bucket and credits
     * the client bucket as {@link LoginAttemptService#recordSuccessfulLogin} describes, and returns null.
     */
    @Nullable
    AuthResultDto commitSuccess(final String usernameKey, final String usernameIpKey,
            @Nullable final String clientKey) {
        final var withheld = this.commitUnlessLocked(usernameKey, usernameIpKey, clientKey, () -> {
            this.loginAttemptService.recordSuccessfulAccountLogin(usernameKey);
            this.loginAttemptService.recordSuccessfulLogin(usernameIpKey, clientKey);
        });
        return withheld ? AuthResultDto.throttled() : null;
    }

    /**
     * Runs {@code record} only if no bucket is locked, testing and recording under one lock. The size-cap sweep runs
     * before the lock and the logging after it, so the lock holds nothing but the test and the map operations.
     *
     * @return true if a locked bucket withheld the outcome, and nothing was recorded
     */
    private boolean commitUnlessLocked(final String usernameKey, final String usernameIpKey,
            @Nullable final String clientKey, final Runnable record) {
        this.loginAttemptService.makeRoom(usernameKey, usernameIpKey, clientKey);
        final LockedBucket locked;
        synchronized (this.lock) {
            locked = this.lockedBucket(usernameKey, usernameIpKey, clientKey);
            if (locked == null) {
                record.run();
            }
        }
        if (locked == null) {
            return false;
        }
        LOG.debugf("Authentication outcome withheld: %s locked during the password check (%ss remaining)",
                LogUtil.safe(locked.description()), locked.remainingSeconds());
        return true;
    }

    /**
     * Tests the three buckets in order: account, account from one client, client.
     *
     * @return the first locked one, or null if none is
     */
    @Nullable
    private LockedBucket lockedBucket(final String usernameKey, final String usernameIpKey,
            @Nullable final String clientKey) {
        if (this.loginAttemptService.isAccountLockedOut(usernameKey)) {
            return new LockedBucket("account", this.loginAttemptService.getRemainingAccountLockoutSeconds(usernameKey));
        }

        // The username + client bucket keeps an attacker elsewhere from locking the account for everyone
        if (this.loginAttemptService.isLockedOut(usernameIpKey)) {
            return new LockedBucket("username:ip", this.loginAttemptService.getRemainingLockoutSeconds(usernameIpKey));
        }

        if (clientKey != null && this.loginAttemptService.isLockedOut(clientKey)) {
            return new LockedBucket("client " + clientKey,
                    this.loginAttemptService.getRemainingLockoutSeconds(clientKey));
        }

        return null;
    }

    private static void warnOnLock(final long lockSeconds, final String bucket) {
        if (lockSeconds > 0) {
            LOG.warnf("Sign-ins %s are locked for %ss after repeated failures", LogUtil.safe(bucket), lockSeconds);
        }
    }
}
