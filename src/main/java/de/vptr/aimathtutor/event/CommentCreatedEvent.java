package de.vptr.aimathtutor.event;

/**
 * CDI Event fired when a comment is created. Used for real-time updates via Vaadin Push.
 */
public class CommentCreatedEvent {

    private final Long exerciseId;

    /**
     * Constructs a CommentCreatedEvent for a comment on the given exercise.
     */
    public CommentCreatedEvent(final Long exerciseId) {
        this.exerciseId = exerciseId;
    }

    /**
     * Get the exercise id the comment belongs to.
     */
    public Long getExerciseId() {
        return this.exerciseId;
    }
}
