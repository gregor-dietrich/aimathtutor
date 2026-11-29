package de.vptr.aimathtutor.service.ai.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;

import jakarta.inject.Inject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import de.vptr.aimathtutor.dto.AiFeedbackDto;
import de.vptr.aimathtutor.dto.AiFeedbackDto.FeedbackType;
import de.vptr.aimathtutor.dto.GraspableEventDto;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class MockProviderTest {

    @Inject
    MockProvider provider;

    @Test
    @DisplayName("isAvailable always returns true")
    void testIsAvailable() {
        assertTrue(this.provider.isAvailable());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction throws for null event")
    void testAnalyzeMathAction_nullEvent() {
        assertThrows(IllegalArgumentException.class, () -> this.provider.analyzeMathAction(null, null));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction returns POSITIVE feedback for correct simplify")
    void testAnalyzeMathAction_simplify_correct() {
        final var event = new GraspableEventDto("simplify", "x+1", "x+1", 1L, 1L, "s1");
        event.correct = true;
        final AiFeedbackDto feedback = this.provider.analyzeMathAction(event, null);
        assertNotNull(feedback);
        assertEquals(FeedbackType.POSITIVE, feedback.type);
        assertNotNull(feedback.message);
        assertFalse(feedback.message.isBlank());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction returns CORRECTIVE feedback for incorrect simplify")
    void testAnalyzeMathAction_simplify_incorrect() {
        final var event = new GraspableEventDto("simplify", "x+1", "x+2", 1L, 1L, "s1");
        event.correct = false;
        final AiFeedbackDto feedback = this.provider.analyzeMathAction(event, null);
        assertNotNull(feedback);
        assertEquals(FeedbackType.CORRECTIVE, feedback.type);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction returns null for simplify without correctness info")
    void testAnalyzeMathAction_simplify_noCorrectness() {
        final var event = new GraspableEventDto("simplify", "x+1", "x+1", 1L, 1L, "s1");
        event.correct = null;
        final AiFeedbackDto feedback = this.provider.analyzeMathAction(event, null);
        assertNull(feedback);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction returns POSITIVE feedback for expand")
    void testAnalyzeMathAction_expand() {
        final var event = new GraspableEventDto("expand", "x+1", "2x+2", 1L, 1L, "s1");
        final AiFeedbackDto feedback = this.provider.analyzeMathAction(event, null);
        assertNotNull(feedback);
        assertEquals(FeedbackType.POSITIVE, feedback.type);
        assertFalse(feedback.suggestedNextSteps.isEmpty(), "Expand should suggest a next step");
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction returns POSITIVE feedback for factor")
    void testAnalyzeMathAction_factor() {
        final var event = new GraspableEventDto("factor", "x^2+2x+1", "(x+1)^2", 1L, 1L, "s1");
        final AiFeedbackDto feedback = this.provider.analyzeMathAction(event, null);
        assertNotNull(feedback);
        assertEquals(FeedbackType.POSITIVE, feedback.type);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction returns SUGGESTION feedback for combine")
    void testAnalyzeMathAction_combine() {
        final var event = new GraspableEventDto("combine", "x+x", "2x", 1L, 1L, "s1");
        final AiFeedbackDto feedback = this.provider.analyzeMathAction(event, null);
        assertNotNull(feedback);
        assertEquals(FeedbackType.SUGGESTION, feedback.type);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction returns HINT feedback for AddSubInvertAction")
    void testAnalyzeMathAction_addSubInvert() {
        final var event = new GraspableEventDto("AddSubInvertAction", "x+1=3", "x=3-1", 1L, 1L, "s1");
        final AiFeedbackDto feedback = this.provider.analyzeMathAction(event, null);
        assertNotNull(feedback);
        assertEquals(FeedbackType.HINT, feedback.type);
        assertFalse(feedback.suggestedNextSteps.isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction returns HINT feedback for MulDivInvertAction")
    void testAnalyzeMathAction_mulDivInvert() {
        final var event = new GraspableEventDto("MulDivInvertAction", "2x=4", "x=2", 1L, 1L, "s1");
        final AiFeedbackDto feedback = this.provider.analyzeMathAction(event, null);
        assertNotNull(feedback);
        assertEquals(FeedbackType.HINT, feedback.type);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction returns POSITIVE for fractionCancelTermsAction")
    void testAnalyzeMathAction_fractionCancel() {
        final var event = new GraspableEventDto("fractionCancelTermsAction", "2/4", "1/2", 1L, 1L, "s1");
        final AiFeedbackDto feedback = this.provider.analyzeMathAction(event, null);
        assertNotNull(feedback);
        assertEquals(FeedbackType.POSITIVE, feedback.type);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction returns HINT for move when expression changed")
    void testAnalyzeMathAction_move_changed() {
        final var event = new GraspableEventDto("move", "x+1=3", "x=3-1", 1L, 1L, "s1");
        final AiFeedbackDto feedback = this.provider.analyzeMathAction(event, null);
        assertNotNull(feedback);
        assertEquals(FeedbackType.HINT, feedback.type);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction returns null for move when expression unchanged")
    void testAnalyzeMathAction_move_unchanged() {
        final var event = new GraspableEventDto("move", "x+1=3", "x+1=3", 1L, 1L, "s1");
        final AiFeedbackDto feedback = this.provider.analyzeMathAction(event, null);
        assertNull(feedback);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction returns null for unknown event type")
    void testAnalyzeMathAction_unknownType() {
        final var event = new GraspableEventDto("unknownAction", "x", "x", 1L, 1L, "s1");
        final AiFeedbackDto feedback = this.provider.analyzeMathAction(event, null);
        assertNull(feedback);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction returns null for null event type")
    void testAnalyzeMathAction_nullEventType() {
        final var event = new GraspableEventDto();
        event.eventType = null;
        final AiFeedbackDto feedback = this.provider.analyzeMathAction(event, null);
        assertNull(feedback);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction sets confidence to 0.85 on non-null result")
    void testAnalyzeMathAction_confidence() {
        final var event = new GraspableEventDto("expand", "x+1", "2x+2", 1L, 1L, "s1");
        final AiFeedbackDto feedback = this.provider.analyzeMathAction(event, null);
        assertNotNull(feedback);
        assertEquals(0.85, feedback.confidence);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction sets sessionId from event")
    void testAnalyzeMathAction_sessionId() {
        final var event = new GraspableEventDto("factor", "x^2", "(x)(x)", 1L, 1L, "my-session-42");
        final AiFeedbackDto feedback = this.provider.analyzeMathAction(event, null);
        assertNotNull(feedback);
        assertEquals("my-session-42", feedback.sessionId);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("answerQuestion returns non-blank response for how-to-solve question")
    void testAnswerQuestion_howToSolve() {
        final String answer = this.provider.answerQuestion("How do I solve this?", "x+1=3", "x+1=3", "x=2", null);
        assertNotNull(answer);
        assertFalse(answer.isBlank());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("answerQuestion returns non-blank response for what-next question")
    void testAnswerQuestion_whatNext() {
        final String answer = this.provider.answerQuestion("What should I do next?", "x+1=3", "x+1=3", "x=2", null);
        assertNotNull(answer);
        assertFalse(answer.isBlank());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("answerQuestion returns non-blank response for why question")
    void testAnswerQuestion_why() {
        final String answer = this.provider.answerQuestion("Why do we do that?", "x=2", "x+1=3", "x=2", null);
        assertNotNull(answer);
        assertFalse(answer.isBlank());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("answerQuestion returns non-blank response for stuck question")
    void testAnswerQuestion_stuck() {
        final String answer = this.provider.answerQuestion("I'm stuck, help!", "x+1=3", "x+1=3", "x=2", null);
        assertNotNull(answer);
        assertFalse(answer.isBlank());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("answerQuestion returns non-blank response for hint request")
    void testAnswerQuestion_hint() {
        final String answer = this.provider.answerQuestion("Can I get a hint?", "x+1=3", "x+1=3", "x=2", null);
        assertNotNull(answer);
        assertFalse(answer.isBlank());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("answerQuestion returns non-blank fallback for unrecognized question")
    void testAnswerQuestion_fallback() {
        final String answer = this.provider.answerQuestion("zzz random question xyz", "x+1=3", "x+1=3", "x=2", null);
        assertNotNull(answer);
        assertFalse(answer.isBlank());
    }

    private static final String SOLVE_ANSWER = "To solve an equation, try to isolate the variable on one side. "
            + "Work step by step, performing the same operation on both sides.";
    private static final String NEXT_WITH_PLUS_ANSWER =
            "Try combining like terms or moving terms to isolate the variable.";
    private static final String NEXT_PLAIN_ANSWER = "Look at what you have now and think about what operation would "
            + "help simplify or isolate the variable.";
    private static final String WHY_ANSWER = "That's a great question! In algebra, we maintain balance by doing the "
            + "same operation on both sides. This keeps the equation true.";
    private static final String STUCK_ANSWER = "No worries! Try breaking it down into smaller steps. "
            + "What's the first thing you can simplify or isolate?";
    private static final String HINT_ANSWER =
            "💡 Look for terms you can combine, or operations you can undo to isolate the variable.";
    private static final String DEFAULT_ANSWER =
            "I'm here to help! Can you be more specific about what you're stuck on?";

    static Stream<Arguments> questionAnswers() {
        return Stream.of(Arguments.of("How do I solve this?", "x+1=3", SOLVE_ANSWER),
                Arguments.of("What should I do next?", "x+1=3", NEXT_WITH_PLUS_ANSWER),
                Arguments.of("What should I do next?", "2x=4", NEXT_PLAIN_ANSWER),
                Arguments.of("What should I do next?", null, NEXT_PLAIN_ANSWER),
                Arguments.of("What comes next?", "x+1=3", NEXT_WITH_PLUS_ANSWER),
                Arguments.of("Why is that?", "x+1=3", WHY_ANSWER),
                Arguments.of("Please EXPLAIN it", "x+1=3", WHY_ANSWER),
                Arguments.of("I'm stuck", "x+1=3", STUCK_ANSWER),
                Arguments.of("Can you help me?", "x+1=3", STUCK_ANSWER),
                Arguments.of("Can I get a hint?", "x+1=3", HINT_ANSWER),
                Arguments.of("zzz random question xyz", "x+1=3", DEFAULT_ANSWER),
                Arguments.of("", "x+1=3", DEFAULT_ANSWER), Arguments.of("   ", "x+1=3", DEFAULT_ANSWER),
                // first matching rule wins
                Arguments.of("how do I solve this and why", "x+1=3", SOLVE_ANSWER),
                Arguments.of("why do I get stuck", "x+1=3", WHY_ANSWER),
                Arguments.of("What do I do? How do I solve it?", "x+1=3", SOLVE_ANSWER),
                Arguments.of("What do I do next? I'm stuck", "x+1=3", NEXT_WITH_PLUS_ANSWER),
                Arguments.of("I am stuck, give me a hint", "x+1=3", STUCK_ANSWER),
                // a rule needs all of its keywords: "what" alone, or "how" alone, falls through
                // to the next rule that matches, here the stuck rule
                Arguments.of("what is stuck, I need help", "x+1=3", STUCK_ANSWER),
                Arguments.of("what is this", "x+1=3", DEFAULT_ANSWER),
                Arguments.of("how is this", "x+1=3", DEFAULT_ANSWER));
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @MethodSource("questionAnswers")
    @DisplayName("answerQuestion returns the exact answer of the first matching keyword rule")
    void testAnswerQuestion_exactAnswer(final String question, final String currentExpression, final String expected) {
        assertEquals(expected, this.provider.answerQuestion(question, currentExpression, "x+1=3", "x=2", null));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("answerQuestion returns the default answer for a null question")
    void testAnswerQuestion_nullQuestion() {
        assertEquals(DEFAULT_ANSWER, this.provider.answerQuestion(null, "x+1=3", "x+1=3", "x=2", null));
    }
}
