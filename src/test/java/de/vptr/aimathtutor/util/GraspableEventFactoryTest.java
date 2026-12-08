package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("GraspableEventFactory")
class GraspableEventFactoryTest {

    private static final int BOUND = AppConstants.AI_INPUT_MAX_LENGTH;
    private static final String MARKER = "...[truncated]";

    @Test
    @DisplayName("createMathActionEvent stores each of the three texts over the bound cut, with the marker")
    void createMathActionEvent_cutsTexts() {
        final var event = GraspableEventFactory.createMathActionEvent("t".repeat(BOUND + 1), "b".repeat(BOUND + 1),
                "a".repeat(BOUND + 1), 7L);

        assertEquals("t".repeat(BOUND) + MARKER, event.eventType);
        assertEquals("b".repeat(BOUND) + MARKER, event.expressionBefore);
        assertEquals("a".repeat(BOUND) + MARKER, event.expressionAfter);
        assertEquals(7L, event.studentId);
    }

    @Test
    @DisplayName("createMathActionEvent stores texts at the bound unchanged")
    void createMathActionEvent_keepsTextsAtTheBound() {
        final var type = "t".repeat(BOUND);
        final var before = "b".repeat(BOUND);
        final var after = "a".repeat(BOUND);

        final var event = GraspableEventFactory.createMathActionEvent(type, before, after, null);

        assertEquals(type, event.eventType);
        assertEquals(before, event.expressionBefore);
        assertEquals(after, event.expressionAfter);
    }

    @Test
    @DisplayName("createMathActionEvent keeps an empty text for each null a crafted client sent")
    void createMathActionEvent_turnsNullsIntoEmptyTexts() {
        final var event = GraspableEventFactory.createMathActionEvent(null, null, null, null);

        assertEquals("", event.eventType);
        assertEquals("", event.expressionBefore);
        assertEquals("", event.expressionAfter);
    }
}
