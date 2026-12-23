package de.vptr.aimathtutor.dto;

import java.io.Serializable;
import java.time.LocalDate;

import jakarta.annotation.Nullable;

import de.vptr.aimathtutor.util.SearchPatternUtil;

/**
 * The conditions of the admin session and progress listings. All set conditions apply together; a null component sets
 * none.
 *
 * @param text
 *            the text to search for; trimmed, and null when blank. The session listing matches it against the student's
 *            username and the exercise title, the progress listing against the student
 * @param startDate
 *            the first day on which a session may have started
 * @param endDate
 *            the last day on which a session may have started
 */
public record ActivityFilter(@Nullable String text, @Nullable LocalDate startDate, @Nullable LocalDate endDate)
        implements Serializable {

    /** Trims the text, and turns a blank one into null. */
    public ActivityFilter {
        text = SearchPatternUtil.trimToNull(text);
    }
}
