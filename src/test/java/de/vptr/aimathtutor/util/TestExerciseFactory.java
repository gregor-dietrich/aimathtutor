package de.vptr.aimathtutor.util;

import java.util.UUID;

import jakarta.annotation.Nullable;

import de.vptr.aimathtutor.dto.ExerciseDto;
import de.vptr.aimathtutor.dto.ExerciseViewDto;
import de.vptr.aimathtutor.service.ExerciseService;

/**
 * Factory for creating test exercises through {@link ExerciseService}.
 */
public final class TestExerciseFactory {

    private TestExerciseFactory() {
    }

    /**
     * Creates a published test exercise, owned by the user the caller's mocked {@code AuthService.requireCurrentUser()}
     * returns.
     *
     * @param exerciseService
     *            the exercise service
     * @return the created exercise view DTO
     */
    public static ExerciseViewDto createExercise(final ExerciseService exerciseService) {
        final var suffix = UUID.randomUUID().toString().substring(0, 8);
        final var dto = exerciseDto("ex_" + suffix, "content " + suffix, null, true, false);
        return exerciseService.createExercise(dto);
    }

    /**
     * Builds an exercise DTO from the fields a create or update sets.
     *
     * @param title
     *            the title
     * @param content
     *            the content
     * @param lessonPublicId
     *            the lesson's public ID, or null
     * @param published
     *            whether it is published, or null
     * @param commentable
     *            whether it is commentable, or null
     * @return the exercise DTO
     */
    public static ExerciseDto exerciseDto(@Nullable final String title, @Nullable final String content,
            @Nullable final String lessonPublicId, @Nullable final Boolean published,
            @Nullable final Boolean commentable) {
        final var dto = new ExerciseDto();
        dto.title = title;
        dto.content = content;
        dto.lessonPublicId = lessonPublicId;
        dto.published = published;
        dto.commentable = commentable;
        return dto;
    }
}
