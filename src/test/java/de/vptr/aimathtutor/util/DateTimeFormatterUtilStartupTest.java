package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Locale;

import jakarta.annotation.Nullable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.quarkus.runtime.Startup;

@DisplayName("DateTimeFormatterUtil startup validation")
class DateTimeFormatterUtilStartupTest {

    private static DateTimeFormatterUtil util(@Nullable final String date, @Nullable final String dateTime) {
        final var util = new DateTimeFormatterUtil();
        util.dateFormat = date;
        util.dateTimeFormat = dateTime;
        return util;
    }

    @Test
    @DisplayName("null fields fall back to the defaults")
    void testInit_nullFields() {
        final var util = util(null, null);
        assertDoesNotThrow(util::init);
        assertEquals("2025-06-15", util.formatDate(LocalDate.of(2025, 6, 15)));
    }

    @Test
    @DisplayName("month and weekday names and a day period start")
    void testInit_textFields() {
        assertDoesNotThrow(util("EEEE, d. MMMM yyyy", "EEEE, d. MMMM yyyy, h:mm a B")::init);
    }

    @Test
    @DisplayName("names and week numbers follow English (US) rules whatever the default locale")
    void testInit_englishRules() {
        final var previous = Locale.getDefault();
        final var previousDisplay = Locale.getDefault(Locale.Category.DISPLAY);
        final var previousFormat = Locale.getDefault(Locale.Category.FORMAT);
        Locale.setDefault(Locale.GERMANY);
        try {
            final var util = util("EEEE d MMMM Y, 'week' w", "EEE d MMMM yyyy, h:mm B");
            util.init();
            assertEquals("Friday 1 January 2027, week 1", util.formatDate(LocalDate.of(2027, 1, 1)));
            assertEquals("Thu 4 December 2025, 9:30 in the morning",
                    util.formatDateTime(LocalDateTime.of(2025, 12, 4, 9, 30)));
        } finally {
            Locale.setDefault(previous);
            Locale.setDefault(Locale.Category.DISPLAY, previousDisplay);
            Locale.setDefault(Locale.Category.FORMAT, previousFormat);
        }
    }

    @ParameterizedTest(name = "{0} ''{2}'' refuses startup")
    @DisplayName("an unusable pattern refuses startup naming property and pattern")
    @CsvSource({ "app.date.format, date, 'dd.MM.yyyy bb'", "app.date.format, date, 'dd.MM.yyyy z'",
            "app.date.format, date, 'dd.MM.yyyy HH'", "app.date.format, date, 'd.pM.yyyy'",
            "app.date.format, date, 'dd ppppppppMMMM yyyy'", "app.date.format, date, 'ppppppppEEEE dd.MM.yyyy'",
            "app.datetime.format, dateTime, 'dd.MM.yyyy HH:mm bb'",
            "app.datetime.format, dateTime, 'dd.MM.yyyy HH:mm X'",
            "app.datetime.format, dateTime, 'dd.MM.yyyy ppppppppB'" })
    void testInit_invalidPattern(final String property, final String which, final String pattern) {
        final var util = "date".equals(which) ? util(pattern, "yyyy-MM-dd HH:mm:ss") : util("yyyy-MM-dd", pattern);
        final var e = assertThrows(IllegalStateException.class, util::init);
        final var message = String.valueOf(e.getMessage());
        assertTrue(message.contains(property), message);
        assertTrue(message.contains(pattern), message);
    }

    @Test
    @DisplayName("the bean is created eagerly at startup")
    void testClass_startupAnnotation() {
        assertNotNull(DateTimeFormatterUtil.class.getAnnotation(Startup.class));
    }
}
