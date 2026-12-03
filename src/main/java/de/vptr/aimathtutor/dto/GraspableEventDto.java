package de.vptr.aimathtutor.dto;

import java.time.LocalDateTime;

import jakarta.annotation.Nullable;

/**
 * Represents a student action in the Graspable Math workspace. This DTO captures events like simplify, expand, factor,
 * move, etc.
 */
public class GraspableEventDto {
    @Nullable
    public String eventType; // e.g., "simplify", "expand", "factor", "move", "combine"

    @Nullable
    public String expressionBefore; // The mathematical expression before the action

    @Nullable
    public String expressionAfter; // The mathematical expression after the action

    @Nullable
    public String actionDetails; // Additional context about the action (JSON string)

    @Nullable
    public Long studentId;

    @Nullable
    public Long exerciseId;

    @Nullable
    public String sessionId; // Unique identifier for this student session

    @Nullable
    public LocalDateTime timestamp;

    @Nullable
    public Boolean correct; // Whether the action was mathematically correct

    @Nullable
    public Boolean isComplete; // Whether this action resulted in problem completion

    public GraspableEventDto() {
    }

    /**
     * Constructs a GraspableEventDto with the specified parameters.
     */
    public GraspableEventDto(final String eventType, final String expressionBefore, final String expressionAfter,
            final Long studentId, final Long exerciseId, final String sessionId) {
        this();
        this.eventType = eventType;
        this.expressionBefore = expressionBefore;
        this.expressionAfter = expressionAfter;
        this.studentId = studentId;
        this.exerciseId = exerciseId;
        this.sessionId = sessionId;
    }

    @Override
    public String toString() {
        return "GraspableEventDto{" + "eventType='" + this.eventType + '\'' + ", expressionBefore='"
                + this.expressionBefore + '\'' + ", expressionAfter='" + this.expressionAfter + '\'' + ", studentId="
                + this.studentId + ", exerciseId=" + this.exerciseId + ", sessionId='" + this.sessionId + '\''
                + ", timestamp=" + this.timestamp + ", correct=" + this.correct + '}';
    }
}
