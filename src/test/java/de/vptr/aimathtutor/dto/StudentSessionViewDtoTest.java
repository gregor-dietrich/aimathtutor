package de.vptr.aimathtutor.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDateTime;

import jakarta.annotation.Nullable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.entity.StudentSessionEntity;

class StudentSessionViewDtoTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 1, 1, 10, 0, 0);

    private static StudentSessionViewDto view(final boolean completed, @Nullable final LocalDateTime endTime) {
        final var entity = new StudentSessionEntity();
        entity.completed = completed;
        entity.startTime = START;
        entity.endTime = endTime;
        return new StudentSessionViewDto(entity);
    }

    @Test
    @DisplayName("An incomplete session has no duration, although it has start and end times")
    void incompleteSessionHasNoDuration() {
        assertNull(view(false, START.plusSeconds(60)).getFormattedDuration());
    }

    @Test
    @DisplayName("A completed session without an end time has no duration")
    void completedWithoutEndHasNoDuration() {
        assertNull(view(true, null).getFormattedDuration());
    }

    @Test
    @DisplayName("A completed session's duration is Ns, mm:ss or HH:mm:ss")
    void formatsDuration() {
        assertEquals("0s", view(true, START).getFormattedDuration());
        assertEquals(String.format("%ds", 45), view(true, START.plusSeconds(45)).getFormattedDuration());
        assertEquals(String.format("%02d:%02d", 2, 5), view(true, START.plusSeconds(125)).getFormattedDuration());
        assertEquals(String.format("%02d:%02d:%02d", 1, 0, 5),
                view(true, START.plusSeconds(3605)).getFormattedDuration());
    }

    @Test
    @DisplayName("The success rate is zero without actions")
    void successRateWithoutActions() {
        final var dto = view(true, null);

        assertEquals(0.0, dto.successRate);
        assertEquals(String.format("%.1f%%", 0.0), dto.getSuccessRatePercentage());
    }

    @Test
    @DisplayName("The success rate is the correct share of the actions")
    void successRateShare() {
        final var entity = new StudentSessionEntity();
        entity.actionsCount = 10;
        entity.correctActions = 4;

        assertEquals(String.format("%.1f%%", 40.0), new StudentSessionViewDto(entity).getSuccessRatePercentage());
    }
}
