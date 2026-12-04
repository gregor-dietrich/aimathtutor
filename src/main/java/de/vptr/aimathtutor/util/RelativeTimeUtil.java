package de.vptr.aimathtutor.util;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

import jakarta.annotation.Nullable;

/**
 * Formats a point in time relative to now, in the short style used across the UI ("5m ago", "3h ago", "2d ago").
 * <p>
 * A time 30 days or older is shown as a date in the given date pattern instead, and a time in the future counts as
 * "just now".
 */
public final class RelativeTimeUtil {

    private static final long RELATIVE_DAYS_LIMIT = 30;

    private RelativeTimeUtil() {
        // Utility class
    }

    /**
     * Formats a time relative to the current time.
     *
     * @param time
     *            the time to format, may be null
     * @param datePattern
     *            the {@link DateTimeFormatter} pattern for a time 30 days or older, printed through
     *            {@link DateTimeFormatterUtil#ofPattern(String)}; a string rather than a formatter so that a
     *            Serializable component can keep it
     * @return the relative time, the formatted date, or {@code "unknown"} for null
     */
    public static String format(@Nullable final LocalDateTime time, final String datePattern) {
        return format(time, LocalDateTime.now(ZoneId.systemDefault()), datePattern);
    }

    static String format(@Nullable final LocalDateTime time, final LocalDateTime now, final String datePattern) {
        if (time == null) {
            return "unknown";
        }
        final var minutes = ChronoUnit.MINUTES.between(time, now);
        if (minutes < 1) {
            return "just now";
        }
        if (minutes < 60) {
            return minutes + "m ago";
        }
        final var hours = ChronoUnit.HOURS.between(time, now);
        if (hours < 24) {
            return hours + "h ago";
        }
        final var days = ChronoUnit.DAYS.between(time, now);
        if (days < RELATIVE_DAYS_LIMIT) {
            return days + "d ago";
        }
        return time.toLocalDate().format(DateTimeFormatterUtil.ofPattern(datePattern));
    }
}
