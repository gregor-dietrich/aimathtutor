package de.vptr.aimathtutor.service.ai.provider;

import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;

import de.vptr.aimathtutor.dto.AiFeedbackDto;
import de.vptr.aimathtutor.dto.ConversationContextDto;
import de.vptr.aimathtutor.dto.GraspableEventDto;

/**
 * Mock AI provider using rule-based logic. Provides reasonable feedback based on action type without calling external
 * services.
 */
@ApplicationScoped
public class MockProvider implements ProviderInterface {

    private static final String DEFAULT_ANSWER =
            "I'm here to help! Can you be more specific about what you're stuck on?";

    /** The context-aware answers by keyword; the first rule whose keywords the lower-cased question matches wins. */
    private static final List<KeywordRule> KEYWORD_RULES = List.of(
            new KeywordRule(q -> q.contains("how") && q.contains("solve"),
                    expression -> "To solve an equation, try to isolate the variable on one side. "
                            + "Work step by step, performing the same operation on both sides."),
            new KeywordRule(q -> q.contains("what") && (q.contains("next") || q.contains("do")),
                    MockProvider::nextStepAnswer),
            new KeywordRule(q -> q.contains("why") || q.contains("explain"),
                    expression -> "That's a great question! In algebra, we maintain balance by doing the same "
                            + "operation on both sides. This keeps the equation true."),
            new KeywordRule(q -> q.contains("stuck") || q.contains("help"),
                    expression -> "No worries! Try breaking it down into smaller steps. "
                            + "What's the first thing you can simplify or isolate?"),
            new KeywordRule(q -> q.contains("hint"),
                    expression -> "💡 Look for terms you can combine, or operations you can undo to isolate the "
                            + "variable."));

    /** An answer that may depend on the student's current expression. */
    @FunctionalInterface
    private interface Answer {
        String forExpression(@Nullable String currentExpression);
    }

    /** Answers a question whose lower-cased text the predicate matches. */
    private record KeywordRule(Predicate<String> matches, Answer answer) {
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    @Nullable
    public AiFeedbackDto analyzeMathAction(final GraspableEventDto event, final ConversationContextDto context) {
        if (event == null) {
            throw new IllegalArgumentException("event cannot be null");
        }

        // Analyze based on event type
        final var feedback =
                genericFeedback(event.eventType != null ? event.eventType.toLowerCase(Locale.ROOT) : "", event);
        if (feedback == null) {
            return null;
        }

        feedback.sessionId = event.sessionId;
        feedback.confidence = 0.85; // Mock confidence

        return feedback;
    }

    /** Feedback for the generic action names; anything else is tried as a Graspable Math action name. */
    @Nullable
    private static AiFeedbackDto genericFeedback(final String type, final GraspableEventDto event) {
        return switch (type) {
            case "simplify" -> simplifyFeedback(event);
            case "expand" -> {
                final var feedback = AiFeedbackDto.positive("Good expansion!");
                feedback.suggestedNextSteps.add("Now try to simplify the result");
                yield feedback;
            }
            case "factor" -> AiFeedbackDto.positive("Nice factoring!");
            case "combine" -> AiFeedbackDto.suggestion("Combining like terms - make sure they match!");
            default -> graspableFeedback(type, event);
        };
    }

    @Nullable
    private static AiFeedbackDto simplifyFeedback(final GraspableEventDto event) {
        if (event.correct != null && event.correct) {
            return AiFeedbackDto.positive("Great job! You simplified correctly.");
        }
        if (event.correct != null && !event.correct) {
            final var feedback = AiFeedbackDto.corrective("That simplification doesn't look quite right.");
            feedback.hints.add("Check if you applied the operation to both sides");
            return feedback;
        }
        // No correctness info provided - be less spammy
        return null; // Don't give feedback for unclear simplification
    }

    /** Feedback for the Graspable Math specific action names; null for unknown or minor actions. */
    @Nullable
    private static AiFeedbackDto graspableFeedback(final String type, final GraspableEventDto event) {
        return switch (type) {
            case "addsubinvertaction" -> {
                final var feedback =
                        AiFeedbackDto.hint("Good! You added/subtracted to both sides to maintain balance.");
                feedback.suggestedNextSteps.add("Continue simplifying to isolate the variable");
                yield feedback;
            }
            case "muldivinvertaction" -> {
                final var feedback = AiFeedbackDto.hint("Nice! You multiplied/divided both sides to maintain balance.");
                feedback.suggestedNextSteps.add("Simplify the result");
                yield feedback;
            }
            case "fractioncanceltermsaction" -> AiFeedbackDto.positive("Great job simplifying the fraction!");
            case "move" -> moveFeedback(event);
            // Don't give feedback for unknown or minor actions
            default -> null;
        };
    }

    /** No feedback when both expressions are present and equal. */
    @Nullable
    private static AiFeedbackDto moveFeedback(final GraspableEventDto event) {
        if (event.expressionBefore != null && event.expressionAfter != null
                && event.expressionBefore.equals(event.expressionAfter)) {
            return null; // No change, no feedback
        }
        return AiFeedbackDto.hint("Remember to change the sign when moving across the equals sign!");
    }

    @Override
    public String answerQuestion(final String question, @Nullable final String currentExpression,
            @Nullable final String initialExpression, @Nullable final String targetExpression,
            final ConversationContextDto context) {
        if (question == null || question.isBlank()) {
            return DEFAULT_ANSWER;
        }
        final var lowerQuestion = question.toLowerCase(Locale.ROOT);
        for (final KeywordRule rule : KEYWORD_RULES) {
            if (rule.matches().test(lowerQuestion)) {
                return rule.answer().forExpression(currentExpression);
            }
        }
        return DEFAULT_ANSWER;
    }

    private static String nextStepAnswer(@Nullable final String currentExpression) {
        if (currentExpression != null && currentExpression.contains("+")) {
            return "Try combining like terms or moving terms to isolate the variable.";
        }
        return "Look at what you have now and think about what operation would help "
                + "simplify or isolate the variable.";
    }
}
