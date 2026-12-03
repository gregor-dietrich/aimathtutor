package de.vptr.aimathtutor.repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.entity.CommentEntity;

/**
 * Repository for managing comment entities. Provides database access and query operations for comments including find
 * by various criteria, threaded replies, pagination, and search operations.
 */
@ApplicationScoped
public class CommentRepository extends AbstractRepository {

    /**
     * First key of the advisory lock taken by {@link #lockCommentsOf(Long)}, ASCII {@code CMNT}. Any constant works as
     * long as no other code takes a two-key advisory lock with it.
     */
    private static final int COMMENT_LOCK_KEY = 0x434D_4E54;

    /**
     * Fetch comments with related user, exercise and parentComment eagerly, using pagination.
     *
     * @param page
     *            the page number (0-indexed)
     * @param pageSize
     *            the number of comments per page
     * @return a paginated list of all {@link CommentEntity} objects with relations
     */
    public List<CommentEntity> findAllOrderedWithRelations(final int page, final int pageSize) {
        final var q = this.em.createNamedQuery("Comment.findAllWithRelations", CommentEntity.class);
        q.setFirstResult(page * pageSize);
        q.setMaxResults(pageSize);
        return q.getResultList();
    }

    /**
     * Retrieves a comment by its public identifier.
     *
     * @param publicId
     *            the public ID of the comment
     * @return an {@link Optional} containing the comment if found, empty otherwise
     */
    public Optional<CommentEntity> findByPublicId(final String publicId) {
        if (publicId == null) {
            return Optional.empty();
        }
        final var q = this.em.createNamedQuery("Comment.findByPublicId", CommentEntity.class);
        q.setParameter("id", publicId);
        q.setMaxResults(1);
        return q.getResultStream().findFirst();
    }

    /**
     * Retrieves comments for a specific exercise with related entities eagerly loaded, using pagination.
     *
     * @param exerciseId
     *            the exercise ID to filter by
     * @param page
     *            the page number (0-indexed)
     * @param pageSize
     *            the number of comments per page
     * @return a paginated list of {@link CommentEntity} objects with relations for the exercise
     */
    public List<CommentEntity> findByExerciseIdWithRelations(final Long exerciseId, final int page,
            final int pageSize) {
        if (exerciseId == null) {
            return List.of();
        }
        final var q = this.em.createNamedQuery("Comment.findByExerciseIdWithRelations", CommentEntity.class);
        q.setParameter("e", exerciseId);
        q.setFirstResult(page * pageSize);
        q.setMaxResults(pageSize);
        return q.getResultList();
    }

    /**
     * Retrieves all comments created by a specific user with related entities eagerly loaded.
     *
     * @param userId
     *            the user ID to filter by
     * @return a list of {@link CommentEntity} objects with relations created by the user
     */
    public List<CommentEntity> findByUserIdWithRelations(final Long userId) {
        if (userId == null) {
            return List.of();
        }
        final var q = this.em.createNamedQuery("Comment.findByUserIdWithRelations", CommentEntity.class);
        q.setParameter("u", userId);
        return q.getResultList();
    }

    /**
     * Persists a comment entity to the database.
     *
     * @param comment
     *            the comment to persist; null values are ignored
     * @return the persisted {@link CommentEntity}, or null if the input was null
     */
    @Transactional
    @Nullable
    public CommentEntity persist(final CommentEntity comment) {
        if (comment == null) {
            return null;
        }
        this.em.persist(comment);
        return comment;
    }

    /**
     * Deletes a comment by its public identifier.
     *
     * @param publicId
     *            the public ID of the comment to delete
     * @return true if the comment was successfully deleted, false if not found
     */
    @Transactional
    public boolean deleteByPublicId(final String publicId) {
        final CommentEntity e = this.findByPublicId(publicId).orElse(null);
        if (e == null) {
            return false;
        }
        this.em.remove(e);
        return true;
    }

    /**
     * Retrieves the visible replies to any of the given parent comments, oldest first (ties: lower id first), with
     * related entities eagerly loaded, in one query.
     *
     * @param parentIds
     *            the IDs of the parent comments; null or empty returns an empty list without a query
     * @return a list of {@link CommentEntity} objects with relations that are visible replies to one of the parents
     */
    public List<CommentEntity> findRepliesWithRelations(@Nullable final Collection<Long> parentIds) {
        if (parentIds == null || parentIds.isEmpty()) {
            return List.of();
        }
        final var q = this.em.createNamedQuery("Comment.findRepliesWithRelations", CommentEntity.class);
        q.setParameter("p", parentIds);
        return q.getResultList();
    }

    /**
     * Retrieves, for each of the given parent comments, its newest visible replies (at most {@code perParent}), oldest
     * first (ties: lower id first), with related entities eagerly loaded, in one query.
     *
     * @param parentIds
     *            the IDs of the parent comments; null or empty returns an empty list without a query
     * @param perParent
     *            the most replies to return per parent; at least 1
     * @return the {@link CommentEntity} replies, all parents together, oldest first
     * @throws IllegalArgumentException
     *             if {@code perParent} is less than 1
     */
    public List<CommentEntity> findNewestRepliesWithRelations(@Nullable final Collection<Long> parentIds,
            final int perParent) {
        if (perParent < 1) {
            throw new IllegalArgumentException("perParent must be > 0");
        }
        if (parentIds == null || parentIds.isEmpty()) {
            return List.of();
        }
        final var q = this.em.createNamedQuery("Comment.findNewestRepliesWithRelations", CommentEntity.class);
        q.setParameter("p", parentIds);
        q.setParameter("n", perParent);
        return q.getResultList();
    }

    /**
     * Retrieves the top-level (non-reply) comments of a specific exercise with pagination, newest first (ties: higher
     * id first), with author and exercise fetched in the same query. Besides the VISIBLE ones it returns a DELETED one
     * that has at least one VISIBLE reply, so those replies stay reachable; a HIDDEN one, and a DELETED one without a
     * visible reply, are left out.
     *
     * @param exerciseId
     *            the exercise ID to filter by
     * @param page
     *            the page number (0-indexed)
     * @param pageSize
     *            the number of comments per page
     * @return a paginated list of top-level {@link CommentEntity} objects for the exercise
     */
    public List<CommentEntity> findTopLevelByExercise(final Long exerciseId, final int page, final int pageSize) {
        final var q = this.em.createNamedQuery("Comment.findTopLevelByExercise", CommentEntity.class);
        q.setParameter("e", exerciseId);
        q.setFirstResult(page * pageSize);
        q.setMaxResults(pageSize);
        return q.getResultList();
    }

    /**
     * Counts comments created by a specific user within the last {@code seconds} seconds. Uses
     * {@code CURRENT_TIMESTAMP} from the database to avoid JVM/DB timezone mismatches.
     *
     * @param userId
     *            the user ID to filter by
     * @param seconds
     *            the number of seconds to look back
     * @return the count of comments created by the user within the window
     */
    public long countByUserInLastSeconds(final Long userId, final int seconds) {
        if (seconds <= 0) {
            throw new IllegalArgumentException("seconds must be > 0");
        }
        final var q = this.em.createNativeQuery(
                "SELECT COUNT(*) FROM comments WHERE user_id = ?1 AND created > CURRENT_TIMESTAMP - CAST(?2 AS interval)");
        q.setParameter(1, userId);
        q.setParameter(2, seconds + " seconds");
        return ((Number) q.getSingleResult()).longValue();
    }

    /**
     * Counts comments created by a specific user within the last {@code days} days. Uses {@code CURRENT_TIMESTAMP} from
     * the database to avoid JVM/DB timezone mismatches.
     *
     * @param userId
     *            the user ID to filter by
     * @param days
     *            the number of days to look back
     * @return the count of comments created by the user within the window
     */
    public long countByUserInLastDays(final Long userId, final int days) {
        if (days <= 0) {
            throw new IllegalArgumentException("days must be > 0");
        }
        final var q = this.em.createNativeQuery(
                "SELECT COUNT(*) FROM comments WHERE user_id = ?1 AND created > CURRENT_TIMESTAMP - CAST(?2 AS interval)");
        q.setParameter(1, userId);
        q.setParameter(2, days + " days");
        return ((Number) q.getSingleResult()).longValue();
    }

    /**
     * Searches comments that are not deleted and whose content matches a {@code LIKE} pattern, case-insensitively
     * (PostgreSQL lowers both), newest first, with their author, exercise and parent comment loaded.
     *
     * @param pattern
     *            a {@code LIKE} pattern with {@code !} as its escape character, as
     *            {@code SearchPatternUtil.containsPattern} builds it
     * @return the matching comments
     */
    public List<CommentEntity> search(final String pattern) {
        final var q = this.em.createNamedQuery("Comment.searchByTerm", CommentEntity.class);
        q.setParameter("s", pattern);
        return q.getResultList();
    }

    /**
     * Retrieves comments within a specified date range.
     *
     * @param start
     *            the start date and time (inclusive)
     * @param end
     *            the end date and time (inclusive)
     * @return a list of {@link CommentEntity} objects created within the date range
     */
    public List<CommentEntity> findByDateRange(final LocalDateTime start, final LocalDateTime end) {
        final var q = this.em.createNamedQuery("Comment.findByDateRange", CommentEntity.class);
        q.setParameter("s", start);
        q.setParameter("e", end);
        return q.getResultList();
    }

    /**
     * Retrieves comments with a specific status.
     *
     * @param status
     *            the status to filter by
     * @return a list of {@link CommentEntity} objects with the specified status
     */
    public List<CommentEntity> findByStatus(final CommentStatus status) {
        final var q = this.em.createNamedQuery("Comment.findByStatus", CommentEntity.class);
        q.setParameter("st", status);
        return q.getResultList();
    }

    /**
     * Retrieves comments that have been flagged by users, meeting a minimum flag count threshold.
     *
     * @param minFlags
     *            the minimum number of flags a comment must have to be included in results
     * @return a list of {@link CommentEntity} objects with at least the specified number of flags
     */
    public List<CommentEntity> findFlaggedComments(final Integer minFlags) {
        final var q = this.em.createNamedQuery("Comment.findFlaggedComments", CommentEntity.class);
        q.setParameter("m", minFlags);
        return q.getResultList();
    }

    /**
     * Takes the transaction-scoped PostgreSQL advisory lock that serializes one author's new comments; it is held until
     * the transaction ends. Its two-key form has a key space separate from the one-key lock
     * {@code UserRepository.lockAdministrators()} takes, and two authors whose IDs share a hash only wait for each
     * other. Callers take it before counting the author's comments, so that under READ COMMITTED the counts include the
     * previous holder's committed comment.
     *
     * @param userId
     *            the author's ID
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public void lockCommentsOf(final Long userId) {
        this.em.createNativeQuery("SELECT 1 FROM pg_advisory_xact_lock(?1, ?2)").setParameter(1, COMMENT_LOCK_KEY)
                .setParameter(2, Long.hashCode(userId)).getSingleResult();
    }
}
