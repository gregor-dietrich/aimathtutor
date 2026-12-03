package de.vptr.aimathtutor.event;

/**
 * CDI event fired by {@code CommentService} when the comment it saves brings its author to the daily comment limit. It
 * is observed after the transaction commits, so the limit is logged only for a comment that was stored.
 *
 * @param userId
 *            the ID of the author
 */
public record DailyCommentLimitReachedEvent(Long userId) {
}
