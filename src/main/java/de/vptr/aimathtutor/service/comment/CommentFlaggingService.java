package de.vptr.aimathtutor.service.comment;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.ValidationException;

import org.jboss.logging.Logger;

import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.dto.CommentViewDto;
import de.vptr.aimathtutor.entity.CommentEntity;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.repository.CommentFlagRepository;
import de.vptr.aimathtutor.repository.CommentRepository;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.LogUtil;

/**
 * Service for flagging comments and retrieving flagged comments.
 */
@ApplicationScoped
public class CommentFlaggingService {

    private static final Logger LOG = Logger.getLogger(CommentFlaggingService.class);

    @Inject
    CommentRepository commentRepository;

    @Inject
    CommentFlagRepository commentFlagRepository;

    /**
     * Flag a comment for moderation review.
     *
     * @param commentPublicId
     *            the comment public ID
     * @param flagger
     *            the flagging user, resolved from the session by the caller
     * @param reason
     *            the reason for flagging
     * @throws ValidationException
     *             if the comment does not exist or is not visible, it is the flagger's own, or the flagger has flagged
     *             it already
     */
    @Transactional
    void flagComment(final String commentPublicId, final UserEntity flagger, final String reason) {
        final Long flaggerId = flagger.id;
        LOG.debugf("Flagging comment: commentPublicId=%s, flaggerId=%s, reasonProvided=%s",
                LogUtil.safe(commentPublicId), flaggerId, reason != null && !reason.isBlank());

        final CommentEntity comment = this.commentRepository.findByPublicId(commentPublicId).orElse(null);
        if (comment == null) {
            LOG.warnf("Flag comment failed: comment not found commentPublicId=%s, flaggerId=%s",
                    LogUtil.safe(commentPublicId), LogUtil.safe(flaggerId));
            throw new ValidationException(AppConstants.COMMENT_UNAVAILABLE_MESSAGE);
        }

        if (comment.status != CommentStatus.VISIBLE) {
            LOG.warnf("Flag comment refused: comment not visible commentPublicId=%s, flaggerId=%s",
                    LogUtil.safe(commentPublicId), LogUtil.safe(flaggerId));
            throw new ValidationException(AppConstants.COMMENT_UNAVAILABLE_MESSAGE);
        }

        // Prevent self-flagging
        if (comment.user != null && Objects.equals(comment.user.id, flaggerId)) {
            LOG.warnf("Self-flag attempt: commentPublicId=%s, flaggerId=%s", LogUtil.safe(commentPublicId),
                    LogUtil.safe(flaggerId));
            throw new ValidationException("Cannot flag your own comment");
        }

        // Create flag record via repository (repository handles duplicate-check)
        this.commentFlagRepository.createFlag(comment, flagger);

        // Increment flag count
        comment.flagsCount = comment.flagsCount + 1;

        // If flagged enough times, auto-hide
        if (comment.flagsCount >= AppConstants.COMMENT_AUTO_HIDE_THRESHOLD) {
            comment.status = CommentStatus.HIDDEN;
            LOG.warnf("Comment auto-hidden due to flags: commentPublicId=%s, flagCount=%s",
                    LogUtil.safe(commentPublicId), comment.flagsCount);
        }

        this.commentRepository.persist(comment);
        LOG.infof("Comment flagged: commentPublicId=%s, flaggerId=%s, newFlagCount=%s", LogUtil.safe(commentPublicId),
                LogUtil.safe(flaggerId), comment.flagsCount);
    }

    /**
     * Find comments with N or more flags (for moderation).
     *
     * @param minFlags
     *            the minimum number of flags
     * @return a list of flagged {@link CommentViewDto}s
     */
    @Transactional
    List<CommentViewDto> findFlaggedComments(final Integer minFlags) {
        final List<CommentEntity> comments = this.commentRepository.findFlaggedComments(minFlags);
        return comments.stream().map(CommentViewDto::new).collect(Collectors.toList());
    }
}
