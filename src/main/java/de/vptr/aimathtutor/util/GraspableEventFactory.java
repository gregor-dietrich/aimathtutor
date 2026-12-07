package de.vptr.aimathtutor.util;

import jakarta.annotation.Nullable;

import de.vptr.aimathtutor.dto.GraspableEventDto;

/**
 * Factory for creating GraspableEventDto instances.
 */
public final class GraspableEventFactory {

    private GraspableEventFactory() {
    }

    /**
     * Creates a math action event with the given parameters. The event keeps the three texts a browser sent cut, and an
     * empty text for a {@code null} (see {@link StoredTextUtil#cutBrowserText(String)}).
     *
     * @param eventType
     *            the type of action, as the browser sent it
     * @param expressionBefore
     *            the expression before the action, as the browser sent it
     * @param expressionAfter
     *            the expression after the action, as the browser sent it
     * @param studentId
     *            the student ID (may be null)
     * @return the created event
     */
    public static GraspableEventDto createMathActionEvent(@Nullable final String eventType,
            @Nullable final String expressionBefore, @Nullable final String expressionAfter,
            @Nullable final Long studentId) {
        final var event = new GraspableEventDto();
        event.eventType = StoredTextUtil.cutBrowserText(eventType);
        event.expressionBefore = StoredTextUtil.cutBrowserText(expressionBefore);
        event.expressionAfter = StoredTextUtil.cutBrowserText(expressionAfter);
        event.studentId = studentId;
        return event;
    }
}
