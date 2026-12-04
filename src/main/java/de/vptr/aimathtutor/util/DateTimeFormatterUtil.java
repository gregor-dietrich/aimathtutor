package de.vptr.aimathtutor.util;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import jakarta.annotation.Nullable;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkus.runtime.Startup;

/**
 * Utility class for formatting dates and datetimes according to application configuration. Configurable via
 * application.properties properties.
 * <p>
 * Both patterns are checked when the application starts: a pattern that is invalid, that holds a field its value type
 * lacks (a zone or offset, or a time of day in the date format, which is for dates only), or whose pad width (p) a
 * value overflows, refuses startup. Such a field in an optional section is left out instead.
 * <p>
 * Both patterns, and the dates {@link RelativeTimeUtil} shows in the date pattern, print through
 * {@link #ofPattern(String)}: in English, whatever the server's locale.
 */
@Startup
@ApplicationScoped
public class DateTimeFormatterUtil {

    private static final String DEFAULT_DATE_FORMAT = "yyyy-MM-dd";

    @ConfigProperty(name = "app.date.format", defaultValue = DEFAULT_DATE_FORMAT)
    @Nullable
    String dateFormat;

    @ConfigProperty(name = "app.datetime.format", defaultValue = "yyyy-MM-dd HH:mm:ss")
    @Nullable
    String dateTimeFormat;

    private DateTimeFormatter dateFormatter;
    private DateTimeFormatter dateTimeFormatter;

    @PostConstruct
    void init() {
        // Every day of a leap year, and for the datetime format also the start and end of every hour of its last day,
        // so that a pad width (p) only some month or weekday name, week, day of the year or time of day overflows fails
        final var dates = LocalDate.of(2000, 1, 1).datesUntil(LocalDate.of(2001, 1, 1)).toList();
        final var times = IntStream.range(0, 24).boxed()
                .flatMap(hour -> Stream.of(LocalTime.of(hour, 0), LocalTime.of(hour, 59, 59, 999_999_999)));
        this.dateFormatter = checkedFormatter("app.date.format", this.getDateFormat(), dates);
        this.dateTimeFormatter = checkedFormatter("app.datetime.format",
                this.dateTimeFormat != null ? this.dateTimeFormat : "yyyy-MM-dd HH:mm:ss",
                Stream.concat(dates.stream().map(date -> date.atTime(LocalTime.MAX)),
                        times.map(dates.getLast()::atTime)).toList());
    }

    /**
     * The formatter for a configured pattern, in English ({@link Locale#ENGLISH}) whatever the server's locale: text
     * such as month and day names and day periods prints in English, as the pages are written, and week numbers follow
     * US rules (weeks start on Sunday, and week 1 holds 1 January). {@link Locale#ROOT} would print full names
     * abbreviated.
     *
     * @param pattern
     *            a {@link DateTimeFormatter} pattern
     * @return the formatter
     * @throws IllegalArgumentException
     *             if the pattern is invalid
     */
    public static DateTimeFormatter ofPattern(final String pattern) {
        return DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH);
    }

    private static DateTimeFormatter checkedFormatter(final String property, final String pattern,
            final List<? extends TemporalAccessor> samples) {
        try {
            final var formatter = ofPattern(pattern);
            final var out = new StringBuilder();
            samples.forEach(sample -> formatter.formatTo(sample, out));
            return formatter;
        } catch (final IllegalArgumentException | DateTimeException e) {
            throw new IllegalStateException("Invalid %s '%s': %s".formatted(property, pattern, e.getMessage()), e);
        }
    }

    /**
     * Format a LocalDate using the configured date format
     *
     * @param date
     *            the LocalDate to format (may be null)
     * @return formatted date string, or null if input is null
     */
    @Nullable
    public String formatDate(final LocalDate date) {
        if (date == null || this.dateFormatter == null) {
            return null;
        }
        return date.format(this.dateFormatter);
    }

    /**
     * Format a LocalDateTime using the configured datetime format
     *
     * @param dateTime
     *            the LocalDateTime to format (may be null)
     * @return formatted datetime string, or null if input is null
     */
    @Nullable
    public String formatDateTime(final LocalDateTime dateTime) {
        if (dateTime == null || this.dateTimeFormatter == null) {
            return null;
        }
        return dateTime.format(this.dateTimeFormatter);
    }

    /**
     * Get the configured date format pattern
     */
    public String getDateFormat() {
        return this.dateFormat != null ? this.dateFormat : DEFAULT_DATE_FORMAT;
    }

    /**
     * Get the configured datetime format pattern
     */
    @Nullable
    public String getDateTimeFormat() {
        return this.dateTimeFormat;
    }
}
