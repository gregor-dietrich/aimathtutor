package de.vptr.aimathtutor.repository;

import java.util.Objects;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Transactional;
import jakarta.validation.ValidationException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.hibernate.exception.ConstraintViolationException;

import de.vptr.aimathtutor.entity.CommentEntity;
import de.vptr.aimathtutor.entity.CommentFlagEntity;
import de.vptr.aimathtutor.entity.UserEntity;

/**
 * Repository for managing comment flag entities (reports/flags). Provides database access for comment moderation
 * including flag creation, lookup, and user flag tracking operations.
 */
@ApplicationScoped
public class CommentFlagRepository extends AbstractRepository {

    /**
     * Checks if a specific user has already flagged a given comment.
     *
     * @param commentId
     *            the ID of the comment to check
     * @param userId
     *            the ID of the user who may have flagged it
     * @return true if the user has flagged the comment, false otherwise; returns false if commentId or userId is null
     */
    public boolean hasUserFlaggedComment(final Long commentId, final Long userId) {
        if (commentId == null || userId == null) {
            return false;
        }
        final var q = super.em.createNamedQuery("CommentFlag.countByCommentAndFlagger", Long.class);
        q.setParameter("c", commentId);
        q.setParameter("u", userId);
        return q.getSingleResult() > 0;
    }

    /**
     * Create and persist a new flag for a comment by a user.
     *
     * @throws ValidationException
     *             if the user already flagged the comment
     * @throws WebApplicationException
     *             with BAD_REQUEST if the comment or the flagger is null
     */
    @Transactional
    public CommentFlagEntity createFlag(final CommentEntity comment, final UserEntity flagger) {
        if (comment == null || flagger == null) {
            throw new WebApplicationException("Comment or flagger not provided", Response.Status.BAD_REQUEST);
        }

        if (this.hasUserFlaggedComment(Objects.requireNonNull(comment.id), Objects.requireNonNull(flagger.id))) {
            throw new ValidationException("You have already flagged this comment");
        }

        final var flag = new CommentFlagEntity();
        flag.comment = comment;
        flag.flagger = flagger;

        this.persistFlag(flag);
        return flag;
    }

    private void persistFlag(final CommentFlagEntity flag) {
        try {
            super.em.persist(flag);
            super.em.flush();
        } catch (final PersistenceException e) {
            if (isConstraintViolation(e)) {
                throw new ValidationException("You have already flagged this comment", e);
            }
            throw e;
        }
    }

    private static boolean isConstraintViolation(final Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException) {
                return true;
            }
        }
        return false;
    }
}
