package de.vptr.aimathtutor.entity;

import java.time.LocalDateTime;

import jakarta.annotation.Nullable;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.NamedQueries;
import jakarta.persistence.NamedQuery;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;

import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;

/**
 * Entity representing comments on exercises.
 */
@NamedQueries({ @NamedQuery(name = "Comment.findByPublicId", query = "FROM CommentEntity WHERE publicId = :id"),
        @NamedQuery(name = "Comment.findAllWithRelations",
                query = "SELECT c FROM CommentEntity c "
                        + "LEFT JOIN FETCH c.user LEFT JOIN FETCH c.exercise LEFT JOIN FETCH c.parentComment "
                        + "ORDER BY c.created DESC, c.id DESC"),
        @NamedQuery(name = "Comment.findByExerciseIdWithRelations",
                query = "SELECT c FROM CommentEntity c "
                        + "LEFT JOIN FETCH c.user LEFT JOIN FETCH c.exercise LEFT JOIN FETCH c.parentComment "
                        + "WHERE c.exercise.id = :e ORDER BY c.created DESC, c.id DESC"),
        @NamedQuery(name = "Comment.findByUserIdWithRelations",
                query = "SELECT c FROM CommentEntity c "
                        + "LEFT JOIN FETCH c.user LEFT JOIN FETCH c.exercise LEFT JOIN FETCH c.parentComment "
                        + "WHERE c.user.id = :u ORDER BY c.created DESC"),
        @NamedQuery(name = "Comment.findRepliesWithRelations",
                query = "SELECT c FROM CommentEntity c "
                        + "LEFT JOIN FETCH c.user LEFT JOIN FETCH c.exercise LEFT JOIN FETCH c.parentComment "
                        + "WHERE c.parentComment.id IN :p AND c.status = 'VISIBLE' ORDER BY c.created ASC, c.id ASC"),
        @NamedQuery(name = "Comment.findNewestRepliesWithRelations",
                query = "SELECT c FROM CommentEntity c "
                        + "LEFT JOIN FETCH c.user LEFT JOIN FETCH c.exercise LEFT JOIN FETCH c.parentComment "
                        + "WHERE c.id IN (SELECT r.id FROM (SELECT x.id AS id, ROW_NUMBER() OVER "
                        + "(PARTITION BY x.parentComment.id ORDER BY x.created DESC, x.id DESC) AS rn "
                        + "FROM CommentEntity x WHERE x.parentComment.id IN :p AND x.status = 'VISIBLE') r "
                        + "WHERE r.rn <= :n) ORDER BY c.created ASC, c.id ASC"),
        @NamedQuery(name = "Comment.findTopLevelByExercise",
                query = "SELECT c FROM CommentEntity c LEFT JOIN FETCH c.user LEFT JOIN FETCH c.exercise "
                        + "WHERE c.exercise.id = :e AND c.parentComment IS NULL AND (c.status = 'VISIBLE' "
                        + "OR (c.status = 'DELETED' AND EXISTS (SELECT 1 FROM CommentEntity r "
                        + "WHERE r.parentComment = c AND r.status = 'VISIBLE'))) "
                        + "ORDER BY c.created DESC, c.id DESC"),
        @NamedQuery(name = "Comment.searchByTerm",
                query = "SELECT c FROM CommentEntity c "
                        + "LEFT JOIN FETCH c.user LEFT JOIN FETCH c.exercise LEFT JOIN FETCH c.parentComment "
                        + "WHERE LOWER(c.content) LIKE LOWER(:s) ESCAPE '!' AND c.status != 'DELETED' "
                        + "ORDER BY c.created DESC"),
        @NamedQuery(name = "Comment.findByDateRange",
                query = "FROM CommentEntity WHERE created BETWEEN :s AND :e ORDER BY created DESC"),
        @NamedQuery(name = "Comment.findByStatus",
                query = "FROM CommentEntity WHERE status = :st ORDER BY created DESC"),
        @NamedQuery(name = "Comment.findFlaggedComments",
                query = "FROM CommentEntity WHERE flagsCount >= :m AND status = 'VISIBLE' ORDER BY flagsCount DESC"), })
@Entity
@Table(name = "comments")
public class CommentEntity extends BaseEntity {

    @Column(columnDefinition = "TEXT", nullable = false)
    @NotBlank
    @Nullable
    public String content;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "exercise_id", nullable = false)
    @Nullable
    public ExerciseEntity exercise;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    @Nullable
    public UserEntity user;

    @Generated(event = EventType.INSERT)
    @Nullable
    public LocalDateTime created;

    @Generated(event = EventType.UPDATE)
    @Column(name = "last_edit")
    @Nullable
    public LocalDateTime lastEdit;

    // NEW: Threading support
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_comment_id")
    @Nullable
    public CommentEntity parentComment;

    // NEW: Moderation support
    @Column(length = 20)
    @Enumerated(EnumType.STRING)
    public CommentStatus status = CommentStatus.VISIBLE; // VISIBLE, HIDDEN, DELETED

    @Column(name = "flags_count")
    public int flagsCount = 0;

    @Column(name = "session_id", length = 255)
    @Nullable
    public String sessionId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "deleted_by")
    @Nullable
    public UserEntity deletedBy;

    @Column(name = "deleted_at")
    @Nullable
    public LocalDateTime deletedAt;

    @Column(name = "moderation_reason", length = 500)
    @Nullable
    public String moderationReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "moderator_id")
    @Nullable
    public UserEntity moderator;

    @Column(name = "moderation_action", length = 20)
    @Nullable
    public String moderationAction;

    @Column(name = "moderated_at")
    @Nullable
    public LocalDateTime moderatedAt;

    /**
     * The top-level comment of this comment's thread, this comment itself when it is one. Threads are one level deep
     * (migration V3 moved older, deeper rows, except rows on a parent cycle, which no thread shows), so this is one
     * step. Status is not checked.
     *
     * @return the parent, or this comment when it has none
     */
    public CommentEntity topLevelAncestor() {
        final var parent = this.parentComment;
        return parent != null ? parent : this;
    }
}
