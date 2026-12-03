package de.vptr.aimathtutor.entity;

import java.time.LocalDateTime;
import java.util.List;

import jakarta.annotation.Nullable;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.NamedQueries;
import jakarta.persistence.NamedQuery;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.Formula;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.OptimisticLock;
import org.hibernate.generator.EventType;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import de.vptr.aimathtutor.dto.Appearance;
import de.vptr.aimathtutor.entity.converter.EncryptedStringConverter;

/**
 * Entity representing users in the system.
 */
@NamedQueries({
        @NamedQuery(name = "User.findByUsername",
                query = "FROM UserEntity u LEFT JOIN FETCH u.rank WHERE u.username = :u"),
        @NamedQuery(name = "User.findByEmail",
                query = "FROM UserEntity u LEFT JOIN FETCH u.rank WHERE u.emailBlindIndex = :b"),
        @NamedQuery(name = "User.findByPublicId",
                query = "FROM UserEntity u LEFT JOIN FETCH u.rank WHERE u.publicId = :p"),
        @NamedQuery(name = "User.findAllOrdered",
                query = "FROM UserEntity u LEFT JOIN FETCH u.rank ORDER BY u.created DESC"),
        @NamedQuery(name = "User.searchByTerm",
                query = "FROM UserEntity u LEFT JOIN FETCH u.rank "
                        + "WHERE LOWER(u.username) LIKE LOWER(:s) ESCAPE '!' "
                        + "OR LOWER(u.username) LIKE :j ESCAPE '!' ORDER BY u.created DESC") })
@Entity
@DynamicUpdate
@Table(name = "users")
public class UserEntity extends BaseEntity {

    @NotBlank
    @Column(nullable = false, unique = true)
    @Nullable
    public String username;

    @NotBlank
    @Column(nullable = false)
    @JsonIgnore
    @Nullable
    public String password;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "rank_id", nullable = false)
    @JsonIgnoreProperties({ "users" })
    @Nullable
    public UserRankEntity rank;

    @Email
    @Convert(converter = EncryptedStringConverter.class)
    @Column(columnDefinition = "TEXT")
    @Nullable
    public String email;

    @Column(name = "email_blind_index", unique = true, length = 44)
    @Nullable
    @JsonIgnore
    public String emailBlindIndex;

    @Column(nullable = false)
    public boolean banned = false;

    @Column(nullable = false)
    public boolean activated = false;

    // The four @OptimisticLock(excluded) fields are the user's own settings: they stay out of the version so they
    // never make an admin's open edit stale. @DynamicUpdate writes only changed columns, so a write can't revert one.
    @OptimisticLock(excluded = true)
    @Column(name = "design", length = 20, nullable = false)
    @Enumerated(EnumType.STRING)
    public Appearance.Design design = Appearance.DEFAULT.design();

    @OptimisticLock(excluded = true)
    @Column(name = "color_mode", length = 20, nullable = false)
    @Enumerated(EnumType.STRING)
    public Appearance.ColorMode colorMode = Appearance.DEFAULT.colorMode();

    @Column(name = "activation_key")
    @JsonIgnore
    @Nullable
    public String activationKey;

    @Generated(event = EventType.INSERT)
    @Nullable
    public LocalDateTime created;

    @Generated(event = EventType.UPDATE)
    @Column(name = "last_edit")
    @Nullable
    public LocalDateTime lastEdit;

    @OptimisticLock(excluded = true)
    @Column(name = "user_avatar_emoji", length = 10)
    @Nullable
    public String userAvatarEmoji;

    @OptimisticLock(excluded = true)
    @Column(name = "tutor_avatar_emoji", length = 10)
    @Nullable
    public String tutorAvatarEmoji;

    @OneToMany(mappedBy = "user")
    @JsonIgnore
    @Nullable
    public List<ExerciseEntity> exercises;

    @OneToMany(mappedBy = "user")
    @JsonIgnore
    @Nullable
    public List<CommentEntity> comments;

    @OneToMany(mappedBy = "flagger", cascade = CascadeType.REMOVE, orphanRemoval = true)
    @JsonIgnore
    @Nullable
    public List<CommentFlagEntity> commentFlags;

    @OneToMany(mappedBy = "user", cascade = CascadeType.REMOVE, orphanRemoval = true)
    @JsonIgnore
    @Nullable
    public List<UserGroupMetaEntity> userGroupMetas;

    /**
     * Read-only count of exercises authored by this user, computed by SQL on every fetch. Avoids loading the entire
     * exercises collection when DTOs need only the size.
     */
    @Formula("(SELECT COUNT(*) FROM exercises e WHERE e.user_id = id)")
    @Nullable
    public Long exercisesCount;

    /**
     * Read-only count of comments authored by this user, computed by SQL on every fetch. Avoids loading the entire
     * comments collection when DTOs need only the size.
     */
    @Formula("(SELECT COUNT(*) FROM comments c WHERE c.user_id = id)")
    @Nullable
    public Long commentsCount;

    /**
     * Whether this account may act: activated and not banned. The one definition the session checks, the privilege
     * ceiling and the administrator count share.
     *
     * @return true if the account is activated and not banned
     */
    @JsonIgnore
    public boolean isActive() {
        return this.activated && !this.banned;
    }
}
