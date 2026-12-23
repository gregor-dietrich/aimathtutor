package de.vptr.aimathtutor.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.transaction.Transactional;

import de.vptr.aimathtutor.dto.ExerciseFilter;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.util.SearchPatternUtil;

/**
 * Repository for managing exercise entities. Provides database access and query operations for exercises including find
 * by various criteria, Graspable Math exercises, and search operations.
 */
@ApplicationScoped
public class ExerciseRepository extends AbstractRepository {

    /**
     * Retrieves the exercises that meet all conditions of the filter, with their author and lesson loaded, newest first
     * (ties: higher id first).
     *
     * @param filter
     *            the conditions; see {@link ExerciseFilter}
     * @param maxResults
     *            the most exercises to return
     * @return the matching exercises
     */
    public List<ExerciseEntity> findFiltered(final ExerciseFilter filter, final int maxResults) {
        final var cb = this.em.getCriteriaBuilder();
        final var query = cb.createQuery(ExerciseEntity.class);
        final var root = query.from(ExerciseEntity.class);
        root.fetch("user", JoinType.LEFT);
        root.fetch("lesson", JoinType.LEFT);

        final var conditions = dayRange(cb, root.get("created"), filter.startDate(), filter.endDate());
        final var pattern = cb.parameter(String.class);
        final var text = filter.text();
        if (text != null) {
            final var lowered = cb.lower(pattern);
            conditions.add(cb.or(cb.like(cb.lower(root.get("title")), lowered, SearchPatternUtil.ESCAPE_CHAR),
                    cb.like(cb.lower(root.get("content")), lowered, SearchPatternUtil.ESCAPE_CHAR)));
        }
        if (filter.userId() != null) {
            conditions.add(cb.equal(root.get("user").get("id"), filter.userId()));
        }
        if (filter.publishedOnly()) {
            conditions.add(cb.isTrue(root.get("published")));
        }

        final var typed = this.em.createQuery(query.select(root).where(conditions.toArray(Predicate[]::new))
                .orderBy(cb.desc(root.get("created")), cb.desc(root.get("id"))));
        if (text != null) {
            typed.setParameter(pattern, SearchPatternUtil.containsPattern(text));
        }
        return typed.setMaxResults(maxResults).getResultList();
    }

    /**
     * Retrieves the first 500 exercises from the database in a defined order.
     *
     * @return a list of at most 500 {@link ExerciseEntity} objects ordered
     */
    public List<ExerciseEntity> findAllOrdered() {
        return this.findAllOrdered(0, 500);
    }

    /**
     * Retrieves exercises from the database in a defined order, using pagination.
     *
     * @param page
     *            the page number (0-indexed)
     * @param pageSize
     *            the number of exercises per page
     * @return a paginated list of all {@link ExerciseEntity} objects ordered
     */
    public List<ExerciseEntity> findAllOrdered(final int page, final int pageSize) {
        final var q = this.em.createNamedQuery("Exercise.findAllOrdered", ExerciseEntity.class);
        q.setFirstResult(page * pageSize);
        q.setMaxResults(pageSize);
        return q.getResultList();
    }

    /**
     * Retrieves an exercise by its public identifier.
     *
     * @param publicId
     *            the public ID of the exercise
     * @return an {@link Optional} containing the exercise if found, empty otherwise
     */
    public Optional<ExerciseEntity> findByPublicId(final String publicId) {
        if (publicId == null) {
            return Optional.empty();
        }
        final var q = this.em.createNamedQuery("Exercise.findByPublicId", ExerciseEntity.class);
        q.setParameter("p", publicId);
        q.setMaxResults(1);
        return q.getResultStream().findFirst();
    }

    /**
     * Retrieves an exercise by its unique identifier.
     *
     * @param id
     *            the exercise ID
     * @return the {@link ExerciseEntity} if found, null otherwise
     */
    @Nullable
    public ExerciseEntity findById(final Long id) {
        if (id == null) {
            return null;
        }
        return this.em.find(ExerciseEntity.class, id);
    }

    /**
     * Retrieves all published exercises from the database.
     *
     * @return a list of all published {@link ExerciseEntity} objects
     */
    public List<ExerciseEntity> findPublished() {
        return this.listNamed("Exercise.findPublished", ExerciseEntity.class);
    }

    /**
     * Counts all published exercises.
     *
     * @return count of published exercises
     */
    public long countPublished() {
        final var q = this.em.createNamedQuery("Exercise.countPublished", Long.class);
        return q.getSingleResult();
    }

    /**
     * Retrieves all exercises created by a specific user.
     *
     * @param userId
     *            the user ID to filter by
     * @return a list of {@link ExerciseEntity} objects created by the user
     */
    public List<ExerciseEntity> findByUserId(final Long userId) {
        final var q = this.em.createNamedQuery("Exercise.findByUserId", ExerciseEntity.class);
        q.setParameter("u", userId);
        return q.getResultList();
    }

    /**
     * Persists an exercise entity to the database.
     *
     * @param exercise
     *            the exercise to persist
     */
    @Transactional
    public void persist(final ExerciseEntity exercise) {
        this.em.persist(exercise);
    }

    /**
     * Deletes the exercise with the given public ID.
     *
     * @param publicId
     *            the public ID of the exercise to delete
     * @return true if the exercise was successfully deleted, false if not found
     */
    @Transactional
    public boolean deleteByPublicId(final String publicId) {
        final ExerciseEntity e = this.findByPublicId(publicId).orElse(null);
        if (e == null) {
            return false;
        }
        this.em.remove(e);
        return true;
    }

    /**
     * Searches exercises whose title or content contains the query, case-insensitively (PostgreSQL lowers both), newest
     * first, with their author and lesson loaded.
     *
     * @param query
     *            the raw search term; if null or blank, returns the first 500 exercises ordered
     * @return a list of {@link ExerciseEntity} objects matching the search query
     */
    public List<ExerciseEntity> search(final String query) {
        if (query == null || query.isBlank()) {
            return this.findAllOrdered();
        }
        final var pattern = SearchPatternUtil.containsPattern(query.trim());
        final var q = this.em.createNamedQuery("Exercise.searchByTerm", ExerciseEntity.class);
        q.setParameter("s", pattern);
        return q.getResultList();
    }

    /**
     * Retrieves exercises within a specified date range.
     *
     * @param start
     *            the start date and time (inclusive)
     * @param end
     *            the end date and time (inclusive)
     * @return a list of {@link ExerciseEntity} objects created within the date range
     */
    public List<ExerciseEntity> findByDateRange(final LocalDateTime start, final LocalDateTime end) {
        final var q = this.em.createNamedQuery("Exercise.findByDateRange", ExerciseEntity.class);
        q.setParameter("s", start);
        q.setParameter("e", end);
        return q.getResultList();
    }
}
