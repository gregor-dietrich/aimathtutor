package de.vptr.aimathtutor.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDateTime;

import jakarta.annotation.Nullable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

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

    @ParameterizedTest(name = "{0} s is {1}")
    @CsvSource({ "0, 0s", "45, 45s", "125, 02:05", "3605, 01:00:05" })
    @DisplayName("A completed session's duration is Ns, mm:ss or HH:mm:ss")
    void formatsDuration(final long seconds, final String expected) {
        assertEquals(expected, view(true, START.plusSeconds(seconds)).getFormattedDuration());
    }

    @Test
    @DisplayName("The success rate is 0% without actions")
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
