package de.vptr.aimathtutor.dto;

import jakarta.annotation.Nullable;
import jakarta.validation.constraints.Size;

import de.vptr.aimathtutor.util.AppConstants;

/**
 * DTO for exercise comments.
 */
public class CommentDto {

    /** The statuses of a comment. The database stores their names. */
    public enum CommentStatus {
        VISIBLE, HIDDEN, DELETED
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

    // NEW: For threading support
    @Nullable
    public String parentCommentPublicId;

    // NEW: For tracking which session the comment was made during
    @Nullable
    public String sessionId;
}
