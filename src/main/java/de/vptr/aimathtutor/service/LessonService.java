package de.vptr.aimathtutor.service;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.ValidationException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.owasp.html.HtmlPolicyBuilder;
import org.owasp.html.PolicyFactory;

import de.vptr.aimathtutor.dto.LessonViewDto;
import de.vptr.aimathtutor.entity.LessonEntity;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.repository.LessonRepository;
import de.vptr.aimathtutor.service.security.PermissionService;

/**
 * Service for managing hierarchical lesson structures. Provides CRUD operations and parent-child relationship
 * management. Prevents circular references in lesson hierarchies and validates parent changes.
 */
@ApplicationScoped
public class LessonService {

    private static final PolicyFactory STRICT_HTML_POLICY = new HtmlPolicyBuilder().toFactory();

    @Inject
    LessonRepository lessonRepository;

    @Inject
    PermissionService permissionService;

    /**
     * Retrieves all lessons in the system ordered by hierarchy.
     *
     * @return a list of all {@link LessonViewDto}s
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
     * Finds a lesson by ID.
     *
     * @param id
     *            the lesson ID
     * @return an {@link Optional} containing the {@link LessonViewDto}, or empty if not found
     */
    @Transactional
    public Optional<LessonViewDto> findById(final Long id) {
        return this.lessonRepository.findByIdOptional(id).map(LessonViewDto::new);
    }

    /**
     * Retrieves all root-level lessons (lessons without a parent).
     *
     * @return a list of root {@link LessonViewDto}s
     */
    @Transactional
    public List<LessonViewDto> findRootLessons() {
        return this.lessonRepository.findRootLessons().stream().map(LessonViewDto::new).toList();
    }

    /**
     * Retrieves all lessons that are direct children of a parent lesson.
     *
     * @param parentId
     *            the parent lesson ID
     * @return a list of child {@link LessonViewDto}s
     */
    @Transactional
    public List<LessonViewDto> findByParentId(final Long parentId) {
        return this.lessonRepository.findByParentId(parentId).stream().map(LessonViewDto::new).toList();
    }

    /**
     * Creates a new lesson with provided information. Validates name is provided, verifies parent exists if specified,
     * and prevents circular references.
     *
     * @param lesson
     *            the lesson entity with creation details
     * @return the created {@link LessonViewDto}
     * @throws ValidationException
     *             if name is missing or empty, or the session has ended
     * @throws WebApplicationException
     *             if parent lesson not found or circular reference detected (BAD_REQUEST)
     * @throws PermissionDeniedException
     *             if the caller may not add lessons
     */
    @Transactional
    public LessonViewDto createLesson(final LessonEntity lesson) {
        this.permissionService.requireLessonAdd();

        // Validate name is provided for creation
        if (lesson.name == null || lesson.name.isBlank()) {
            throw new ValidationException("Name is required for creating a lesson");
        }

        lesson.name = STRICT_HTML_POLICY.sanitize(lesson.name);

        // If parent is specified, ensure it exists
        if (lesson.parent != null && lesson.parent.id != null) {
            final var existingParent = this.lessonRepository.findById(lesson.parent.id);
            if (existingParent == null) {
                throw new WebApplicationException("Parent lesson not found", Response.Status.BAD_REQUEST);
            }
            lesson.parent = existingParent;
        }

        final LessonEntity persisted = this.lessonRepository.persist(lesson);
        return new LessonViewDto(persisted);
    }

    /**
     * Completely replaces an existing lesson (PUT semantics). Updates name and parent relationship, validates parent
     * exists, and prevents circular references.
     *
     * @param lesson
     *            the lesson entity with replacement details (must have id set)
     * @return the updated {@link LessonViewDto}
     * @throws WebApplicationException
     *             if lesson/parent not found or circular reference (NOT_FOUND/BAD_REQUEST)
     * @throws ValidationException
     *             if name is missing or empty, or the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not edit lessons
     */
    @SuppressWarnings("PMD.CyclomaticComplexity")
    @Transactional
    public LessonViewDto updateLesson(final LessonEntity lesson) {
        this.permissionService.requireLessonEdit();

        final var existingLesson = this.requireLessonFound(lesson.publicId);

        // Validate name is provided for complete replacement (PUT)
        if (lesson.name == null || lesson.name.isBlank()) {
            throw new ValidationException("Name is required for updating a lesson");
        }

        // Complete replacement (PUT semantics) - update name and parent
        existingLesson.name = STRICT_HTML_POLICY.sanitize(lesson.name);

        // Handle parent change - validate if parent is provided
        if (lesson.parent != null && lesson.parent.publicId != null) {
            final LessonEntity newParent = this.lessonRepository.findByPublicId(lesson.parent.publicId).orElse(null);
            if (newParent == null) {
                throw new WebApplicationException("Parent lesson not found", Response.Status.BAD_REQUEST);
            }
            // Prevent circular references
            if (this.isDescendantOf(newParent, existingLesson)) {
                throw new WebApplicationException("Cannot set parent to the lesson itself or one of its descendants",
                        Response.Status.BAD_REQUEST);
            }
            existingLesson.parent = newParent;
        } else if (lesson.parent == null) {
            // Explicitly set to null if parent is null (making it a root lesson)
            existingLesson.parent = null;
        }

        final LessonEntity persisted = this.lessonRepository.persist(existingLesson);
        return new LessonViewDto(persisted);
    }

    /**
     * Partially updates an existing lesson (PATCH semantics). Only updates lesson properties that are explicitly
     * provided; null values are ignored. Validates parent if being changed and prevents circular references.
     *
     * @param lesson
     *            the lesson entity with partial update details (must have id set)
     * @return the updated {@link LessonViewDto}
     * @throws WebApplicationException
     *             if lesson/parent not found or circular reference (NOT_FOUND/BAD_REQUEST)
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not edit lessons
     */
    @Transactional
    public LessonViewDto patchLesson(final LessonEntity lesson) {
        this.permissionService.requireLessonEdit();

        final var existingLesson = this.requireLessonFound(lesson.publicId);

        // Partial update (PATCH semantics) - only update provided fields
        if (lesson.name != null) {
            existingLesson.name = STRICT_HTML_POLICY.sanitize(lesson.name);
        }

        // Handle parent change if provided
        if (lesson.parent != null) {
            if (lesson.parent.id != null) {
                final LessonEntity newParent = this.lessonRepository.findById(lesson.parent.id);
                if (newParent == null) {
                    throw new WebApplicationException("Parent lesson not found", Response.Status.BAD_REQUEST);
                }
                // Prevent circular references
                if (this.isDescendantOf(newParent, existingLesson)) {
                    throw new WebApplicationException(
                            "Cannot set parent to the lesson itself or one of its descendants",
                            Response.Status.BAD_REQUEST);
                }
                existingLesson.parent = newParent;
            } else {
                // Set to null if parent ID is null (making it a root lesson)
                existingLesson.parent = null;
            }
        }

        final LessonEntity persisted = this.lessonRepository.persist(existingLesson);
        return new LessonViewDto(persisted);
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
     *             if the session has ended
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
            throw new WebApplicationException(
                    "Cannot delete lesson with sub-lessons. Please delete or move sub-lessons first.",
                    Response.Status.BAD_REQUEST);
        }
        return this.lessonRepository.deleteByPublicId(publicId);
    }

    /**
     * Searches lessons by name using the provided query string (case-insensitive). Returns all lessons if query is null
     * or empty.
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
            throw new WebApplicationException("Lesson not found", Response.Status.NOT_FOUND);
        }
        return existing;
    }
}
