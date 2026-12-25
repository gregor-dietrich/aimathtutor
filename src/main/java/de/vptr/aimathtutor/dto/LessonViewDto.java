package de.vptr.aimathtutor.dto;

import java.util.List;

import jakarta.annotation.Nullable;

import de.vptr.aimathtutor.entity.LessonEntity;

/**
 * View DTO for lessons used in UI trees and lists, with computed child and published-exercise counts.
 */
public class LessonViewDto {
    @Nullable
    public String publicId;
    @Nullable
    public String name;
    @Nullable
    public String parentPublicId;
    @Nullable
    public String parentName;
    public boolean isRootLesson;
    public int childrenCount;
    public int exercisesCount;
    public List<String> childrenPublicIds;
    @Nullable
    public Long version;

    /**
     * Constructs a LessonViewDto from a lesson entity.
     *
     * @param entity
     *            the lesson entity to convert
     */
    public LessonViewDto(final LessonEntity entity) {
        this.publicId = entity.publicId;
        this.name = entity.name;
        this.version = entity.version;
        this.isRootLesson = entity.isRootLesson();

        if (entity.parent != null) {
            this.parentPublicId = entity.parent.publicId;
            this.parentName = entity.parent.name;
        }

        if (entity.children != null && !entity.children.isEmpty()) {
            this.childrenCount = entity.children.size();
            this.childrenPublicIds = entity.children.stream().map(child -> child.publicId).toList();
        } else {
            this.childrenCount = 0;
            this.childrenPublicIds = List.of();
        }

        this.exercisesCount =
                entity.exercises != null ? (int) entity.exercises.stream().filter(ex -> ex.published).count() : 0;
    }

    public boolean isRootLesson() {
        return this.isRootLesson;
    }

    @Nullable
    public String getName() {
        return this.name;
    }

    @Nullable
    public String getPublicId() {
        return this.publicId;
    }

    /**
     * Converts this view DTO to a lesson operation DTO.
     *
     * @return a {@link LessonDto} with the same data
     */
    public LessonDto toLessonDto() {
        final var dto = new LessonDto();
        dto.publicId = this.publicId;
        dto.name = this.name;
        dto.parentPublicId = this.parentPublicId;
        dto.version = this.version;
        if (this.parentPublicId != null) {
            dto.parent = new LessonDto.ParentField(this.parentPublicId);
        }
        return dto;
    }
}
