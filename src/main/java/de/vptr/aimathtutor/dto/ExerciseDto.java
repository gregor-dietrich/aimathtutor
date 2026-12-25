package de.vptr.aimathtutor.dto;

import jakarta.annotation.Nullable;
import jakarta.validation.constraints.Size;

import de.vptr.aimathtutor.util.AppConstants;

/**
 * DTO for exercise data.
 */
public class ExerciseDto {

    /**
     * Enumeration of difficulty levels for exercises and math problems. The database stores the constant names; the
     * lowercase values are the text UI components show.
     */
    public enum DifficultyLevel {

        BEGINNER("beginner"), INTERMEDIATE("intermediate"), ADVANCED("advanced"), EXPERT("expert");

        private final String value;

        DifficultyLevel(final String value) {
            this.value = value;
        }

        public String getValue() {
            return this.value;
        }

        @Override
        public String toString() {
            return this.value;
        }
    }

    @Nullable
    public String publicId;

    @Size(min = AppConstants.EXERCISE_TITLE_MIN_LENGTH, max = AppConstants.EXERCISE_TITLE_MAX_LENGTH,
            message = "Title must be between {min} and {max} characters")
    @Nullable
    public String title;

    @Size(min = AppConstants.EXERCISE_CONTENT_MIN_LENGTH, max = AppConstants.EXERCISE_CONTENT_MAX_LENGTH,
            message = "Content must be between {min} and {max} characters")
    @Nullable
    public String content;

    @Nullable
    public String lessonPublicId;

    @Nullable
    public Boolean published;

    @Nullable
    public Boolean commentable;

    @Nullable
    public Boolean graspableEnabled;

    @Size(max = AppConstants.EXERCISE_EXPRESSION_MAX_LENGTH,
            message = "Initial expression must not exceed {max} characters")
    @Nullable
    public String graspableInitialExpression;

    @Size(max = AppConstants.EXERCISE_EXPRESSION_MAX_LENGTH,
            message = "Target expression must not exceed {max} characters")
    @Nullable
    public String graspableTargetExpression;

    @Nullable
    public DifficultyLevel graspableDifficulty;

    @Size(max = AppConstants.EXERCISE_HINTS_MAX_LENGTH, message = "Hints must not exceed {max} characters")
    @Nullable
    public String graspableHints;

    /**
     * The version the caller loaded; a write is refused when the stored version differs. Null skips the check.
     */
    @Nullable
    public Long version;
}
