package de.vptr.aimathtutor.dto;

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
    public Long studentId;

    @Nullable
    public Long exerciseId;

    @Nullable
    public String sessionId; // Unique identifier for this student session

    @Nullable
    public Boolean correct; // Whether the action was mathematically correct

    @Nullable
    public Boolean isComplete; // Whether this action resulted in problem completion

    @Override
    public String toString() {
        return "GraspableEventDto{" + "eventType='" + this.eventType + '\'' + ", expressionBefore='"
                + this.expressionBefore + '\'' + ", expressionAfter='" + this.expressionAfter + '\'' + ", studentId="
                + this.studentId + ", exerciseId=" + this.exerciseId + ", sessionId='" + this.sessionId + '\''
                + ", correct=" + this.correct + '}';
    }
}
