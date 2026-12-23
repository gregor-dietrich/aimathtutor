package de.vptr.aimathtutor.util;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Optional;

import jakarta.annotation.Nullable;

import com.vaadin.flow.component.HasValidation;
import com.vaadin.flow.component.datepicker.DatePicker;

/**
 * Utilities for admin view filter operations.
 */
public final class AdminFilterUtil {

    private AdminFilterUtil() {
    }

    /**
     * Checks that every filter field holds something that can be read.
     *
     * @param fields
     *            the filter fields
     * @return false if a field is invalid (warning shown)
     */
    public static boolean checkReadable(final HasValidation... fields) {
        // A field whose text cannot be read has no value, as an empty one does, but is marked invalid
        if (Arrays.stream(fields).anyMatch(HasValidation::isInvalid)) {
            NotificationUtil.showWarning("Please check the filter fields for errors");
            return false;
        }
        return true;
    }

    /**
     * Validates date range pickers and returns the selected range if valid.
     *
     * @param startPicker
     *            the start date picker
     * @param endPicker
     *            the end date picker
     * @return the validated date range, or empty if validation failed (warning shown)
     */
    public static Optional<DateRange> validateDateRange(final DatePicker startPicker, final DatePicker endPicker) {
        final LocalDate startDate = startPicker.getValue();
        final LocalDate endDate = endPicker.getValue();

        if (startDate == null || endDate == null) {
            NotificationUtil.showWarning("Please select both start and end dates");
            return Optional.empty();
        }

        return checkDateOrder(startDate, endDate) ? Optional.of(new DateRange(startDate, endDate)) : Optional.empty();
    }

    /**
     * Checks that a date range does not end before it starts; a missing date leaves that end open.
     *
     * @param startDate
     *            the first day, or null
     * @param endDate
     *            the last day, or null
     * @return false if the start date is after the end date (warning shown)
     */
    public static boolean checkDateOrder(@Nullable final LocalDate startDate, @Nullable final LocalDate endDate) {
        if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
            NotificationUtil.showWarning("Start date must not be after end date");
            return false;
        }
        return true;
    }

    /**
     * Immutable holder for a validated date range.
     */
    public record DateRange(LocalDate start, LocalDate end) {
    }
}
