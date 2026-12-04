package de.vptr.aimathtutor.dto;

import java.time.LocalDateTime;
import java.util.Locale;

import jakarta.annotation.Nullable;

/**
 * DTO for displaying a student's overall progress summary. Used in admin views to show aggregate statistics per
 * student.
 */
public class StudentProgressSummaryDto {

    @Nullable
    public String username;
    public int totalSessions;
    public int completedSessions;
    public int totalProblems;
    public int hintsUsed;
    public double averageActionsPerProblem;
    public double successRate;
    @Nullable
    public LocalDateTime lastActivity;

    /**
     * Constructs a StudentProgressSummaryDto with the specified parameters.
     */
    public StudentProgressSummaryDto(@Nullable final String username, final int totalSessions,
            final int completedSessions, final int totalProblems, final int hintsUsed,
            final double averageActionsPerProblem, final double successRate,
            @Nullable final LocalDateTime lastActivity) {
        this.username = username;
        this.totalSessions = totalSessions;
        this.completedSessions = completedSessions;
        this.totalProblems = totalProblems;
        this.hintsUsed = hintsUsed;
        this.averageActionsPerProblem = averageActionsPerProblem;
        this.successRate = successRate;
        this.lastActivity = lastActivity;
    }

    /**
     * Get completion rate as percentage string
     */
    public String getCompletionRatePercentage() {
        return this.totalSessions == 0 ? "0%"
                : String.format(Locale.ROOT, "%.1f%%", (double) this.completedSessions / this.totalSessions * 100);
    }

    /**
     * Get success rate as percentage string
     */
    public String getSuccessRatePercentage() {
        return String.format(Locale.ROOT, "%.1f%%", this.successRate * 100);
    }

    /**
     * Get average actions as formatted string
     */
    public String getFormattedAverageActions() {
        return String.format(Locale.ROOT, "%.1f", this.averageActionsPerProblem);
    }
}
