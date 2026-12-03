package de.vptr.aimathtutor.service.comment;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.ValidationException;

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
     * The author's posts are serialized until commit, so the counts include every earlier post of the author and
     * exactly one post brings the author to the daily limit. Call it in the transaction that saves the comment: the
     * lock is held until that transaction ends.
     *
     * @param userId
     *            the user ID
     * @return {@code true} when the comment this check admits brings the user's count over the last day to the daily
     *         limit, so the caller can log it once that comment has committed; {@code false} otherwise
     * @throws IllegalArgumentException
     *             if the user ID is null
     * @throws ValidationException
     *             if the user posted within the last seconds or reached the daily limit
     */
    public boolean checkRateLimit(final Long userId) {
        if (userId == null) {
            throw new IllegalArgumentException("User ID is required");
        }
        this.commentRepository.lockCommentsOf(userId);
        // Check 5-second window using DB time to avoid timezone mismatches
        final long recentCount =
                this.commentRepository.countByUserInLastSeconds(userId, (int) RATE_LIMIT_WINDOW_SECONDS);

        if (recentCount > 0) {
            LOG.debugf("Rate limit exceeded (5-second window): userId=%s, recentCount=%s", LogUtil.safe(userId),
                    (Object) recentCount);
            throw new ValidationException("Please wait before posting another comment");
        }

        // Check daily limit using DB time to avoid timezone mismatches
        final long dailyCount = this.commentRepository.countByUserInLastDays(userId, 1);

        if (dailyCount >= RATE_LIMIT_DAILY) {
            LOG.debugf("Daily comment limit exceeded: userId=%s, dailyCount=%s, limit=%s", LogUtil.safe(userId),
                    LogUtil.safe(dailyCount), RATE_LIMIT_DAILY);
            throw new ValidationException("Daily comment limit exceeded");
        }
        return dailyCount + 1 == RATE_LIMIT_DAILY;
    }
}
