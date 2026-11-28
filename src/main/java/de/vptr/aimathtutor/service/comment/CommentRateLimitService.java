package de.vptr.aimathtutor.service.comment;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.jboss.logging.Logger;

import de.vptr.aimathtutor.repository.CommentRepository;
import de.vptr.aimathtutor.util.LogUtil;

/**
 * Service for enforcing comment rate limits.
 */
@ApplicationScoped
public class CommentRateLimitService {

    private static final Logger LOG = Logger.getLogger(CommentRateLimitService.class);

    private static final long RATE_LIMIT_WINDOW_SECONDS = 5;
    private static final int RATE_LIMIT_DAILY = 200;

    @Inject
    CommentRepository commentRepository;

    /**
     * Checks rate limiting for a user. Enforces a 5-second window between comments and a daily limit of 200 comments.
     *
     * @param userId
     *            the user ID
     * @throws WebApplicationException
     *             if rate limit is exceeded
     */
    public void checkRateLimit(final Long userId) {
        if (userId == null) {
            throw new WebApplicationException("User ID is required", Response.Status.BAD_REQUEST);
        }
        // Check 5-second window using DB time to avoid timezone mismatches
        final long recentCount =
                this.commentRepository.countByUserInLastSeconds(userId, (int) RATE_LIMIT_WINDOW_SECONDS);

        if (recentCount > 0) {
            LOG.debugf("Rate limit exceeded (5-second window): userId=%s, recentCount=%s", LogUtil.safe(userId),
                    (Object) recentCount);
            throw new WebApplicationException("Please wait before posting another comment",
                    Response.Status.TOO_MANY_REQUESTS);
        }

        // Check daily limit using DB time to avoid timezone mismatches
        final long dailyCount = this.commentRepository.countByUserInLastDays(userId, 1);

        if (dailyCount >= RATE_LIMIT_DAILY) {
            LOG.warnf("Daily comment limit exceeded: userId=%s, dailyCount=%s, limit=%s", LogUtil.safe(userId),
                    LogUtil.safe(dailyCount), RATE_LIMIT_DAILY);
            throw new WebApplicationException("Daily comment limit exceeded", Response.Status.TOO_MANY_REQUESTS);
        }
    }
}
