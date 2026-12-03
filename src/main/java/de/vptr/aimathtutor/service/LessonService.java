package de.vptr.aimathtutor.service;

import java.util.List;
import java.util.Objects;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.ValidationException;

import de.vptr.aimathtutor.dto.LessonViewDto;
import de.vptr.aimathtutor.entity.LessonEntity;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.repository.LessonRepository;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.StoredTextUtil;
import de.vptr.aimathtutor.util.VisibleTextUtil;

/**
 * Service for managing hierarchical lesson structures. Provides CRUD operations and parent-child relationship
 * management. Prevents circular references in lesson hierarchies and validates parent changes.
 */
@ApplicationScoped
public class LessonService {

    @Inject
    LessonRepository lessonRepository;

    @Inject
    PermissionService permissionService;

    /**
     * Retrieves the first 500 lessons, ordered by descending ID.
     *
     * @return a list of at most 500 {@link LessonViewDto}s
     */
    @Transactional
    public List<LessonViewDto> getAllLessons() {
        return this.getAllLessons(0, 500);
    }

    /**
     * Retrieves lessons with pagination.
     *
     * @param page
     *            the page number (0-indexed)
     * @param pageSize
     *            the number of lessons per page
     * @return a paginated list of {@link LessonViewDto}s
     */
    @Transactional
    public List<LessonViewDto> getAllLessons(final int page, final int pageSize) {
        return this.lessonRepository.findAllOrdered(page, pageSize).stream().map(LessonViewDto::new).toList();
    }

    /**
     * Creates a new lesson with provided information. Validates name is provided and verifies parent exists if
     * specified.
     *
     * @param lesson
     *            the lesson entity with creation details; its parent, if any, is identified by its public ID
     * @return the created {@link LessonViewDto}
     * @throws ValidationException
     *             if name is missing, displays as blank, holds U+0000 or is longer than 255 characters, a parent is
     *             given without a public ID or with one no lesson has, or the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not add lessons
     */
    @Transactional
    public LessonViewDto createLesson(final LessonEntity lesson) {
        this.permissionService.requireLessonAdd();

        // Validate name is provided for creation
        if (VisibleTextUtil.displaysAsBlank(lesson.name)) {
            throw new ValidationException("Name is required for creating a lesson");
        }
        StoredTextUtil.requireNoNul(lesson.name);
        StoredTextUtil.requireNameLength(lesson.name, AppConstants.LESSON_NAME_MAX_LENGTH);

        // A given parent carries only its public ID: replace it with the stored lesson
        if (lesson.parent != null) {
            lesson.parent = this.lessonRepository.findByPublicId(lesson.parent.publicId)
                    .orElseThrow(() -> new ValidationException("Parent lesson not found"));
        }

        final LessonEntity persisted = this.lessonRepository.persist(lesson);
        return new LessonViewDto(persisted);
    }

    /**
     * Completely replaces an existing lesson (PUT semantics). Updates name and parent relationship, validates parent
     * exists, and prevents circular references.
     *
     * @param lesson
     *            the lesson entity with replacement details (must have its public ID set); its parent, if any, is
     *            identified by its public ID
     * @return the updated {@link LessonViewDto}
     * @throws ValidationException
     *             if name is missing, displays as blank, holds U+0000 or is longer than 255 characters, the lesson is
     *             not found, a parent is given without a public ID, with one no lesson has, or that is the lesson
     *             itself or one of its descendants, or the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not edit lessons
     */
    @Transactional
    public LessonViewDto updateLesson(final LessonEntity lesson) {
        this.permissionService.requireLessonEdit();

        final var existingLesson = this.requireLessonFound(lesson.publicId);

        // Validate name is provided for complete replacement (PUT)
        if (VisibleTextUtil.displaysAsBlank(lesson.name)) {
            throw new ValidationException("Name is required for updating a lesson");
        }
        StoredTextUtil.requireNoNul(lesson.name);
        StoredTextUtil.requireNameLength(lesson.name, AppConstants.LESSON_NAME_MAX_LENGTH);

        // Complete replacement (PUT semantics) - update name and parent; the name is stored without HTML encoding
        existingLesson.name = lesson.name;

        // A null parent makes it a root lesson; a given one carries only its public ID
        existingLesson.parent = lesson.parent == null ? null : this.requireValidParent(
                this.lessonRepository.findByPublicId(lesson.parent.publicId).orElse(null), existingLesson);

        final LessonEntity persisted = this.lessonRepository.persist(existingLesson);
        return new LessonViewDto(persisted);
    }

    /**
     * Returns the given parent if it exists and is neither the lesson itself nor one of its descendants.
     *
     * @throws ValidationException
     *             if the parent is missing or would create a circular reference
     */
    private LessonEntity requireValidParent(@Nullable final LessonEntity newParent, final LessonEntity lesson) {
        if (newParent == null) {
            throw new ValidationException("Parent lesson not found");
        }
        // Prevent circular references
        if (this.isDescendantOf(newParent, lesson)) {
            throw new ValidationException("Cannot set parent to the lesson itself or one of its descendants");
        }
        return newParent;
    }

    /**
     * Check if potential parent is the lesson itself or one of its descendants (to prevent circular references)
     */
    private boolean isDescendantOf(final LessonEntity potentialParent, final LessonEntity lesson) {
        var current = potentialParent;
        while (current != null) {
            if (Objects.equals(current.id, lesson.id)) {
                return true;
            }
            current = current.parent;
        }
        return false;
    }

    /**
     * Deletes a lesson by ID.
     *
     * @param publicId
     *            the lesson ID to delete
     * @return {@code true} if deletion succeeded, {@code false} if lesson not found
     * @throws ValidationException
     *             if the lesson has sub-lessons, or the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not delete lessons
     */
    @Transactional
    public boolean deleteLesson(final String publicId) {
        this.permissionService.requireLessonDelete();
        final LessonEntity lesson = this.lessonRepository.findByPublicId(publicId).orElse(null);
        if (lesson == null) {
            return false;
        }
        if (!this.lessonRepository.findByParentId(lesson.id).isEmpty()) {
            throw new ValidationException(
                    "Cannot delete lesson with sub-lessons. Please delete or move sub-lessons first.");
        }
        return this.lessonRepository.deleteByPublicId(publicId);
    }

    /**
     * Searches lessons by name using the provided query string (case-insensitive). Returns the first 500 lessons if
     * query is null or blank.
     *
     * @param query
     *            the search query string (lesson name match)
     * @return a list of matching {@link LessonViewDto}s
     */
    @Transactional
    public List<LessonViewDto> searchLessons(final String query) {
        if (query == null || query.isBlank()) {
            return this.getAllLessons();
        }
        final List<LessonEntity> lessons = this.lessonRepository.search(query);
        return lessons.stream().map(LessonViewDto::new).toList();
    }

    private LessonEntity requireLessonFound(@Nullable final String publicId) {
        final var existing = this.lessonRepository.findByPublicId(publicId).orElse(null);
        if (existing == null) {
            throw new ValidationException("Lesson not found");
        }
        return existing;
    }
}
