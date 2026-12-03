package de.vptr.aimathtutor.dto;

import java.time.LocalDateTime;

import jakarta.annotation.Nullable;

import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.entity.CommentEntity;

/**
 * View DTO for comments used in UI grids and panels.
 */
public class CommentViewDto {
    @Nullable
    public String publicId;
    @Nullable
    public String content;
    @Nullable
    public String exerciseTitle;
    @Nullable
    public String username;
    @Nullable
    public LocalDateTime created;
    @Nullable
    public LocalDateTime lastEdit;

    @Nullable
    public CommentStatus status;
    @Nullable
    public Integer flagsCount;

    // Internal numeric ID for UI component use
    @Nullable
    public Long authorId;

    /**
     * Constructs a CommentViewDto from a comment entity.
     *
     * @param entity
     *            the comment entity to convert
     */
    public CommentViewDto(final CommentEntity entity) {
        this.publicId = entity.publicId;
        this.content = entity.content;
        this.created = entity.created;
        this.lastEdit = entity.lastEdit;
        this.status = entity.status != null ? entity.status : CommentStatus.VISIBLE;
        this.flagsCount = entity.flagsCount;

        if (entity.exercise != null) {
            this.exerciseTitle = entity.exercise.title;
        }

        if (entity.user != null) {
            this.username = entity.user.username;
            this.authorId = entity.user.id;
        }
    }

    /**
     * Converts this view DTO to a comment operation DTO for an edit or a delete.
     *
     * @return a {@link CommentDto} with this comment's public ID and content
     */
    public CommentDto toCommentDto() {
        final CommentDto dto = new CommentDto();
        dto.publicId = this.publicId;
        dto.content = this.content;
        return dto;
    }
}
