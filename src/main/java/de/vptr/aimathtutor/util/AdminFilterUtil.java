package de.vptr.aimathtutor.util;

import java.util.Arrays;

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
     * Checks that a date range does not end before it starts; an empty picker leaves that end open.
     *
     * @param startDatePicker
     *            holds the first day
     * @param endDatePicker
     *            holds the last day
     * @return false if the start date is after the end date (warning shown)
     */
    public static boolean checkDateOrder(final DatePicker startDatePicker, final DatePicker endDatePicker) {
        final var startDate = startDatePicker.getValue();
        final var endDate = endDatePicker.getValue();
        if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
            NotificationUtil.showWarning("Start date must not be after end date");
            return false;
        }
        return true;
    }
}
