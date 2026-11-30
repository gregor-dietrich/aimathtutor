package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;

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
    @DisplayName("shipped patterns initialise and format")
    void testInit_shippedPatterns() {
        final var util = util("dd.MM.yyyy", "dd.MM.yyyy HH:mm:ss");
        util.init();
        assertEquals("15.06.2025", util.formatDate(LocalDate.of(2025, 6, 15)));
    }

    @Test
    @DisplayName("null fields fall back to the defaults")
    void testInit_nullFields() {
        final var util = util(null, null);
        assertDoesNotThrow(util::init);
        assertEquals("2025-06-15", util.formatDate(LocalDate.of(2025, 6, 15)));
    }

    @ParameterizedTest(name = "{0} ''{2}'' refuses startup")
    @DisplayName("an unusable pattern refuses startup naming property and pattern")
    @CsvSource({ "app.date.format, date, 'dd.MM.yyyy bb'", "app.date.format, date, 'dd.MM.yyyy z'",
            "app.date.format, date, 'dd.MM.yyyy HH'", "app.datetime.format, dateTime, 'dd.MM.yyyy HH:mm bb'",
            "app.datetime.format, dateTime, 'dd.MM.yyyy HH:mm X'" })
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
