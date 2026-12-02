package de.vptr.aimathtutor.service.security;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import de.vptr.aimathtutor.dto.AuthResultDto;
import de.vptr.aimathtutor.util.LogUtil;

/**
 * Applies the sign-in throttle's three buckets in {@link LoginAttemptService} to one sign-in: the account, the account
 * from one client, and the client. A sign-in that a locked bucket refuses gets no password check, and this class logs
 * it only at DEBUG; a failure that leaves a bucket locked is logged as a warning.
 */
@ApplicationScoped
public class LoginThrottle {

    private static final Logger LOG = Logger.getLogger(LoginThrottle.class);

    @Inject
    LoginAttemptService loginAttemptService;

    /**
     * Applies the three buckets in order: account, account from one client, client.
     *
     * @return the refusal if one of them is locked, or null if none is
     */
    @Nullable
    AuthResultDto check(final String usernameKey, final String usernameIpKey, @Nullable final String clientKey) {
        if (this.loginAttemptService.isAccountLockedOut(usernameKey)) {
            final long remaining = this.loginAttemptService.getRemainingAccountLockoutSeconds(usernameKey);
            LOG.debugf("Authentication throttled by account (%ss remaining)", remaining);
            return AuthResultDto.throttled();
        }

        // The username + client bucket keeps an attacker elsewhere from locking the account for everyone
        if (this.loginAttemptService.isLockedOut(usernameIpKey)) {
            final long remaining = this.loginAttemptService.getRemainingLockoutSeconds(usernameIpKey);
            LOG.debugf("Authentication throttled by username:ip (%ss remaining)", remaining);
            return AuthResultDto.throttled();
        }

        if (clientKey != null && this.loginAttemptService.isLockedOut(clientKey)) {
            final long remaining = this.loginAttemptService.getRemainingLockoutSeconds(clientKey);
            LOG.debugf("Authentication throttled by client %s (%ss remaining)", LogUtil.safe(clientKey), remaining);
            return AuthResultDto.throttled();
        }

        return null;
    }

    /**
     * Records a failed sign-in in each bucket it has a key for, and logs a warning for each bucket the failure leaves
     * locked.
     */
    void recordFailure(final String usernameKey, final String usernameIpKey, @Nullable final String clientKey) {
        warnOnLock(this.loginAttemptService.recordFailedAccountAttempt(usernameKey), "to one account");
        warnOnLock(this.loginAttemptService.recordFailedAttempt(usernameIpKey), "to one account from one client");
        if (clientKey != null) {
            warnOnLock(this.loginAttemptService.recordFailedAttempt(clientKey), "from client " + clientKey);
        }
    }

    /**
     * Records a successful sign-in: clears the account's failures and the username + client bucket, and credits the
     * client bucket as {@link LoginAttemptService#recordSuccessfulLogin} describes.
     */
    void recordSuccess(final String usernameKey, final String usernameIpKey, @Nullable final String clientKey) {
        this.loginAttemptService.recordSuccessfulAccountLogin(usernameKey);
        this.loginAttemptService.recordSuccessfulLogin(usernameIpKey, clientKey);
    }

    private static void warnOnLock(final long lockSeconds, final String bucket) {
        if (lockSeconds > 0) {
            LOG.warnf("Sign-ins %s are locked for %ss after repeated failures", LogUtil.safe(bucket), lockSeconds);
        }
    }
}
