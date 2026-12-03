package de.vptr.aimathtutor.dto;

import java.time.LocalDateTime;

import jakarta.annotation.Nullable;

import de.vptr.aimathtutor.entity.AiInteractionEntity;

/**
 * DTO for displaying AI interaction information in admin views. Used for analyzing AI feedback and student
 * interactions.
 */
public class AiInteractionViewDto {
    @Nullable
    public String studentMessage;
    @Nullable
    public String expressionBefore;
    @Nullable
    public String expressionAfter;
    @Nullable
    public String feedbackType;
    @Nullable
    public String feedbackMessage;
    @Nullable
    public LocalDateTime created;

    public AiInteractionViewDto() {
    }

    /**
     * Constructs an AiInteractionViewDto from an AiInteractionEntity.
     */
    public AiInteractionViewDto(final AiInteractionEntity entity) {
        if (entity != null) {
            this.studentMessage = entity.studentMessage;
            this.expressionBefore = entity.expressionBefore;
            this.expressionAfter = entity.expressionAfter;
            this.feedbackType = entity.feedbackType;
            this.feedbackMessage = entity.feedbackMessage;
            this.created = entity.created;
        }
    }
}
