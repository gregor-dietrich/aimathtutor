package de.vptr.aimathtutor.dto;

import jakarta.annotation.Nullable;
import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonValue;

import de.vptr.aimathtutor.util.AppConstants;

/**
 * DTO for exercise comments.
 */
public class CommentDto {

    /**
     * Enumeration of comment statuses. Maps to string values stored in the database and used in UI components.
     */
    public enum CommentStatus {
        VISIBLE("VISIBLE"), HIDDEN("HIDDEN"), DELETED("DELETED");

        private final String value;

        CommentStatus(final String value) {
            this.value = value;
        }

        @JsonValue
        public String getValue() {
            return this.value;
        }

        @Override
        public String toString() {
            return this.value;
        }

        /**
         * Converts a string value to the corresponding CommentStatus enum.
         *
         * @param value
         *            the string value to convert
         * @return the matching CommentStatus, or null if no match
         */
        @Nullable
        public static CommentStatus fromString(final String value) {
            if (value == null) {
                return null;
            }
            for (final CommentStatus status : values()) {
                if (status.value.equalsIgnoreCase(value)) {
                    return status;
                }
            }
            return null;
        }
    }

    @Nullable
    public String publicId;

    @Size(min = AppConstants.COMMENT_CONTENT_MIN_LENGTH, max = AppConstants.COMMENT_CONTENT_MAX_LENGTH,
            message = "Content must be between {min} and {max} characters")
    @Nullable
    public String content;

    // Required when creating a comment
    @Nullable
    public String exercisePublicId;

    // Internal numeric ID for UI component use
    @Nullable
    public Long exerciseId;

    // NEW: For threading support
    @Nullable
    public String parentCommentPublicId;

    // Internal numeric ID for UI component use
    @Nullable
    public Long parentCommentId;

    // NEW: For lesson comments (future extension)
    @Nullable
    public String lessonPublicId;

    // Internal numeric ID for UI component use
    @Nullable
    public Long lessonId;

    // NEW: For tracking which session the comment was made during
    @Nullable
    public String sessionId;
}
