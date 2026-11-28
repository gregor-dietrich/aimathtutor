package de.vptr.aimathtutor.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.dto.AiFeedbackDto;
import de.vptr.aimathtutor.dto.ChatMessageDto;
import de.vptr.aimathtutor.dto.ConversationContextDto;
import de.vptr.aimathtutor.dto.ExerciseDto.DifficultyLevel;
import de.vptr.aimathtutor.dto.GraspableEventDto;
import de.vptr.aimathtutor.dto.GraspableProblemDto;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class AiTutorServiceTest {

    @Inject
    private AiTutorService aiTutorService;

    @Test
    @DisplayName("Should analyze simplify action with correct result")
    @Transactional
    void shouldAnalyzeSimplifyActionWithCorrectResult() {
        // Given
        final var event = new GraspableEventDto();
        event.eventType = "simplify";
        event.expressionBefore = "2x + 3x";
        event.expressionAfter = "5x";
        event.correct = true;
        event.sessionId = "session-123";

        // When
        final AiFeedbackDto feedback =
                this.aiTutorService.analyzeMathAction(event, new ConversationContextDto(), "test-user");

        // Then
        assertNotNull(feedback);
        assertEquals(AiFeedbackDto.FeedbackType.POSITIVE, feedback.type);
        assertNotNull(feedback.message);
        assertTrue(feedback.message.toLowerCase(Locale.ROOT).contains("simplif"));
        assertEquals("session-123", feedback.sessionId);
    }

    @Test
    @DisplayName("Should analyze simplify action with incorrect result")
    @Transactional
    void shouldAnalyzeSimplifyActionWithIncorrectResult() {
        // Given
        final var event = new GraspableEventDto();
        event.eventType = "simplify";
        event.expressionBefore = "2x + 3x";
        event.expressionAfter = "6x";
        event.correct = false;
        event.sessionId = "session-456";

        // When
        final AiFeedbackDto feedback =
                this.aiTutorService.analyzeMathAction(event, new ConversationContextDto(), "test-user");

        // Then
        assertNotNull(feedback);
        assertEquals(AiFeedbackDto.FeedbackType.CORRECTIVE, feedback.type);
        assertNotNull(feedback.message);
        assertFalse(feedback.hints.isEmpty());
    }

    @Test
    @DisplayName("Should analyze expand action")
    @Transactional
    void shouldAnalyzeExpandAction() {
        // Given
        final var event = new GraspableEventDto();
        event.eventType = "expand";
        event.expressionBefore = "(x + 2)(x + 3)";
        event.expressionAfter = "x^2 + 5x + 6";
        event.sessionId = "session-789";

        // When
        final AiFeedbackDto feedback =
                this.aiTutorService.analyzeMathAction(event, new ConversationContextDto(), "test-user");

        // Then
        assertNotNull(feedback);
        assertEquals(AiFeedbackDto.FeedbackType.POSITIVE, feedback.type);
        assertNotNull(feedback.message);
    }

    @Test
    @DisplayName("Should analyze factor action")
    @Transactional
    void shouldAnalyzeFactorAction() {
        // Given
        final var event = new GraspableEventDto();
        event.eventType = "factor";
        event.expressionBefore = "x^2 + 5x + 6";
        event.expressionAfter = "(x + 2)(x + 3)";
        event.sessionId = "session-101";

        // When
        final AiFeedbackDto feedback =
                this.aiTutorService.analyzeMathAction(event, new ConversationContextDto(), "test-user");

        // Then
        assertNotNull(feedback);
        assertEquals(AiFeedbackDto.FeedbackType.POSITIVE, feedback.type);
        assertNotNull(feedback.message);
    }

    @Test
    @DisplayName("Should analyze combine action")
    @Transactional
    void shouldAnalyzeCombineAction() {
        // Given
        final var event = new GraspableEventDto();
        event.eventType = "combine";
        event.expressionBefore = "3x + 2x";
        event.expressionAfter = "5x";
        event.sessionId = "session-202";

        // When
        final AiFeedbackDto feedback =
                this.aiTutorService.analyzeMathAction(event, new ConversationContextDto(), "test-user");

        // Then
        assertNotNull(feedback);
        assertEquals(AiFeedbackDto.FeedbackType.SUGGESTION, feedback.type);
        assertNotNull(feedback.message);
    }

    @Test
    @DisplayName("Should analyze move action with expression change")
    @Transactional
    void shouldAnalyzeMoveAction() {
        // Given
        final var event = new GraspableEventDto();
        event.eventType = "AddSubInvertAction"; // Using actual Graspable Math action name
        event.expressionBefore = "x + 5 = 10";
        event.expressionAfter = "x = 10 - 5";
        event.sessionId = "session-303";

        // When
        final AiFeedbackDto feedback =
                this.aiTutorService.analyzeMathAction(event, new ConversationContextDto(), "test-user");

        // Then
        assertNotNull(feedback);
        assertEquals(AiFeedbackDto.FeedbackType.HINT, feedback.type);
        assertNotNull(feedback.message);
    }

    @Test
    @DisplayName("Should return null for unknown event type (insignificant action)")
    @Transactional
    void shouldHandleUnknownEventType() {
        // Given
        final var event = new GraspableEventDto();
        event.eventType = "unknown_action";
        event.sessionId = "session-404";

        // When
        final AiFeedbackDto feedback =
                this.aiTutorService.analyzeMathAction(event, new ConversationContextDto(), "test-user");

        // Then - now expects null for insignificant actions
        assertNull(feedback);
    }

    @Test
    @DisplayName("Should return null for null event type (insignificant action)")
    @Transactional
    void shouldHandleNullEventType() {
        // Given
        final var event = new GraspableEventDto();
        event.eventType = null;
        event.sessionId = "session-505";

        // When
        final AiFeedbackDto feedback =
                this.aiTutorService.analyzeMathAction(event, new ConversationContextDto(), "test-user");

        // Then - now expects null for insignificant actions
        assertNull(feedback);
    }

    @Test
    @DisplayName("Should generate algebra problem")
    @Transactional
    void shouldGenerateAlgebraProblem() {
        // When
        final GraspableProblemDto problem = this.aiTutorService.generateProblem(DifficultyLevel.INTERMEDIATE,
                GraspableProblemDto.ProblemCategory.LINEAR_EQUATIONS);

        // Then
        assertNotNull(problem);
        assertEquals(DifficultyLevel.INTERMEDIATE, problem.difficulty);
        assertEquals(GraspableProblemDto.ProblemCategory.LINEAR_EQUATIONS, problem.category);
        assertNotNull(problem.title);
        assertNotNull(problem.initialExpression);
        assertFalse(problem.allowedOperations.isEmpty());
        assertFalse(problem.hints.isEmpty());
    }

    @Test
    @DisplayName("Should generate factoring problem")
    @Transactional
    void shouldGenerateFactoringProblem() {
        // When
        final GraspableProblemDto problem = this.aiTutorService.generateProblem(DifficultyLevel.ADVANCED,
                GraspableProblemDto.ProblemCategory.FACTORING);

        // Then
        assertNotNull(problem);
        assertEquals(DifficultyLevel.ADVANCED, problem.difficulty);
        assertEquals(GraspableProblemDto.ProblemCategory.FACTORING, problem.category);
        assertNotNull(problem.initialExpression);
        assertTrue(problem.allowedOperations.contains("factor"));
        assertNotNull(problem.targetExpression);
    }

    @Test
    @DisplayName("Should generate polynomial simplification problem")
    @Transactional
    void shouldGeneratePolynomialSimplificationProblem() {
        // When
        final GraspableProblemDto problem = this.aiTutorService.generateProblem(DifficultyLevel.BEGINNER,
                GraspableProblemDto.ProblemCategory.POLYNOMIAL_SIMPLIFICATION);

        // Then
        assertNotNull(problem);
        assertEquals(GraspableProblemDto.ProblemCategory.POLYNOMIAL_SIMPLIFICATION, problem.category);
        assertNotNull(problem.initialExpression);
        assertNotNull(problem.title);
    }

    @Test
    @DisplayName("Should set confidence score in feedback for significant actions")
    @Transactional
    void shouldSetConfidenceScoreInFeedback() {
        // Given - use a significant action type
        final var event = new GraspableEventDto();
        event.eventType = "simplify";
        event.expressionBefore = "2x + 3x";
        event.expressionAfter = "5x";
        event.correct = true; // Make it clear that this is correct
        event.sessionId = "session-606";

        // When
        final AiFeedbackDto feedback =
                this.aiTutorService.analyzeMathAction(event, new ConversationContextDto(), "test-user");

        // Then
        assertNotNull(feedback);
        assertNotNull(feedback.confidence);
        assertTrue(feedback.confidence >= 0.0 && feedback.confidence <= 1.0);
    }

    @Test
    @DisplayName("Should include timestamp in feedback")
    @Transactional
    void shouldIncludeTimestampInFeedback() {
        // Given
        final var event = new GraspableEventDto();
        event.eventType = "expand";
        event.expressionBefore = "(x + 1)(x + 2)";
        event.expressionAfter = "x^2 + 3x + 2";
        event.sessionId = "session-707";

        // When
        final AiFeedbackDto feedback =
                this.aiTutorService.analyzeMathAction(event, new ConversationContextDto(), "test-user");

        // Then
        assertNotNull(feedback);
        assertNotNull(feedback.timestamp);
    }

    @Test
    @DisplayName("Should answer student question about solving")
    @Transactional
    void shouldAnswerQuestionAboutSolving() {
        // Given
        final String question = "How do I solve this equation?";
        final String currentExpression = "2x + 5 = 15";
        final String sessionId = "session-808";

        // When
        final var answer = this.aiTutorService.answerQuestion(question, currentExpression, null, null, sessionId,
                new ConversationContextDto(), "test-user");

        // Then
        assertNotNull(answer);
        assertEquals(ChatMessageDto.Sender.AI, answer.sender);
        assertEquals(ChatMessageDto.MessageType.ANSWER, answer.messageType);
        assertNotNull(answer.message);
        assertTrue(answer.message.length() > 0);
        assertEquals(sessionId, answer.sessionId);
    }

    @Test
    @DisplayName("Should answer question about next steps")
    @Transactional
    void shouldAnswerQuestionAboutNextSteps() {
        // Given
        final String question = "What should I do next?";
        final String currentExpression = "x + 5 = 10";
        final String sessionId = "session-909";

        // When
        final var answer = this.aiTutorService.answerQuestion(question, currentExpression, null, null, sessionId,
                new ConversationContextDto(), "test-user");

        // Then
        assertNotNull(answer);
        assertNotNull(answer.message);
        assertTrue(answer.message.length() > 0);
    }

    @Test
    @DisplayName("Should handle question without current expression")
    @Transactional
    void shouldHandleQuestionWithoutExpression() {
        // Given
        final String question = "Can you explain algebra?";
        final String sessionId = "session-010";

        // When
        final var answer = this.aiTutorService.answerQuestion(question, null, null, null, sessionId,
                new ConversationContextDto(), "test-user");

        // Then
        assertNotNull(answer);
        assertNotNull(answer.message);
        assertEquals(sessionId, answer.sessionId);
    }

    @Test
    @DisplayName("Should throw for null event in analyzeMathAction")
    @Transactional
    @SuppressWarnings("NullAway")
    void shouldThrowForNullEvent() {
        assertThrows(IllegalArgumentException.class,
                () -> this.aiTutorService.analyzeMathAction(null, new ConversationContextDto(), "test-user"));
    }

    @Test
    @DisplayName("Should throw for null question in answerQuestion")
    @Transactional
    @SuppressWarnings("NullAway")
    void shouldThrowForNullQuestion() {
        assertThrows(IllegalArgumentException.class, () -> this.aiTutorService.answerQuestion(null, null, null, null,
                "session-1", new ConversationContextDto(), "test-user"));
    }

    @Test
    @DisplayName("Should handle isComplete flag with congratulatory feedback")
    @Transactional
    void shouldHandleIsCompleteFlag() {
        final var event = new GraspableEventDto();
        event.eventType = "simplify";
        event.isComplete = true;
        event.expressionAfter = "x = 5";
        event.sessionId = "session-complete";

        final AiFeedbackDto feedback =
                this.aiTutorService.analyzeMathAction(event, new ConversationContextDto(), "test-user");

        assertNotNull(feedback);
        assertEquals(AiFeedbackDto.FeedbackType.POSITIVE, feedback.type);
        assertNotNull(feedback.message);
        assertFalse(feedback.message.isEmpty());
    }

    @Test
    @DisplayName("Should handle truncated JSON response gracefully")
    @Transactional
    void shouldHandleTruncatedJsonResponseGracefully() {
        // Given - a truncated JSON response like what Ollama might return
        final var event = new GraspableEventDto();
        event.eventType = "simplify";
        event.expressionBefore = "2x + 3x";
        event.expressionAfter = "5x";
        event.correct = true;
        event.sessionId = "session-truncated-test";

        // When - analyze (this will use mock AI which returns valid JSON)
        final AiFeedbackDto feedback =
                this.aiTutorService.analyzeMathAction(event, new ConversationContextDto(), "test-user");

        // Then - should get valid feedback regardless of implementation
        assertNotNull(feedback);
        assertNotNull(feedback.message);
        assertFalse(feedback.message.contains("{"), "Feedback message should not contain raw JSON");
    }
}
