package de.vptr.aimathtutor.service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.ValidationException;

import de.vptr.aimathtutor.dto.ExerciseDto;
import de.vptr.aimathtutor.dto.ExerciseFilter;
import de.vptr.aimathtutor.dto.ExerciseViewDto;
import de.vptr.aimathtutor.dto.LimitedList;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.entity.LessonEntity;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.repository.ExerciseRepository;
import de.vptr.aimathtutor.repository.LessonRepository;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.StoredTextUtil;
import de.vptr.aimathtutor.util.VisibleTextUtil;

/**
 * Service for managing exercises and their Graspable Math integration. Provides CRUD operations, search, and filtering
 * with user-specific completion tracking. Works with {@link ExerciseEntity}, {@link LessonEntity}, and
 * {@link UserEntity} to maintain exercise-lesson hierarchies and user-exercise relationships.
 */
@ApplicationScoped
public class ExerciseService {

    /** The most exercises {@link #findExercises} returns. */
    private static final int MAX_FILTERED_EXERCISES = 500;

    @Inject
    ExerciseCompletionService exerciseCompletionService;

    @Inject
    ExerciseRepository exerciseRepository;

    @Inject
    LessonRepository lessonRepository;

    @Inject
    PermissionService permissionService;

    @Inject
    AuthService authService;

    /**
     * Retrieves the exercises that meet all conditions of the filter, at most {@value #MAX_FILTERED_EXERCISES} of them.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @param filter
     *            the conditions; see {@link ExerciseFilter}
     * @return the matching {@link ExerciseViewDto}s, newest first, marked as cut when more matched
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not view the administration
     */
    @Transactional
    public LimitedList<ExerciseViewDto> findExercises(@Nullable final SessionCredentials credentials,
            final ExerciseFilter filter) {
        this.permissionService.requireAdminView(credentials);
        return LimitedList.of(this.exerciseRepository.findFiltered(filter, MAX_FILTERED_EXERCISES + 1).stream()
                .map(ExerciseViewDto::new).toList(), MAX_FILTERED_EXERCISES);
    }

    /**
     * Retrieves the first 500 exercises ordered by creation/modification date.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @return a list of at most 500 {@link ExerciseViewDto}s
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not view the administration
     */
    @Transactional
    public List<ExerciseViewDto> getAllExercises(@Nullable final SessionCredentials credentials) {
        return this.getAllExercises(credentials, 0, 500);
    }

    /**
     * Retrieves exercises with pagination.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @param page
     *            the page number (0-indexed)
     * @param pageSize
     *            the number of exercises per page
     * @return a paginated list of all {@link ExerciseViewDto} in the system
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not view the administration
     */
    @Transactional
    public List<ExerciseViewDto> getAllExercises(@Nullable final SessionCredentials credentials, final int page,
            final int pageSize) {
        this.permissionService.requireAdminView(credentials);
        return this.exerciseRepository.findAllOrdered(page, pageSize).stream().map(ExerciseViewDto::new).toList();
    }

    /**
     * Retrieves a single exercise by its public ID with user completion tracking.
     *
     * @param publicId
     *            the exercise public ID
     * @return an {@link Optional} containing the {@link ExerciseViewDto} with completion data, or empty if not found
     */
    @Transactional
    public Optional<ExerciseViewDto> findByPublicId(final String publicId) {
        return this.exerciseRepository.findByPublicId(publicId)
                .map(entity -> this.exerciseCompletionService.enrichWithCompletionData(new ExerciseViewDto(entity)));
    }

    /**
     * Retrieves all published exercises.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @return a list of published {@link ExerciseViewDto}s
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not view the administration
     */
    @Transactional
    public List<ExerciseViewDto> findPublishedExercises(@Nullable final SessionCredentials credentials) {
        this.permissionService.requireAdminView(credentials);
        return this.exerciseRepository.findPublished().stream().map(ExerciseViewDto::new).toList();
    }

    /**
     * Retrieves all exercises created by a specific user.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @param userId
     *            the user ID
     * @return a list of {@link ExerciseViewDto}s authored by the user
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not view the administration
     */
    @Transactional
    public List<ExerciseViewDto> findByUserId(@Nullable final SessionCredentials credentials, final Long userId) {
        this.permissionService.requireAdminView(credentials);
        return this.exerciseRepository.findByUserId(userId).stream().map(ExerciseViewDto::new).toList();
    }

    /**
     * Retrieves all published exercises grouped by lesson public ID, enriched with completion data for the given user.
     * Used to avoid N+1 queries when loading lesson cards. Callers on background threads (e.g. {@code AsyncDataLoader}
     * suppliers) resolve the user id on the UI thread first, because {@code VaadinSession} is unavailable off the UI
     * thread.
     *
     * @param userId
     *            the id of the user whose completion data should be applied; null leaves it unset
     * @return a map of lesson public ID to list of published {@link ExerciseViewDto}s; exercises without a lesson are
     *         under the {@code null} key
     */
    @Transactional
    public Map<String, List<ExerciseViewDto>> findPublishedExercisesByLessonMap(@Nullable final Long userId) {
        final List<ExerciseViewDto> dtos =
                this.exerciseRepository.findPublished().stream().map(ExerciseViewDto::new).toList();
        final List<ExerciseViewDto> enriched =
                this.exerciseCompletionService.enrichListWithCompletionData(dtos, userId);
        return enriched.stream().collect(HashMap::new,
                (map, dto) -> map.computeIfAbsent(dto.lessonPublicId, ignored -> new ArrayList<>()).add(dto),
                Map::putAll);
    }

    /**
     * Creates a new exercise with provided information. Validates required fields (title, content) and Graspable Math
     * configuration if enabled, and associates it with the signed-in user and an optional lesson.
     *
     * @param exerciseDto
     *            the exercise data transfer object with creation details
     * @return the created {@link ExerciseViewDto}
     * @throws ValidationException
     *             if required fields are missing, the title, content or a Graspable Math text holds U+0000, references
     *             are invalid, or the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not add exercises
     */
    @Transactional
    public ExerciseViewDto createExercise(final @Valid ExerciseDto exerciseDto) {
        this.permissionService.requireExerciseAdd();

        requireStorableTexts(exerciseDto, "Title is required for creating an exercise",
                "Content is required for creating an exercise");

        requireGraspableTarget(exerciseDto);

        final ExerciseEntity exercise = new ExerciseEntity();
        replaceFields(exercise, exerciseDto);

        // Set user - resolve from session to prevent impersonation
        exercise.user = this.authService.requireCurrentUser();

        // Set lesson if provided
        if (exerciseDto.lessonPublicId != null) {
            final LessonEntity lesson = this.lessonRepository.findByPublicId(exerciseDto.lessonPublicId).orElse(null);
            if (lesson == null) {
                throw new ValidationException("Lesson with publicId " + exerciseDto.lessonPublicId + " not found");
            }
            exercise.lesson = lesson;
        }

        this.exerciseRepository.persist(exercise);
        return new ExerciseViewDto(exercise);
    }

    /**
     * Completely replaces an existing exercise (PUT semantics). Validates required fields and updates all exercise
     * properties including Graspable Math configuration. The exercise keeps its owner.
     *
     * @param publicId
     *            the exercise ID to update
     * @param exerciseDto
     *            the new exercise data
     * @return the updated {@link ExerciseViewDto}
     * @throws ValidationException
     *             if the exercise is not found, required fields are missing, the title, content or a Graspable Math
     *             text holds U+0000, references are invalid, or the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not edit exercises
     */
    @Transactional
    public ExerciseViewDto updateExercise(final String publicId, final @Valid ExerciseDto exerciseDto) {
        this.permissionService.requireExerciseEdit();

        // Validate required fields for PUT
        requireStorableTexts(exerciseDto, "Title is required for updating an exercise",
                "Content is required for updating an exercise");

        final ExerciseEntity existingExercise = this.requireExerciseFound(publicId);

        requireGraspableTarget(exerciseDto);

        // Complete replacement (PUT semantics)
        replaceFields(existingExercise, exerciseDto);

        // The owner is kept; ownership changes would need a dedicated admin method.

        // Set the lesson, or clear it when none is given
        this.applyLessonToExercise(existingExercise, exerciseDto.lessonPublicId);

        this.exerciseRepository.persist(existingExercise);
        return new ExerciseViewDto(existingExercise);
    }

    /**
     * Deletes an exercise by ID.
     *
     * @param publicId
     *            the exercise ID to delete
     * @return {@code true} if deletion succeeded, {@code false} if exercise not found
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not delete exercises
     */
    @Transactional
    public boolean deleteExercise(final String publicId) {
        this.permissionService.requireExerciseDelete();
        return this.exerciseRepository.deleteByPublicId(publicId);
    }

    /**
     * Searches exercises by title and content using the provided query string. Returns the first 500 exercises if query
     * is null or blank.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @param query
     *            the search query string (title/content match)
     * @return a list of matching {@link ExerciseViewDto}s
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not view the administration
     */
    @Transactional
    public List<ExerciseViewDto> searchExercises(@Nullable final SessionCredentials credentials, final String query) {
        this.permissionService.requireAdminView(credentials);
        return this.exerciseRepository.search(query).stream().map(ExerciseViewDto::new).toList();
    }

    /**
     * Finds exercises created within a date range (inclusive). Date strings are parsed as ISO-8601 dates. Returns an
     * empty list if parsing fails or dates are null.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @param startDate
     *            the start date (ISO-8601 format: YYYY-MM-DD)
     * @param endDate
     *            the end date (ISO-8601 format: YYYY-MM-DD)
     * @return a list of {@link ExerciseViewDto}s created within the date range
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not view the administration
     */
    @Transactional
    public List<ExerciseViewDto> findByDateRange(@Nullable final SessionCredentials credentials, final String startDate,
            final String endDate) {
        this.permissionService.requireAdminView(credentials);
        if (startDate == null || endDate == null) {
            return List.of();
        }

        try {
            final var start = LocalDate.parse(startDate);
            final var end = LocalDate.parse(endDate);

            final var startDateTime = start.atStartOfDay();
            final var endDateTime = end.atTime(LocalTime.MAX);

            final List<ExerciseEntity> exercises = this.exerciseRepository.findByDateRange(startDateTime, endDateTime);
            return exercises.stream().map(ExerciseViewDto::new).toList();
        } catch (final DateTimeParseException e) {
            return List.of();
        }
    }

    /** Refuses a title or content that displays as blank, and any of the five stored texts that hold U+0000. */
    private static void requireStorableTexts(final ExerciseDto exerciseDto, final String titleMessage,
            final String contentMessage) {
        if (VisibleTextUtil.displaysAsBlank(exerciseDto.title)) {
            throw new ValidationException(titleMessage);
        }
        if (VisibleTextUtil.displaysAsBlank(exerciseDto.content)) {
            throw new ValidationException(contentMessage);
        }
        StoredTextUtil.requireNoNul(exerciseDto.title);
        StoredTextUtil.requireNoNul(exerciseDto.content);
        StoredTextUtil.requireNoNul(exerciseDto.graspableInitialExpression);
        StoredTextUtil.requireNoNul(exerciseDto.graspableTargetExpression);
        StoredTextUtil.requireNoNul(exerciseDto.graspableHints);
    }

    /** If Graspable Math is enabled, a target expression is required. */
    private static void requireGraspableTarget(final ExerciseDto exerciseDto) {
        if (exerciseDto.graspableEnabled != null && exerciseDto.graspableEnabled
                && (exerciseDto.graspableTargetExpression == null || exerciseDto.graspableTargetExpression.isBlank())) {
            throw new ValidationException(
                    "Graspable Math target expression is required when Graspable Math is enabled");
        }
    }

    /**
     * Overwrites the title, content, flag and Graspable Math fields from the DTO, defaulting missing flags to false.
     */
    private static void replaceFields(final ExerciseEntity exercise, final ExerciseDto exerciseDto) {
        exercise.title = exerciseDto.title;
        // Stored without HTML encoding: every view escapes it where it shows it
        exercise.content = exerciseDto.content;
        exercise.published = exerciseDto.published != null ? exerciseDto.published : false;
        exercise.commentable = exerciseDto.commentable != null ? exerciseDto.commentable : false;

        exercise.graspableEnabled = exerciseDto.graspableEnabled != null ? exerciseDto.graspableEnabled : false;
        exercise.graspableInitialExpression = exerciseDto.graspableInitialExpression;
        exercise.graspableTargetExpression = exerciseDto.graspableTargetExpression;
        exercise.graspableDifficulty = exerciseDto.graspableDifficulty;
        exercise.graspableHints = exerciseDto.graspableHints;
    }

    private ExerciseEntity requireExerciseFound(final String publicId) {
        final ExerciseEntity exercise = this.exerciseRepository.findByPublicId(publicId).orElse(null);
        if (exercise == null) {
            throw new ValidationException("Exercise not found");
        }
        return exercise;
    }

    /**
     * Applies a lesson reference to an exercise.
     *
     * <p>
     * When {@code lessonPublicId} is null or blank, the lesson is cleared (set to null). When it is non-blank and
     * cannot be resolved, a {@link ValidationException} is thrown.
     *
     * @param exercise
     *            the exercise to update
     * @param lessonPublicId
     *            the lesson public ID (null/blank clears the lesson)
     */
    private void applyLessonToExercise(final ExerciseEntity exercise, @Nullable final String lessonPublicId) {
        if (lessonPublicId == null || lessonPublicId.isBlank()) {
            exercise.lesson = null;
            return;
        }
        final LessonEntity lesson = this.lessonRepository.findByPublicId(lessonPublicId).orElse(null);
        if (lesson == null) {
            throw new ValidationException("Lesson with publicId " + lessonPublicId + " not found");
        }
        exercise.lesson = lesson;
    }
}
