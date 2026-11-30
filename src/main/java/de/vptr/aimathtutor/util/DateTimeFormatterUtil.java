package de.vptr.aimathtutor.util;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;

import jakarta.annotation.Nullable;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkus.runtime.Startup;

/**
 * Utility class for formatting dates and datetimes according to application configuration. Configurable via
 * application.properties properties.
 * <p>
 * Both patterns are checked when the application starts: a pattern that is invalid, or that holds a field its value
 * type lacks (a zone or offset, or a time of day in the date format, which is for dates only), refuses startup.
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

    // The widest values, so that a pad width (p) only a later date or time would overflow fails at startup too
    private static final LocalDate DATE_SAMPLE = LocalDate.of(2000, 12, 31);
    private static final LocalDateTime DATE_TIME_SAMPLE = DATE_SAMPLE.atTime(LocalTime.MAX);

    private DateTimeFormatter dateFormatter;
    private DateTimeFormatter dateTimeFormatter;

    @PostConstruct
    void init() {
        this.dateFormatter = checkedFormatter("app.date.format", this.getDateFormat(), DATE_SAMPLE);
        this.dateTimeFormatter = checkedFormatter("app.datetime.format",
                this.dateTimeFormat != null ? this.dateTimeFormat : "yyyy-MM-dd HH:mm:ss", DATE_TIME_SAMPLE);
    }

    private static DateTimeFormatter checkedFormatter(final String property, final String pattern,
            final TemporalAccessor sample) {
        try {
            final var formatter = DateTimeFormatter.ofPattern(pattern);
            formatter.formatTo(sample, new StringBuilder());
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
