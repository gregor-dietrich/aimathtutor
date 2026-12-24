package de.vptr.aimathtutor.dto;

import java.io.Serializable;
import java.time.LocalDate;

import jakarta.annotation.Nullable;

import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.util.SearchPatternUtil;

/**
 * The conditions of an admin comment listing. All set conditions apply together; a null component sets none.
 *
 * @param text
 *            text the content must contain, ignoring case; trimmed, and null when blank
 * @param startDate
 *            the first day of creation to include
 * @param endDate
 *            the last day of creation to include
 * @param userId
 *            the ID of the author
 * @param exerciseId
 *            the ID of the exercise
 * @param status
 *            the status; null includes every status, deleted and hidden too
 * @param minFlags
 *            the least number of flags; 0 or less sets no condition
 */
public record CommentFilter(@Nullable String text, @Nullable LocalDate startDate, @Nullable LocalDate endDate,
        @Nullable Long userId, @Nullable Long exerciseId, @Nullable CommentStatus status, int minFlags)
        implements Serializable {

    /** Trims the text, and turns a blank one into null. */
    public CommentFilter {
        text = SearchPatternUtil.trimToNull(text);
    }
}
