package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDate;
import java.time.LocalDateTime;

import jakarta.inject.Inject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class DateTimeFormatterUtilTest {

    @Inject
    DateTimeFormatterUtil util;

    @Test
    @DisplayName("dates use the configured dd.MM.yyyy format")
    void testFormatDate_defaultFormat() {
        final var formatter = DateTimeFormatterUtil.ofPattern(this.util.getDateFormat());
        assertEquals("15.06.2025", LocalDate.of(2025, 6, 15).format(formatter));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("formatDateTime returns null for null input")
    void testFormatDateTime_null() {
        assertNull(this.util.formatDateTime(null));
    }

    @Test
    @DisplayName("formatDateTime uses configured dd.MM.yyyy HH:mm:ss format")
    void testFormatDateTime_defaultFormat() {
        final String result = this.util.formatDateTime(LocalDateTime.of(2025, 6, 15, 10, 30, 45));
        assertEquals("15.06.2025 10:30:45", result);
    }
}
