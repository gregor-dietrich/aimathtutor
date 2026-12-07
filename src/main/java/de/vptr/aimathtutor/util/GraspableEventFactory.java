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
     * Creates a math action event with the given parameters. The three texts a browser sent are stored cut (see
     * {@link StoredTextUtil#cutBrowserText(String)}).
     *
     * @param eventType
     *            the type of action
     * @param expressionBefore
     *            the expression before the action
     * @param expressionAfter
     *            the expression after the action
     * @param studentId
     *            the student ID (may be null)
     * @return the created event
     */
    public static GraspableEventDto createMathActionEvent(final String eventType, final String expressionBefore,
            final String expressionAfter, @Nullable final Long studentId) {
        final var event = new GraspableEventDto();
        event.eventType = StoredTextUtil.cutBrowserText(eventType);
        event.expressionBefore = StoredTextUtil.cutBrowserText(expressionBefore);
        event.expressionAfter = StoredTextUtil.cutBrowserText(expressionAfter);
        event.studentId = studentId;
        return event;
    }
}
