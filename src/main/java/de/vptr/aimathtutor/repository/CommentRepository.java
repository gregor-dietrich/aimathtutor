package de.vptr.aimathtutor.repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.transaction.Transactional;

import de.vptr.aimathtutor.dto.CommentFilter;
import de.vptr.aimathtutor.entity.CommentEntity;
import de.vptr.aimathtutor.util.SearchPatternUtil;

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
     * Retrieves the comments that meet all conditions of the filter, with their author and exercise loaded. They come
     * newest first (ties: higher id first); when the filter asks for flags, the most flagged come first.
     *
     * @param filter
     *            the conditions; see {@link CommentFilter}
     * @param maxResults
     *            the most comments to return
     * @return the matching comments
     */
    public List<CommentEntity> findFiltered(final CommentFilter filter, final int maxResults) {
        final var cb = this.em.getCriteriaBuilder();
        final var query = cb.createQuery(CommentEntity.class);
        final var root = query.from(CommentEntity.class);
        root.fetch("user", JoinType.LEFT);
        root.fetch("exercise", JoinType.LEFT);

        final var pattern = cb.parameter(String.class);
        final var order = new ArrayList<Order>(List.of(cb.desc(root.get("created")), cb.desc(root.get("id"))));
        if (filter.minFlags() > 0) {
            order.add(0, cb.desc(root.get("flagsCount")));
        }

        final var typed = this.em.createQuery(query.select(root)
                .where(conditions(cb, root, filter, pattern).toArray(Predicate[]::new)).orderBy(order));
        final var text = filter.text();
        if (text != null) {
            typed.setParameter(pattern, SearchPatternUtil.containsPattern(text));
        }
        return typed.setMaxResults(maxResults).getResultList();
    }

    /** One predicate per set component of the filter; a set text is matched against {@code pattern}. */
    private static List<Predicate> conditions(final CriteriaBuilder cb, final Root<CommentEntity> root,
            final CommentFilter filter, final Expression<String> pattern) {
        final var conditions = new ArrayList<Predicate>();
        if (filter.text() != null) {
            conditions.add(cb.like(cb.lower(root.get("content")), cb.lower(pattern), SearchPatternUtil.ESCAPE_CHAR));
        }
        final var startDate = filter.startDate();
        if (startDate != null) {
            conditions.add(cb.greaterThanOrEqualTo(root.get("created"), startDate.atStartOfDay()));
        }
        final var endDate = filter.endDate();
        if (endDate != null) {
            conditions.add(cb.lessThan(root.get("created"), endDate.plusDays(1).atStartOfDay()));
        }
        if (filter.userId() != null) {
            conditions.add(cb.equal(root.get("user").get("id"), filter.userId()));
        }
        if (filter.exerciseId() != null) {
            conditions.add(cb.equal(root.get("exercise").get("id"), filter.exerciseId()));
        }
        if (filter.status() != null) {
            conditions.add(cb.equal(root.get("status"), filter.status()));
        }
        if (filter.minFlags() > 0) {
            conditions.add(cb.greaterThanOrEqualTo(root.get("flagsCount"), filter.minFlags()));
        }
        return conditions;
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
     * Persists a comment entity to the database.
     *
     * @param comment
     *            the comment to persist
     */
    @Transactional
    public void persist(final CommentEntity comment) {
        this.em.persist(comment);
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
