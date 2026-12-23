package de.vptr.aimathtutor.dto;

import java.io.Serializable;
import java.time.LocalDate;

import jakarta.annotation.Nullable;

import de.vptr.aimathtutor.util.SearchPatternUtil;

/**
 * The conditions of an admin exercise listing. All set conditions apply together; a null component sets none.
 *
 * @param text
 *            text the title or the content must contain, ignoring case; trimmed, and null when blank
 * @param startDate
 *            the first day of creation to include
 * @param endDate
 *            the last day of creation to include
 * @param userId
 *            the ID of the author
 * @param publishedOnly
 *            whether to leave out unpublished exercises
 */
public record ExerciseFilter(@Nullable String text, @Nullable LocalDate startDate, @Nullable LocalDate endDate,
        @Nullable Long userId, boolean publishedOnly) implements Serializable {

    /** Trims the text, and turns a blank one into null. */
    public ExerciseFilter {
        text = SearchPatternUtil.trimToNull(text);
    }
}
