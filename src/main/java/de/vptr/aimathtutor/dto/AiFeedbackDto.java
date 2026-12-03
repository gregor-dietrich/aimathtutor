package de.vptr.aimathtutor.dto;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import jakarta.annotation.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

/**
 * Represents AI-generated feedback for a student's math action. Contains hints, encouragement, corrections, and next
 * steps.
 */
@SuppressFBWarnings(value = "PA_PUBLIC_PRIMITIVE_ATTRIBUTE",
        justification = "Public fields used for Jackson JSON mapping and Panache-style DTOs")
public class AiFeedbackDto {

    /**
     * Enumeration of feedback types for AI responses. Indicates the nature and intent of the feedback provided to the
     * student.
     */
    public enum FeedbackType {
        POSITIVE, // Encouragement for correct action
        CORRECTIVE, // Pointing out an error
        HINT, // Providing a hint without giving away the answer
        SUGGESTION, // Suggesting a better approach
        NEUTRAL // Informational feedback
    }

    public FeedbackType type;

    public String message; // Main feedback message

    @JsonProperty("detailed_explanation")
    public String detailedExplanation; // Optional detailed explanation

    public List<String> hints; // Additional hints if student is stuck

    @JsonProperty("suggested_next_steps")
    public List<String> suggestedNextSteps; // What the student should try next

    @JsonProperty("related_concepts")
    public List<String> relatedConcepts; // Math concepts related to this feedback

    @Nullable
    public Double confidence; // AI confidence score (0.0 to 1.0)

    public LocalDateTime timestamp;

    @JsonProperty("session_id")
    @Nullable
    public String sessionId;

    /**
     * Constructs an AiFeedbackDto with default values.
     */
    public AiFeedbackDto() {
        this.timestamp = LocalDateTime.now(ZoneId.systemDefault());
        this.hints = new ArrayList<>();
        this.suggestedNextSteps = new ArrayList<>();
        this.relatedConcepts = new ArrayList<>();
        this.confidence = 0.5;
        this.type = FeedbackType.NEUTRAL;
        this.message = "";
        this.detailedExplanation = "";
        this.sessionId = "";
    }

    /**
     * Constructs an AiFeedbackDto with the specified type and message.
     */
    public AiFeedbackDto(final FeedbackType type, @Nullable final String message) {
        this();
        this.type = type;
        this.message = message != null ? message : "";
    }

    /**
     * Creates a positive feedback DTO with the specified message.
     */
    public static AiFeedbackDto positive(@Nullable final String message) {
        return new AiFeedbackDto(FeedbackType.POSITIVE, message);
    }

    /**
     * Creates a corrective feedback DTO with the specified message. Used when the student has made an error that needs
     * correction.
     *
     * @param message
     *            the corrective feedback message
     * @return an AiFeedbackDto with corrective feedback type
     */
    public static AiFeedbackDto corrective(@Nullable final String message) {
        return new AiFeedbackDto(FeedbackType.CORRECTIVE, message);
    }

    /**
     * Creates a hint feedback DTO with the specified message. Used when the student needs guidance without giving away
     * the complete answer.
     *
     * @param message
     *            the hint message
     * @return an AiFeedbackDto with hint feedback type
     */
    public static AiFeedbackDto hint(@Nullable final String message) {
        return new AiFeedbackDto(FeedbackType.HINT, message);
    }

    /**
     * Creates a suggestion feedback DTO with the specified message. Used when offering alternative approaches or
     * improvements.
     *
     * @param message
     *            the suggestion message
     * @return an AiFeedbackDto with suggestion feedback type
     */
    public static AiFeedbackDto suggestion(@Nullable final String message) {
        return new AiFeedbackDto(FeedbackType.SUGGESTION, message);
    }

    /**
     * Creates a neutral feedback DTO with the specified message. Used for informational feedback that is neither
     * positive nor corrective.
     *
     * @param message
     *            the neutral feedback message
     * @return an AiFeedbackDto with neutral feedback type
     */
    public static AiFeedbackDto neutral(@Nullable final String message) {
        return new AiFeedbackDto(FeedbackType.NEUTRAL, message);
    }

    /**
     * Creates an error feedback DTO with the specified message. Convenience method that creates corrective feedback for
     * error scenarios.
     *
     * @param message
     *            the error feedback message
     * @return an AiFeedbackDto with corrective feedback type
     */
    public static AiFeedbackDto error(@Nullable final String message) {
        return new AiFeedbackDto(FeedbackType.CORRECTIVE, message);
    }

    /**
     * Clamps the confidence score to the valid range [0.0, 1.0]; a NaN confidence becomes {@code null}.
     */
    public void clampConfidence() {
        if (this.confidence != null) {
            this.confidence = this.confidence.isNaN() ? null : Math.max(0.0, Math.min(1.0, this.confidence));
        }
    }

    /**
     * Gives each field a reply set to {@code null} its constructor default, as if the reply had omitted it: Jackson
     * writes an explicit {@code null} over the default, and these fields promise their readers a value.
     */
    public void replaceNulls() {
        final var defaults = new AiFeedbackDto();
        this.type = Objects.requireNonNullElse(this.type, defaults.type);
        this.message = Objects.requireNonNullElse(this.message, defaults.message);
        this.hints = Objects.requireNonNullElse(this.hints, defaults.hints);
        this.suggestedNextSteps = Objects.requireNonNullElse(this.suggestedNextSteps, defaults.suggestedNextSteps);
    }

    /**
     * Returns a string representation of the AiFeedbackDto.
     *
     * @return a string containing the feedback type, message, confidence, timestamp, and session ID
     */
    @Override
    public String toString() {
        return "AIFeedbackDto{" + "type=" + this.type + ", message='" + this.message + '\'' + ", confidence="
                + this.confidence + ", timestamp=" + this.timestamp + ", sessionId='" + this.sessionId + '\'' + '}';
    }
}
