package de.vptr.aimathtutor.service.ai;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import de.vptr.aimathtutor.dto.AiFeedbackDto;
import de.vptr.aimathtutor.dto.ChatMessageDto;
import de.vptr.aimathtutor.dto.ConversationContextDto;
import de.vptr.aimathtutor.dto.ExerciseDto.DifficultyLevel;
import de.vptr.aimathtutor.dto.GraspableEventDto;
import de.vptr.aimathtutor.dto.GraspableProblemDto;
import de.vptr.aimathtutor.exception.NonRetryableProviderException;
import de.vptr.aimathtutor.service.ProblemGeneratorService;
import de.vptr.aimathtutor.service.ai.provider.GoogleProvider;
import de.vptr.aimathtutor.service.ai.provider.MockProvider;
import de.vptr.aimathtutor.service.ai.provider.OllamaProvider;
import de.vptr.aimathtutor.service.ai.provider.OpenAiProvider;
import de.vptr.aimathtutor.service.ai.provider.ProviderInterface;
import de.vptr.aimathtutor.service.security.RateLimitService;
import de.vptr.aimathtutor.util.LogUtil;
import de.vptr.aimathtutor.util.VirtualThreads;

/**
 * AI Tutor Service - Analyzes student math actions and provides feedback.
 *
 * Configuration is loaded dynamically from AiConfigService, including: - Whether AI is enabled - Which AI provider to
 * use (mock, google, openai, ollama) - Prompt templates for question answering and math tutoring
 *
 * This service acts as an orchestrator, delegating actual AI provider calls to strategy implementations and logging to
 * AiInteractionLogger.
 */
@ApplicationScoped
public class AiTutorService {

    private static final Logger LOG = Logger.getLogger(AiTutorService.class);

    private static final Executor AI_EXECUTOR = VirtualThreads.perTask("ai-call-");

    /**
     * Graspable Math specific action names (from the actual GM API) that always warrant feedback: adding/subtracting
     * and multiplying/dividing both sides, simplifying fractions, distributing, factoring, collecting like terms and
     * the commutative and associative properties.
     */
    private static final List<String> GRASPABLE_SIGNIFICANT_TYPES = List.of("addsubinvert", "muldivinvert",
            "fractioncancel", "distribute", "factor", "collect", "commute", "associate");

    /** Generic action keywords (might be used by other math tools or custom actions) that warrant feedback. */
    private static final List<String> GENERIC_SIGNIFICANT_TYPES =
            List.of("simplify", "expand", "solve", "combine", "isolate", "substitute");

    /** Automatic simplification actions (including automatic number combining), skipped to reduce noise. */
    private static final List<String> AUTOMATIC_TYPES = List.of("postinteraction", "addsubnumbers", "autosimp");

    @Inject
    AiConfigService aiConfigService;

    @Inject
    MockProvider mockAiProvider;

    @Inject
    GoogleProvider googleAiProvider;

    @Inject
    OpenAiProvider openAiProvider;

    @Inject
    OllamaProvider ollamaAiProvider;

    @Inject
    ProblemGeneratorService problemGeneratorService;

    @Inject
    JsonRepairService jsonRepairService;

    @Inject
    AiInteractionLogger aiInteractionLogger;

    @Inject
    RateLimitService rateLimitService;

    /**
     * Analyzes a student's math action and provides AI feedback. Only provides feedback for significant actions to
     * reduce spam.
     *
     * Note: Not @Transactional because it calls long-running AI services. {@link #analyzeMathActionAndLogAsync} logs
     * the interaction through {@link AiInteractionLogger} after this method returns, in a transaction of its own.
     *
     * @param event
     *            The Graspable Math event containing the student's action
     * @param context
     *            Conversation context with recent actions, questions, and AI messages
     * @param userIdStr
     *            the user ID (as string) for rate limiting
     * @return AI-generated feedback, or null if no feedback needed
     */
    @Nullable
    AiFeedbackDto analyzeMathAction(final GraspableEventDto event, final ConversationContextDto context,
            final String userIdStr) {
        if (event == null) {
            throw new IllegalArgumentException("event cannot be null");
        }
        LOG.infof("Analyzing math action: eventType='%s', beforeLen=%s, afterLen=%s, contextActions=%s",
                LogUtil.safe(event.eventType), lengthOf(event.expressionBefore), lengthOf(event.expressionAfter),
                contextActionCount(context));

        // Load dynamic configuration
        if (!this.getConfigBoolean(AiConfigKeys.AI_TUTOR_ENABLED)) {
            LOG.debug("AI is disabled, returning null");
            return null; // Don't provide feedback if AI is disabled
        }

        // Check if problem is completed
        if (event.isComplete != null && event.isComplete) {
            LOG.info("Problem completed! Generating congratulatory feedback.");
            return this.generateCompletionFeedback(event);
        }

        // Filter out insignificant actions to reduce spam
        if (!this.isSignificantAction(event)) {
            LOG.infof("Skipping feedback for insignificant action: eventType='%s'", LogUtil.safe(event.eventType));
            return null;
        }

        // Load dynamic provider configuration
        final var aiProvider = this.aiConfigService.getConfigValue(AiConfigKeys.AI_TUTOR_PROVIDER);
        LOG.infof("Action is significant, generating feedback with provider: %s", LogUtil.safe(aiProvider));

        // Use different AI provider based on configuration
        final var provider = aiProvider.toLowerCase(Locale.ROOT);

        // Apply per-user rate limiting for non-mock providers
        if (!"mock".equals(provider) && !this.checkAiRateLimit(userIdStr)) {
            return AiFeedbackDto.hint("I'm receiving too many requests. Please wait a moment before your next action.");
        }

        return this.analyzeWith(provider, event, context);
    }

    @Nullable
    private AiFeedbackDto analyzeWith(final String provider, final GraspableEventDto event,
            final ConversationContextDto context) {
        return switch (provider) {
            case "google" -> this.safeAnalyze(this.googleAiProvider, event, context);
            case "openai" -> this.safeAnalyze(this.openAiProvider, event, context);
            case "ollama" -> this.safeAnalyze(this.ollamaAiProvider, event, context);
            default -> this.mockAiProvider.analyzeMathAction(event, context);
        };
    }

    private static int lengthOf(@Nullable final String text) {
        return text != null ? text.length() : 0;
    }

    private static int contextActionCount(@Nullable final ConversationContextDto context) {
        return context != null ? context.getRecentActions().size() : 0;
    }

    private static boolean containsAny(final String text, final List<String> keywords) {
        return keywords.stream().anyMatch(text::contains);
    }

    /**
     * Generates congratulatory feedback when a problem is completed.
     *
     * @param event
     *            The completion event
     * @return Congratulatory feedback message
     */
    private AiFeedbackDto generateCompletionFeedback(final GraspableEventDto event) {
        final String[] congratulatoryMessages = { "🎉 Excellent work! You've solved it correctly!",
                "🌟 Perfect! You reached the solution: " + event.expressionAfter,
                "👏 Outstanding! You've successfully completed the problem!",
                "✨ Great job! You've mastered this problem!", "🎯 Fantastic! You solved it: " + event.expressionAfter,
                "💯 Well done! You've reached the correct solution!", "🏆 Amazing work! Problem solved successfully!",
                "💪 Strong work! You crushed this problem!", "👍 Awesome! You got it right!",
                "🏅 Champion! You conquered this challenge!", "🎊 Congratulations! You nailed it!" };

        // Pick a random congratulatory message
        final int index = (int) (Math.random() * congratulatoryMessages.length);
        final var message = congratulatoryMessages[index];

        return AiFeedbackDto.positive(message);
    }

    /**
     * Checks per-user rate limiting for AI tutor calls. Atomically checks and records the call if allowed.
     *
     * @param userIdStr
     *            the user ID as a string
     * @return true if the call is within the rate limit and was recorded
     */
    private boolean checkAiRateLimit(final String userIdStr) {
        if (!this.rateLimitService.tryConsume(userIdStr)) {
            LOG.warnf("AI tutor rate limit exceeded for user: %s", LogUtil.safe(userIdStr));
            return false;
        }
        return true;
    }

    /**
     * Determines if an action is significant enough to warrant feedback. Helps reduce spammy feedback on every minor
     * change.
     */
    private boolean isSignificantAction(final GraspableEventDto event) {
        if (event.eventType == null) {
            return false;
        }

        final var type = event.eventType.toLowerCase(Locale.ROOT);

        if (containsAny(type, GRASPABLE_SIGNIFICANT_TYPES) || containsAny(type, GENERIC_SIGNIFICANT_TYPES)) {
            return true;
        }

        // Skip automatic simplification actions to reduce noise
        if (containsAny(type, AUTOMATIC_TYPES)) {
            LOG.debugf("Skipping automatic simplification: %s", LogUtil.safe(type));
            return false;
        }

        // For generic "change" or "math_step" events, check if expression actually
        // changed
        return (type.contains("change") || type.contains("math_step")) && event.expressionBefore != null
                && event.expressionAfter != null && !event.expressionBefore.equals(event.expressionAfter)
                && !event.expressionBefore.isEmpty();
    }

    /**
     * Answers a direct question from the student. Uses AI to provide contextual help based on the current problem
     * state.
     *
     * Note: Not @Transactional because it calls long-running AI services. {@link #answerQuestionAndLogAsync} logs the
     * interaction through {@link AiInteractionLogger} after this method returns, in a transaction of its own.
     *
     * @param question
     *            The student's question
     * @param currentExpression
     *            The current state of the problem (optional)
     * @param initialExpression
     *            The original problem state (optional)
     * @param targetExpression
     *            The target solution state (optional)
     * @param sessionId
     *            The session ID
     * @param context
     *            Conversation context with recent actions, questions, and AI messages
     * @param userIdStr
     *            the user ID (as string) for rate limiting
     * @return AI-generated answer
     */
    ChatMessageDto answerQuestion(final String question, @Nullable final String currentExpression,
            @Nullable final String initialExpression, @Nullable final String targetExpression, final String sessionId,
            final ConversationContextDto context, final String userIdStr) {
        if (question == null) {
            throw new IllegalArgumentException("question cannot be null");
        }
        LOG.debugf("Answering question (session: %s, questionLen: %s, contextActions: %s)", LogUtil.safe(sessionId),
                question.length(), contextActionCount(context));

        // Load dynamic configuration
        if (!this.getConfigBoolean(AiConfigKeys.AI_TUTOR_ENABLED)) {
            return ChatMessageDto.aiAnswer(
                    "I'm currently offline, but keep working on the problem! You can ask your teacher for help.");
        }

        // Use different AI provider based on configuration
        final var aiProvider = this.aiConfigService.getConfigValue(AiConfigKeys.AI_TUTOR_PROVIDER);
        final var provider = aiProvider.toLowerCase(Locale.ROOT);

        // Apply per-user rate limiting for non-mock providers
        if (!"mock".equals(provider) && !this.checkAiRateLimit(userIdStr)) {
            return ChatMessageDto
                    .aiAnswer("I'm receiving too many requests right now. Please wait a moment before asking again.");
        }

        var answer =
                this.answerWith(provider, question, currentExpression, initialExpression, targetExpression, context);

        // Strip leading and trailing quotation marks from AI response
        if (answer != null) {
            answer = this.jsonRepairService.stripQuotationMarks(answer);
        }

        final var message = ChatMessageDto.aiAnswer(answer);
        message.sessionId = sessionId;
        return message;
    }

    @Nullable
    private String answerWith(final String provider, final String question, @Nullable final String currentExpression,
            @Nullable final String initialExpression, @Nullable final String targetExpression,
            final ConversationContextDto context) {
        return switch (provider) {
            case "google" -> this.safeAnswer(this.googleAiProvider, question, currentExpression, initialExpression,
                    targetExpression, context);
            case "openai" -> this.safeAnswer(this.openAiProvider, question, currentExpression, initialExpression,
                    targetExpression, context);
            case "ollama" -> this.safeAnswer(this.ollamaAiProvider, question, currentExpression, initialExpression,
                    targetExpression, context);
            default -> this.mockAiProvider.answerQuestion(question, currentExpression, initialExpression,
                    targetExpression, context);
        };
    }

    /**
     * Async version of answerQuestion that returns a CompletableFuture. This allows the UI to show a typing indicator
     * while waiting for the response. Runs on this service's virtual threads ({@code ai-call-}), which carry no
     * request, transaction or servlet context; the call may outlive the request that started it. Cancelling the
     * returned future does not stop the provider call. It does not log the interaction; see
     * {@link #answerQuestionAndLogAsync}. The context is copied when the call starts, so a later change to it does not
     * reach this call. If a cancelled call then fails, the failure is logged only where a provider throws it; any other
     * failure is dropped with the future.
     */
    public CompletableFuture<ChatMessageDto> answerQuestionAsync(final String question,
            @Nullable final String currentExpression, @Nullable final String initialExpression,
            @Nullable final String targetExpression, final String sessionId, final ConversationContextDto context,
            final String userIdStr) {
        final var snapshot = snapshot(context);
        return CompletableFuture.supplyAsync(() -> this.answerQuestion(question, currentExpression, initialExpression,
                targetExpression, sessionId, snapshot, userIdStr), AI_EXECUTOR);
    }

    /**
     * Async version of answerQuestion that also logs the question and the answer as an interaction, for the session
     * details. The log is written on the same virtual thread ({@code ai-call-}) right after the answer, in a
     * transaction of its own, so the caller's continuation never writes to the database. A failure to log is logged and
     * does not fail the future. Cancelling the returned future does not stop the call or its log once they have
     * started. The context is copied when the call starts, so a later change to it does not reach this call. If a
     * cancelled call then fails, the failure is logged only where a provider throws it; any other failure is dropped
     * with the future.
     */
    public CompletableFuture<ChatMessageDto> answerQuestionAndLogAsync(final String question,
            @Nullable final String currentExpression, @Nullable final String initialExpression,
            @Nullable final String targetExpression, final String sessionId, final ConversationContextDto context,
            final Long userId, final Long exerciseId) {
        final var snapshot = snapshot(context);
        return CompletableFuture.supplyAsync(() -> {
            final var answer = this.answerQuestion(question, currentExpression, initialExpression, targetExpression,
                    sessionId, snapshot, String.valueOf(userId));
            this.logQuietly(() -> this.aiInteractionLogger.logQuestionInteraction(sessionId, userId, exerciseId,
                    question, answer.message != null ? answer.message : ""));
            return answer;
        }, AI_EXECUTOR);
    }

    /**
     * Async version of analyzeMathAction that also logs the feedback as an interaction. Runs on this service's virtual
     * threads ({@code ai-call-}), which carry no request, transaction or servlet context; the call may outlive the
     * request that started it. A feedback that is not null is logged on the same thread right after it was produced, in
     * a transaction of its own; a failure to log is logged and does not fail the future. Cancelling the returned future
     * does not stop the call or its log once they have started. The context is copied when the call starts, so a later
     * change to it does not reach this call. If a cancelled call then fails, the failure is logged only where a
     * provider throws it; any other failure is dropped with the future.
     */
    public CompletableFuture<AiFeedbackDto> analyzeMathActionAndLogAsync(final GraspableEventDto event,
            final ConversationContextDto context, final String userIdStr) {
        final var snapshot = snapshot(context);
        return CompletableFuture.supplyAsync(() -> {
            final var feedback = this.analyzeMathAction(event, snapshot, userIdStr);
            if (feedback != null) {
                this.logQuietly(() -> this.aiInteractionLogger.logInteraction(event, feedback));
            }
            return feedback;
        }, AI_EXECUTOR);
    }

    /** Copies the context on the caller's thread, where it is consistent. */
    private static ConversationContextDto snapshot(final ConversationContextDto context) {
        return new ConversationContextDto(context.getRecentActions(), context.getRecentQuestions(),
                context.getRecentAiMessages());
    }

    /** Runs a log write; a failure must not fail the future of an AI call that succeeded. */
    private void logQuietly(final Runnable logWrite) {
        try {
            logWrite.run();
        } catch (final Exception e) {
            LOG.error("Failed to log AI interaction", e);
        }
    }

    /**
     * Async version of generateProblem. Runs on this service's virtual threads ({@code ai-call-}), which carry no
     * request, transaction or servlet context. Cancelling the returned future does not stop the generation.
     */
    public CompletableFuture<GraspableProblemDto> generateProblemAsync(final DifficultyLevel difficulty,
            final GraspableProblemDto.ProblemCategory category) {
        return CompletableFuture.supplyAsync(() -> this.generateProblem(difficulty, category), AI_EXECUTOR);
    }

    /**
     * Generates a new math problem based on student performance.
     *
     * @param difficulty
     *            The difficulty level
     * @param category
     *            The problem category (type of math problem)
     * @return A new Graspable Math problem
     */
    GraspableProblemDto generateProblem(final DifficultyLevel difficulty,
            final GraspableProblemDto.ProblemCategory category) {
        return this.problemGeneratorService.generateProblem(difficulty, category);
    }

    // Provider call helpers with fallback to mock

    @Nullable
    private AiFeedbackDto safeAnalyze(final ProviderInterface provider, final GraspableEventDto event,
            final ConversationContextDto context) {
        if (!provider.isAvailable()) {
            LOG.warnf("%s not configured, falling back to mock AI", provider.getClass().getSimpleName());
            return this.mockAiProvider.analyzeMathAction(event, context);
        }
        try {
            return provider.analyzeMathAction(event, context);
        } catch (final NonRetryableProviderException e) {
            throw e;
        } catch (final RuntimeException e) {
            LOG.errorf(e, "Error using %s, falling back to mock", provider.getClass().getSimpleName());
            return this.mockAiProvider.analyzeMathAction(event, context);
        }
    }

    @Nullable
    private String safeAnswer(final ProviderInterface provider, final String question,
            @Nullable final String currentExpression, @Nullable final String initialExpression,
            @Nullable final String targetExpression, final ConversationContextDto context) {
        if (!provider.isAvailable()) {
            LOG.warnf("%s not configured, falling back to mock AI", provider.getClass().getSimpleName());
            return this.mockAiProvider.answerQuestion(question, currentExpression, initialExpression, targetExpression,
                    context);
        }
        try {
            return provider.answerQuestion(question, currentExpression, initialExpression, targetExpression, context);
        } catch (final NonRetryableProviderException e) {
            throw e;
        } catch (final RuntimeException e) {
            LOG.errorf(e, "Error using %s, falling back to mock", provider.getClass().getSimpleName());
            return this.mockAiProvider.answerQuestion(question, currentExpression, initialExpression, targetExpression,
                    context);
        }
    }

    private boolean getConfigBoolean(final String key) {
        return this.aiConfigService.getConfigValueAsBoolean(key,
                Boolean.parseBoolean(AiConfigService.defaultValue(key)));
    }
}
