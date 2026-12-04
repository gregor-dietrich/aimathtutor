package de.vptr.aimathtutor.dto;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;

import jakarta.annotation.Nullable;

import de.vptr.aimathtutor.entity.StudentSessionEntity;

/**
 * DTO for displaying student session information in admin views. Contains computed fields and safe data for client
 * display.
 */
public class StudentSessionViewDto {

    @Nullable
    public String sessionId;
    @Nullable
    public String username;
    @Nullable
    public String exercisePublicId;
    @Nullable
    public String exerciseTitle;
    @Nullable
    public LocalDateTime startTime;
    @Nullable
    public LocalDateTime endTime;
    public boolean completed;
    public int actionsCount;
    public int correctActions;
    public int hintsUsed;
    @Nullable
    public String finalExpression;

    // Computed fields
    @Nullable
    public Long durationSeconds;
    public double successRate;

    /**
     * Constructs a StudentSessionViewDto from a StudentSessionEntity.
     */
    public StudentSessionViewDto(final StudentSessionEntity entity) {
        this.sessionId = entity.sessionId;
        this.startTime = entity.startTime;
        this.endTime = entity.endTime;
        this.completed = entity.completed;
        this.actionsCount = entity.actionsCount;
        this.correctActions = entity.correctActions;
        this.hintsUsed = entity.hintsUsed;
        this.finalExpression = entity.finalExpression;

        // Handle user information safely
        if (entity.user != null) {
            this.username = entity.user.username;
        }

        // Handle exercise information safely
        if (entity.exercise != null) {
            this.exercisePublicId = entity.exercise.publicId;
            this.exerciseTitle = entity.exercise.title;
        }

        // Compute duration only for completed sessions
        this.durationSeconds = entity.startTime != null && entity.endTime != null && entity.completed
                ? Duration.between(entity.startTime, entity.endTime).toSeconds() : null;
        this.successRate = entity.actionsCount > 0 ? (double) entity.correctActions / entity.actionsCount : 0.0;
    }

    /**
     * Get the formatted duration (HH:mm:ss, mm:ss or Ns), or null for an incomplete session or one without a start or
     * end time
     */
    @Nullable
    public String getFormattedDuration() {
        if (this.durationSeconds == null) {
            return null;
        }

        if (this.durationSeconds == 0) {
            return "0s";
        }

        final long totalSeconds = this.durationSeconds;
        final long hours = totalSeconds / 3600;
        final long minutes = totalSeconds % 3600 / 60;
        final long seconds = totalSeconds % 60;

        if (hours > 0) {
            return String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds);
        } else if (minutes > 0) {
            return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
        } else {
            return String.format(Locale.ROOT, "%ds", seconds);
        }
    }

    /**
     * Get success rate as percentage string
     */
    public String getSuccessRatePercentage() {
        return String.format(Locale.ROOT, "%.1f%%", this.successRate * 100);
    }
}
