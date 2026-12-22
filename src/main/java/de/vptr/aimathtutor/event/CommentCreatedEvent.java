package de.vptr.aimathtutor.event;

/**
 * CDI Event fired when a comment is created. Used for real-time updates via Vaadin Push.
 *
 * @param exerciseId
 *            the ID of the exercise the comment belongs to
 */
public record CommentCreatedEvent(Long exerciseId) {
}
