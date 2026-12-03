package de.vptr.aimathtutor.util;

import java.util.UUID;

import jakarta.annotation.Nullable;

import de.vptr.aimathtutor.dto.ExerciseDto;
import de.vptr.aimathtutor.dto.ExerciseViewDto;
import de.vptr.aimathtutor.service.ExerciseService;

/**
 * Factory for test exercises and exercise DTOs.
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
        return exerciseService.createExercise(exerciseDto(true));
    }

    /**
     * Builds an exercise DTO with a fresh title and content, the given published flag and commentable false; every
     * other field is null.
     *
     * @param published
     *            whether it is published
     * @return the exercise DTO
     */
    public static ExerciseDto exerciseDto(final boolean published) {
        final var suffix = UUID.randomUUID().toString().substring(0, 8);
        return exerciseDto("Exercise " + suffix, "Content for " + suffix, published, false);
    }

    /**
     * Builds an exercise DTO with the given title, content and flags; every other field is null.
     *
     * @param title
     *            the title
     * @param content
     *            the content
     * @param published
     *            whether it is published, or null
     * @param commentable
     *            whether it is commentable, or null
     * @return the exercise DTO
     */
    public static ExerciseDto exerciseDto(@Nullable final String title, @Nullable final String content,
            @Nullable final Boolean published, @Nullable final Boolean commentable) {
        final var dto = new ExerciseDto();
        dto.title = title;
        dto.content = content;
        dto.published = published;
        dto.commentable = commentable;
        return dto;
    }
}
