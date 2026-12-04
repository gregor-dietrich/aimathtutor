package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("RelativeTimeUtil")
class RelativeTimeUtilTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 30, 12, 0);
    private static final String PATTERN = "dd.MM.yyyy";

    @Test
    @DisplayName("null time is unknown")
    void testFormat_null() {
        assertEquals("unknown", RelativeTimeUtil.format(null, NOW, PATTERN));
    }

    @Test
    @DisplayName("a time in the future is just now")
    void testFormat_future() {
        assertEquals("just now", RelativeTimeUtil.format(NOW.plusMinutes(5), NOW, PATTERN));
    }

    @ParameterizedTest(name = "{0} ago is {1}")
    @DisplayName("boundaries between the units")
    @CsvSource({ "PT0S,just now", "PT59S,just now", "PT1M,1m ago", "PT59M,59m ago", "PT1H,1h ago", "PT23H59M,23h ago",
            "P1D,1d ago", "P29D,29d ago", "P30D,31.10.2026" })
    void testFormat_boundaries(final Duration ago, final String expected) {
        assertEquals(expected, RelativeTimeUtil.format(NOW.minus(ago), NOW, PATTERN));
    }

    @Test
    @DisplayName("the date pattern is honoured")
    void testFormat_pattern() {
        assertEquals("2026-10-31", RelativeTimeUtil.format(NOW.minusDays(30), NOW, "yyyy-MM-dd"));
    }

    @Test
    @DisplayName("an optional time of day in the date pattern is left out")
    void testFormat_optionalTime() {
        assertEquals("2026-10-31", RelativeTimeUtil.format(NOW.minusDays(30), NOW, "yyyy-MM-dd[ HH:mm]"));
    }

    @Test
    @DisplayName("month names are English whatever the default locale")
    void testFormat_englishNames() {
        final var previous = Locale.getDefault();
        final var previousDisplay = Locale.getDefault(Locale.Category.DISPLAY);
        final var previousFormat = Locale.getDefault(Locale.Category.FORMAT);
        Locale.setDefault(Locale.GERMANY);
        try {
            assertEquals("31 October 2026", RelativeTimeUtil.format(NOW.minusDays(30), NOW, "d MMMM yyyy"));
        } finally {
            Locale.setDefault(previous);
            Locale.setDefault(Locale.Category.DISPLAY, previousDisplay);
            Locale.setDefault(Locale.Category.FORMAT, previousFormat);
        }
    }
}
