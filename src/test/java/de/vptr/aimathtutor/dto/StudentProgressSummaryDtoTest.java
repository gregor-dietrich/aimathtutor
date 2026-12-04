package de.vptr.aimathtutor.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class StudentProgressSummaryDtoTest {

    private static StudentProgressSummaryDto summary(final int totalSessions, final int completedSessions,
            final double averageActions, final double successRate) {
        return new StudentProgressSummaryDto("student", totalSessions, completedSessions, 5, 2, averageActions,
                successRate, null);
    }

    @Test
    @DisplayName("The completion rate is 0% without sessions, even when completed sessions are non-zero")
    void completionRateWithoutSessions() {
        assertEquals("0%", summary(0, 0, 0.0, 0.0).getCompletionRatePercentage());
        assertEquals("0%", summary(0, 3, 0.0, 0.0).getCompletionRatePercentage());
    }

    @Test
    @DisplayName("The completion rate is the completed share of all sessions")
    void completionRateShare() {
        assertEquals(String.format("%.1f%%", 100.0 / 3), summary(3, 1, 0.0, 0.0).getCompletionRatePercentage());
        assertEquals(String.format("%.1f%%", 100.0), summary(4, 4, 0.0, 0.0).getCompletionRatePercentage());
    }

    @Test
    @DisplayName("The success rate is shown as a percentage")
    void successRatePercentage() {
        assertEquals(String.format("%.1f%%", 52.3), summary(1, 1, 0.0, 0.523).getSuccessRatePercentage());
        assertEquals(String.format("%.1f%%", 0.0), summary(1, 1, 0.0, 0.0).getSuccessRatePercentage());
    }

    @Test
    @DisplayName("The average actions are shown with one decimal")
    void formattedAverageActions() {
        assertEquals(String.format("%.1f", 103.0 / 51), summary(1, 1, 103.0 / 51, 0.0).getFormattedAverageActions());
        assertEquals(String.format("%.1f", 0.0), summary(1, 1, 0.0, 0.0).getFormattedAverageActions());
    }
}
