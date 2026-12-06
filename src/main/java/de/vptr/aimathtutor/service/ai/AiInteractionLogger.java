package de.vptr.aimathtutor.service.ai;

import java.io.IOException;
import java.util.HashMap;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import org.jboss.logging.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;

import de.vptr.aimathtutor.dto.AiFeedbackDto;
import de.vptr.aimathtutor.dto.GraspableEventDto;
import de.vptr.aimathtutor.entity.AiInteractionEntity;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.repository.AiInteractionRepository;
import de.vptr.aimathtutor.repository.ExerciseRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.LogUtil;
import de.vptr.aimathtutor.util.StoredTextUtil;

/**
 * Service for logging AI tutor interactions to the database.
 */
@ApplicationScoped
public class AiInteractionLogger {

    private static final Logger LOG = Logger.getLogger(AiInteractionLogger.class);

    @Inject
    UserRepository userRepository;

    @Inject
    ExerciseRepository exerciseRepository;

    @Inject
    AiInteractionRepository aiInteractionRepository;

    @Inject
    ObjectMapper objectMapper;

    /**
     * Logs an AI interaction to the database for analytics. The expressions are stored without U+0000 and cut to
     * {@link AppConstants#AI_INPUT_MAX_LENGTH} code points.
     *
     * @param event
     *            the student's action
     * @param feedback
     *            the AI's feedback
     */
    @Transactional
    void logInteraction(final GraspableEventDto event, final AiFeedbackDto feedback) {
        try {
            final var interaction = new AiInteractionEntity();
            interaction.sessionId = event.sessionId;

            // Look up user and exercise if IDs are provided
            if (event.studentId != null) {
                interaction.user = this.userRepository.findById(event.studentId);
            }
            if (event.exerciseId != null) {
                interaction.exercise = this.exerciseRepository.findById(event.exerciseId);
            }

            // PostgreSQL text cannot hold U+0000, and there is no user to show a refusal to; the expressions are cut
            // to what the tutor reads, after the strip so that the count is of what is stored
            final var eventType = storedEventType(event.eventType);
            final var expressionBefore = storedInput(event.expressionBefore);
            final var expressionAfter = storedInput(event.expressionAfter);
            interaction.eventType = eventType;
            interaction.expressionBefore = expressionBefore;
            interaction.expressionAfter = expressionAfter;
            interaction.feedbackType = feedback.type != null ? feedback.type.toString() : "UNKNOWN";
            interaction.feedbackMessage = StoredTextUtil.withoutNul(feedback.message);
            interaction.confidenceScore = feedback.confidence;
            interaction.actionCorrect = Boolean.TRUE.equals(event.correct);
            try {
                final var contextMap = new HashMap<String, Object>();
                contextMap.put("eventType", eventType);
                contextMap.put("exprBeforeLen", lengthOf(expressionBefore));
                contextMap.put("exprAfterLen", lengthOf(expressionAfter));
                contextMap.put("actionCorrect", event.correct);
                interaction.conversationContext = this.objectMapper.writeValueAsString(contextMap);
            } catch (final IOException e) {
                LOG.error("Failed to serialize conversation context", e);
                interaction.conversationContext = null;
            }

            this.aiInteractionRepository.persist(interaction);
            LOG.debugf("Logged AI interaction: id=%s", interaction.id);
        } catch (final RuntimeException e) {
            LOG.error("Failed to log AI interaction", e);
            // Don't fail the request if logging fails
        }
    }

    /**
     * The event type as the {@code event_type} column stores it: without U+0000, cut to the column's length in code
     * points (never inside a surrogate pair), and {@code UNKNOWN} when null or blank after that: the entity's
     * {@code @NotBlank}, which Hibernate Validator tests with {@link String#isBlank()}.
     */
    private static String storedEventType(@Nullable final String eventType) {
        final var clean = StoredTextUtil.withoutNul(eventType);
        if (clean == null) {
            return "UNKNOWN";
        }
        final var cut = clean.codePointCount(0, clean.length()) > AppConstants.AI_EVENT_TYPE_MAX_LENGTH
                ? clean.substring(0, clean.offsetByCodePoints(0, AppConstants.AI_EVENT_TYPE_MAX_LENGTH)) : clean;
        return cut.isBlank() ? "UNKNOWN" : cut;
    }

    /**
     * A question or an expression as the log stores it: without U+0000, cut to {@link AppConstants#AI_INPUT_MAX_LENGTH}
     * code points.
     */
    @Nullable
    private static String storedInput(@Nullable final String text) {
        return StoredTextUtil.cut(StoredTextUtil.withoutNul(text), AppConstants.AI_INPUT_MAX_LENGTH);
    }

    /**
     * Log a student question and AI answer as an interaction. Used for recording conversational interactions in the
     * admin session details. The question is stored without U+0000 and cut to {@link AppConstants#AI_INPUT_MAX_LENGTH}
     * code points; the answer is stored as received. Marked as @Transactional to ensure proper persistence in async
     * contexts.
     *
     * @param sessionId
     *            the session identifier
     * @param userId
     *            the user ID
     * @param exerciseId
     *            the exercise ID
     * @param studentQuestion
     *            the student's question
     * @param aiAnswer
     *            the AI's answer
     */
    @Transactional
    void logQuestionInteraction(final String sessionId, final Long userId, final Long exerciseId,
            final String studentQuestion, final String aiAnswer) {
        try {
            LOG.debugf(
                    "Logging question interaction: sessionId=%s, userId=%s, exerciseId=%s, "
                            + "questionLen=%s, answerLen=%s",
                    LogUtil.safe(sessionId), LogUtil.safe(userId), LogUtil.safe(exerciseId), lengthOf(studentQuestion),
                    lengthOf(aiAnswer));

            // Create TWO separate records: one for student question, one for AI answer
            // This ensures they appear as separate rows in the admin session details

            final var question = storedInput(studentQuestion);
            final var answer = StoredTextUtil.withoutNul(aiAnswer);
            final var contextJson = this.questionContextJson(question, answer);

            // 1. Log the student question
            final var studentQuestionRecord = new AiInteractionEntity();
            studentQuestionRecord.sessionId = sessionId;
            studentQuestionRecord.eventType = "QUESTION";
            studentQuestionRecord.feedbackType = "QUESTION";
            studentQuestionRecord.studentMessage = question;
            studentQuestionRecord.conversationContext = contextJson;

            final var user = this.findQuestionUser(userId);
            studentQuestionRecord.user = user;

            final var exercise = this.findQuestionExercise(exerciseId);
            studentQuestionRecord.exercise = exercise;

            this.aiInteractionRepository.persist(studentQuestionRecord);
            LOG.debugf("Successfully logged student question: msgLen=%s, id=%s",
                    lengthOf(studentQuestionRecord.studentMessage), studentQuestionRecord.id);

            // 2. Log the AI answer as a separate record
            final var aiAnswerRecord = new AiInteractionEntity();
            aiAnswerRecord.sessionId = sessionId;
            aiAnswerRecord.eventType = "QUESTION_ANSWER";
            aiAnswerRecord.feedbackType = "ANSWER";
            aiAnswerRecord.feedbackMessage = answer;
            aiAnswerRecord.conversationContext = contextJson;

            aiAnswerRecord.user = user;
            aiAnswerRecord.exercise = exercise;

            this.aiInteractionRepository.persist(aiAnswerRecord);
            LOG.debugf("Successfully logged AI answer: msgLen=%s, id=%s", lengthOf(aiAnswerRecord.feedbackMessage),
                    aiAnswerRecord.id);
        } catch (final RuntimeException e) {
            LOG.error("Failed to log question interaction", e);
            // Don't fail the request if logging fails
        }
    }

    private static int lengthOf(@Nullable final String text) {
        return text != null ? text.length() : 0;
    }

    @Nullable
    private String questionContextJson(@Nullable final String studentQuestion, @Nullable final String aiAnswer) {
        try {
            final var contextMap = new HashMap<String, Object>();
            contextMap.put("questionLength", lengthOf(studentQuestion));
            contextMap.put("answerLength", lengthOf(aiAnswer));
            return this.objectMapper.writeValueAsString(contextMap);
        } catch (final IOException e) {
            LOG.error("Failed to serialize question context", e);
            return null;
        }
    }

    @Nullable
    private UserEntity findQuestionUser(@Nullable final Long userId) {
        if (userId == null) {
            return null;
        }
        final var user = this.userRepository.findById(userId);
        if (user == null) {
            LOG.warnf("User not found for logging question interaction: userId=%s", LogUtil.safe(userId));
        }
        return user;
    }

    @Nullable
    private ExerciseEntity findQuestionExercise(@Nullable final Long exerciseId) {
        if (exerciseId == null) {
            return null;
        }
        final var exercise = this.exerciseRepository.findById(exerciseId);
        if (exercise == null) {
            LOG.debugf("Exercise not found for logging question interaction: exerciseId=%s", LogUtil.safe(exerciseId));
        }
        return exercise;
    }
}
