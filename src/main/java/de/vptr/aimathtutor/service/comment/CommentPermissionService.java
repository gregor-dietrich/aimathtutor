package de.vptr.aimathtutor.service.comment;

import java.util.Objects;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.ValidationException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response.Status;

import org.jboss.logging.Logger;

import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.entity.CommentEntity;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.LogUtil;

/**
 * Service for comment ownership checks and for who may edit or soft-delete a comment: its author while it is visible,
 * anyone else through the rank permissions (commentEdit, commentDelete) that {@link PermissionService} enforces.
 */
@ApplicationScoped
public class CommentPermissionService {

    private static final Logger LOG = Logger.getLogger(CommentPermissionService.class);

    @Inject
    PermissionService permissionService;

    /**
     * Checks if the given user is the author of the comment.
     *
     * @param comment
     *            the comment to check
     * @param user
     *            the user to check
     * @return true if the user authored the comment
     */
    public boolean isAuthor(final CommentEntity comment, final UserEntity user) {
        return user != null && comment.user != null && Objects.equals(comment.user.id, user.id);
    }

    /**
     * Verifies that the requester is the author of the comment. Throws {@link WebApplicationException} with FORBIDDEN
     * status if not.
     *
     * @param comment
     *            the comment to check
     * @param requester
     *            the user requesting the action
     * @throws WebApplicationException
     *             if the requester is not the author
     */
    public void verifyIsAuthorOrThrow(final CommentEntity comment, final UserEntity requester) {
        if (!this.isAuthor(comment, requester)) {
            throw new WebApplicationException("Not authorized: you are not the author of this comment",
                    Status.FORBIDDEN);
        }
    }

    /**
     * Checks that the requester may edit the comment. A non-author needs the comment-edit permission and may edit a
     * comment in any status. An author may edit only while the comment is visible and its thread's first comment is not
     * hidden.
     *
     * @param comment
     *            the comment to edit
     * @param requester
     *            the signed-in user
     * @throws ValidationException
     *             if its author edits it while it is not visible or its thread's first comment is hidden
     * @throws PermissionDeniedException
     *             if a non-author lacks the permission
     */
    public void requireMayEdit(final CommentEntity comment, final UserEntity requester) {
        if (!this.isAuthor(comment, requester)) {
            this.permissionService.requireCommentEdit();
        } else if (comment.status != CommentStatus.VISIBLE
                || comment.topLevelAncestor().status == CommentStatus.HIDDEN) {
            throw refuseNotVisible("Edit", comment, requester);
        }
    }

    /**
     * Checks that the requester may soft-delete the comment. A non-author needs the comment-delete permission and may
     * delete a comment in any status. An author may delete only a visible comment.
     *
     * @param comment
     *            the comment to delete
     * @param requester
     *            the signed-in user
     * @throws ValidationException
     *             if its author deletes it while it is not visible
     * @throws PermissionDeniedException
     *             if a non-author lacks the permission
     */
    public void requireMaySoftDelete(final CommentEntity comment, final UserEntity requester) {
        if (!this.isAuthor(comment, requester)) {
            this.permissionService.requireCommentDelete();
        } else if (comment.status != CommentStatus.VISIBLE) {
            throw refuseNotVisible("Delete", comment, requester);
        }
    }

    private static ValidationException refuseNotVisible(final String action, final CommentEntity comment,
            final UserEntity requester) {
        LOG.warnf("%s comment refused: comment not visible or thread hidden commentPublicId=%s, requesterId=%s",
                LogUtil.safe(action), LogUtil.safe(comment.publicId), LogUtil.safe(requester.id));
        return new ValidationException(AppConstants.COMMENT_UNAVAILABLE_MESSAGE);
    }
}
