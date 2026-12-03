package de.vptr.aimathtutor.service;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.ValidationException;

import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;

import de.vptr.aimathtutor.dto.Permission;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.dto.UserRankDto;
import de.vptr.aimathtutor.dto.UserRankViewDto;
import de.vptr.aimathtutor.entity.UserRankEntity;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.repository.UserRankRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.SearchPatternUtil;

/**
 * Service for managing user ranks and their associated permissions. Provides operations for querying, creating,
 * updating, and deleting user ranks.
 */
@ApplicationScoped
public class UserRankService {

    private static final String NAME_TAKEN_MESSAGE = "A rank with this name already exists";

    private static final String NAME_CHARACTERS_MESSAGE = "Name may contain only letters a-z, the accented letters of"
            + " most European languages, digits, spaces and ASCII punctuation";

    @Inject
    UserRankRepository userRankRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    PermissionService permissionService;

    @Inject
    AuthService authService;

    /**
     * Matches runs of whitespace, used to collapse rank names to single spaces. It runs after NFKC, which already turns
     * most spaces (U+00A0, U+3000) into U+0020. {@code UNICODE_CHARACTER_CLASS} covers the ones NFKC keeps (U+0085,
     * U+1680, U+2028, U+2029).
     */
    private static final Pattern WHITESPACE_PATTERN = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

    /**
     * Matches one character a rank name may not hold. The name is checked on its NFKC form, after the whitespace
     * collapse and trim. Allowed are printable ASCII and the letters of Latin-1 Supplement and Latin Extended-A (U+00C0
     * to U+017F without U+00D7 and U+00F7), which write most European languages. An allowlist, because Unicode files
     * blank characters as letters (Hangul fillers) and invisible ones as marks or format characters, and other scripts
     * have letters that look like Latin ones. Not the whole Latin script, because its phonetic letters and small
     * capitals look like ASCII letters (U+1D04, a small capital C, next to "c"), so even "Teacher" would have a twin.
     * This refuses Romanian comma-below letters (U+0219, U+021B), Vietnamese, letters with an accent that has no
     * precomposed form, and typographic punctuation such as U+2019. The ranges apply to the normalized name, so a
     * letter NFKC decomposes is judged by its parts: U+013F, U+0140 and U+0149 are refused for the U+00B7 or U+02BC
     * they hold, and U+0132, U+0133 and U+017F are saved as ASCII.
     *
     * <p>
     * Accepted risks: look-alikes within the allowed letters (U+00D0 against U+0110, dotless U+0131 against "i", U+0138
     * against "k"), the same kind of gap as ASCII l, I and 1. A name stored before this rule keeps its characters until
     * the rank is next saved. Until then, a new rank with the plain name passes the exact-match lookup and the two
     * display the same, and a search that spans the old name's non-canonical part misses it, because the query is
     * normalized. Reopen this one, with a data fix or a comparison against normalized stored names, if such a pair is
     * reported.
     */
    private static final Pattern REFUSED_NAME_CHARACTER =
            Pattern.compile("[^\\x20-\\x7E\\xC0-\\xD6\\xD8-\\xF6\\xF8-\\x{17F}]");

    /**
     * Retrieves the rank of the currently authenticated user.
     *
     * @return a {@link UserRankViewDto} of the current user's rank, or null if not authenticated
     */
    @Transactional
    @Nullable
    public UserRankViewDto getCurrentUserRank() {
        final UserRankEntity rank = this.getCurrentUserRankEntity();
        return rank != null ? new UserRankViewDto(rank) : null;
    }

    /**
     * Retrieves the rank entity of the currently authenticated user. Fails closed: a user who was banned or deactivated
     * while a page was open gets no rank, so the privilege ceiling and the admin views' gating refuse them. A session
     * revoked by a password change gets no rank either. The {@link PermissionService} session checks refuse those cases
     * themselves, through {@link AuthService#requireCurrentUser()}.
     *
     * @return the current user's {@link UserRankEntity}, or null if no user is authenticated, the user no longer
     *         exists, has no rank, is banned or not activated, or the session's credentials are revoked
     */
    @Transactional
    @Nullable
    public UserRankEntity getCurrentUserRankEntity() {
        final var user = this.authService.getCurrentUserEntity();
        return user != null && user.isActive() ? user.rank : null;
    }

    /**
     * Retrieves all available user ranks in the system. Deliberately not cached: a cache that each rank write cleared
     * before its transaction ended kept any list read in between until the next write.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @return a list of all {@link UserRankViewDto} objects
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not view the administration
     */
    @Transactional
    public List<UserRankViewDto> getAllRanks(@Nullable final SessionCredentials credentials) {
        this.permissionService.requireAdminView(credentials);
        return this.userRankRepository.findAll().stream().map(UserRankViewDto::new).toList();
    }

    /**
     * Searches for user ranks matching the given query term.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @param query
     *            the search term to match against rank names; if null or blank, returns all ranks. It is normalized as
     *            rank names are, so it finds a name stored in canonical form however the query's spaces and letters are
     *            encoded
     * @return a list of matching {@link UserRankViewDto} objects
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not view the administration
     */
    @Transactional
    public List<UserRankViewDto> searchRanks(@Nullable final SessionCredentials credentials, final String query) {
        this.permissionService.requireAdminView(credentials);
        if (query == null || query.isBlank()) {
            return this.userRankRepository.findAll().stream().map(UserRankViewDto::new).toList();
        }
        final var searchTerm =
                SearchPatternUtil.containsPattern(this.normalizeRankName(query).toLowerCase(Locale.ROOT));
        final List<UserRankEntity> ranks = this.userRankRepository.search(searchTerm);
        return ranks.stream().map(UserRankViewDto::new).toList();
    }

    /**
     * Creates a new user rank with the provided permissions. Initializes all permissions from the DTO with false
     * defaults for unspecified values.
     *
     * @param rankDto
     *            the rank data including name and permissions
     * @return the newly created {@link UserRankViewDto}
     * @throws ValidationException
     *             if the rank name is invalid (blank, out of the length bounds after normalization, or holding a
     *             character outside the rank-name allowlist) or is held by another rank, or the rank grants a
     *             permission the caller's rank lacks, or the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not add ranks
     */
    @Transactional
    public UserRankViewDto createRank(final @Valid UserRankDto rankDto) {
        this.permissionService.requireUserRankAdd();
        final Set<Permission> ceiling = this.requireCallerPermissions();

        final UserRankEntity rank = new UserRankEntity();

        // Store the name as canonical plain text: it is searched and is rendered as a Vaadin text node
        // (escaped at output). HTML-encoding it here would corrupt both the search and the displayed value.
        final String name = this.normalizeAndValidateRankName(rankDto.name);
        this.requireNameFree(name, null);
        rank.name = name;

        applyPermissions(rank, rankDto);
        requireWithin(rank, ceiling);

        this.persistRank(rank);
        return new UserRankViewDto(rank);
    }

    /**
     * Updates an existing user rank with new permission values. Performs complete replacement of all permissions (PUT
     * semantics). A non-null {@code rankDto.version} must equal the stored version, or the update is refused as stale;
     * the check runs after the target is loaded and the privilege ceiling is checked, before anything is modified. Null
     * skips the check.
     *
     * @param publicId
     *            the public ID of the rank to update
     * @param rankDto
     *            the new rank data with updated permissions
     * @return the updated {@link UserRankViewDto}
     * @throws ValidationException
     *             if the rank is not found, the new name is invalid (blank, out of the length bounds after
     *             normalization, or holding a character outside the rank-name allowlist) or is held by another rank,
     *             the rank, before or after the change, grants a permission the caller's rank lacks, the change would
     *             leave no active Administrator, or the DTO's version is stale, or the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not edit ranks
     */
    @Transactional
    public UserRankViewDto updateRank(final String publicId, final @Valid UserRankDto rankDto) {
        final var target = this.loadRankForEdit(publicId, rankDto.version);
        final UserRankEntity existingRank = target.rank();
        final Set<Permission> ceiling = target.ceiling();
        final boolean holdsLastAdministrators = this.holdsLastAdministrators(existingRank);

        // Complete replacement (PUT semantics)
        // The name is assigned only after the lookup: a query run while the rank is dirty would flush its UPDATE first
        final String name = this.normalizeAndValidateRankName(rankDto.name);
        this.requireNameFree(name, existingRank.publicId);
        existingRank.name = name;
        applyPermissions(existingRank, rankDto);
        requireWithin(existingRank, ceiling);
        requireAdministrationKept(existingRank, holdsLastAdministrators);

        this.persistRank(existingRank);
        return new UserRankViewDto(existingRank);
    }

    /**
     * Deletes a user rank by public ID. Prevents deletion if users are currently assigned to this rank.
     *
     * @param publicId
     *            the public ID of the rank to delete
     * @return {@code true} if deletion succeeded, {@code false} if rank not found
     * @throws ValidationException
     *             if the rank has assigned users, grants a permission the caller's rank lacks, or the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not delete ranks
     */
    @Transactional
    public boolean deleteRank(final String publicId) {
        this.permissionService.requireUserRankDelete();

        final UserRankEntity rank = this.userRankRepository.findByPublicId(publicId).orElse(null);
        if (rank == null) {
            return false;
        }
        requireWithin(rank, this.requireCallerPermissions());

        // Check if rank has associated users using COUNT query
        final long userCount = this.userRepository.countByRankPublicId(publicId);
        if (userCount > 0) {
            throw new ValidationException(
                    "Cannot delete rank because " + userCount + " user(s) are assigned to this rank. "
                            + "Please reassign these users to a different rank before deleting.");
        }

        try {
            final boolean deleted = this.userRankRepository.deleteByPublicId(publicId);
            this.userRankRepository.flush();
            return deleted;
        } catch (final ConstraintViolationException e) {
            // users_rank_id_fkey is the only constraint the delete can violate: a user assigned after the count
            throw e.getKind() == ConstraintKind.FOREIGN_KEY
                    ? new ValidationException("Cannot delete rank because users are assigned to this rank. "
                            + "Please reassign these users to a different rank before deleting.", e)
                    : e;
        }
    }

    /**
     * Refuses a name another rank holds. A rank keeps its own name.
     *
     * @param normalized
     *            the normalized name to write
     * @param targetPublicId
     *            the public ID of the rank being saved; null when creating one
     * @throws ValidationException
     *             if another rank holds the name
     */
    private void requireNameFree(final String normalized, @Nullable final String targetPublicId) {
        if (this.userRankRepository.findByName(normalized)
                .filter(holder -> !Objects.equals(holder.publicId, targetPublicId)).isPresent()) {
            throw new ValidationException(NAME_TAKEN_MESSAGE);
        }
    }

    /**
     * Writes the rank and flushes inside the try, so a name taken after {@link #requireNameFree} still becomes a
     * refusal.
     *
     * @param rank
     *            the new or changed rank
     * @throws ValidationException
     *             if the name's unique constraint fails
     */
    private void persistRank(final UserRankEntity rank) {
        try {
            this.userRankRepository.persist(rank);
            // @Version advances at flush: flush so the returned DTO carries the new version
            this.userRankRepository.flush();
        } catch (final ConstraintViolationException e) {
            // The name is the only UNIQUE constraint a rank write can fail, as id and public_id are generated: a save
            // that got past requireNameFree
            throw e.getKind() == ConstraintKind.UNIQUE ? new ValidationException(NAME_TAKEN_MESSAGE, e) : e;
        }
    }

    /**
     * Returns the current user's permissions: the ceiling for the users and ranks they may change, assign or grant.
     * Callers editing a rank must read it before the edit, because the rank may be the caller's own.
     *
     * @return the current user's rank permissions, as returned by {@link UserRankEntity#granted()}
     * @throws PermissionDeniedException
     *             if there is no current user with a rank; the permission check that runs first makes that unexpected
     */
    public Set<Permission> requireCallerPermissions() {
        return this.requireCallerRank().granted();
    }

    /**
     * Returns the current user's rank, for callers that need more of it than its permissions.
     *
     * @return the current user's rank
     * @throws ValidationException
     *             if the session has ended, e.g. the caller was deleted after the permission check that runs first
     * @throws PermissionDeniedException
     *             if the current user has no rank; the permission check that runs first makes that unexpected
     */
    public UserRankEntity requireCallerRank() {
        final UserRankEntity rank = this.permissionService.findCurrentUserRank();
        if (rank == null) {
            // Without the administrator lock, the caller may have been deleted since the permission check read it
            this.authService.requireCurrentUser();
            throw new PermissionDeniedException("You do not have permission to perform this action");
        }
        return rank;
    }

    /**
     * Refuses a rank that grants a permission outside the caller's {@code ceiling}: one the caller may not create,
     * edit, delete or assign.
     *
     * @param rank
     *            the rank to check; null passes
     * @param ceiling
     *            the caller's permissions, from {@link #requireCallerPermissions()}
     * @throws ValidationException
     *             if the rank grants a permission the caller's rank lacks
     */
    public static void requireWithin(@Nullable final UserRankEntity rank, final Set<Permission> ceiling) {
        if (rank != null && rank.grantsBeyond(ceiling)) {
            throw new ValidationException(AppConstants.PRIVILEGE_CEILING_MESSAGE);
        }
    }

    /**
     * Whether every active Administrator holds this rank, and there is at least one, so that taking any permission from
     * the rank (see {@link UserRepository#grantsAdministration}) would leave none. Must run before the rank is
     * modified: Hibernate flushes pending changes before the count queries.
     *
     * @param rank
     *            the unmodified rank
     * @return true if the rank's users are all the active Administrators there are
     */
    private boolean holdsLastAdministrators(final UserRankEntity rank) {
        return UserRepository.grantsAdministration(rank) && rank.id != null
                && this.userRepository.countActiveAdministratorsOutsideRank(rank.id) == 0
                && this.userRepository.countActiveAdministrators() > 0;
    }

    /**
     * Refuses a rank change that takes administration from the rank holding the last active Administrators. The
     * caller's transaction rolls back on the exception, discarding the changes already applied to the rank.
     *
     * @param rank
     *            the modified rank
     * @param holdsLastAdministrators
     *            the result of {@link #holdsLastAdministrators} before the modification
     * @throws ValidationException
     *             if the rank held the last active Administrators and no longer grants administration
     */
    private static void requireAdministrationKept(final UserRankEntity rank, final boolean holdsLastAdministrators) {
        if (holdsLastAdministrators && !UserRepository.grantsAdministration(rank)) {
            throw new ValidationException(AppConstants.LAST_ADMINISTRATOR_MESSAGE);
        }
    }

    /**
     * The one writer of a rank's permission flags. A constant without a case here fails {@code PermissionTest}.
     *
     * @param rank
     *            the rank to change
     * @param permission
     *            the permission to write
     * @param value
     *            true to grant it
     */
    @SuppressWarnings("PMD.CyclomaticComplexity")
    public static void setPermission(final UserRankEntity rank, final Permission permission, final boolean value) {
        switch (permission) {
            case ADMIN_VIEW -> {
                rank.adminView = value;
            }
            case EXERCISE_ADD -> {
                rank.exerciseAdd = value;
            }
            case EXERCISE_EDIT -> {
                rank.exerciseEdit = value;
            }
            case EXERCISE_DELETE -> {
                rank.exerciseDelete = value;
            }
            case LESSON_ADD -> {
                rank.lessonAdd = value;
            }
            case LESSON_EDIT -> {
                rank.lessonEdit = value;
            }
            case LESSON_DELETE -> {
                rank.lessonDelete = value;
            }
            case COMMENT_ADD -> {
                rank.commentAdd = value;
            }
            case COMMENT_EDIT -> {
                rank.commentEdit = value;
            }
            case COMMENT_DELETE -> {
                rank.commentDelete = value;
            }
            case USER_ADD -> {
                rank.userAdd = value;
            }
            case USER_EDIT -> {
                rank.userEdit = value;
            }
            case USER_DELETE -> {
                rank.userDelete = value;
            }
            case USER_GROUP_ADD -> {
                rank.userGroupAdd = value;
            }
            case USER_GROUP_EDIT -> {
                rank.userGroupEdit = value;
            }
            case USER_GROUP_DELETE -> {
                rank.userGroupDelete = value;
            }
            case USER_RANK_ADD -> {
                rank.userRankAdd = value;
            }
            case USER_RANK_EDIT -> {
                rank.userRankEdit = value;
            }
            case USER_RANK_DELETE -> {
                rank.userRankDelete = value;
            }
            case AI_CONFIG_EDIT -> {
                rank.aiConfigEdit = value;
            }
            default -> throw new IllegalArgumentException("No field for " + permission);
        }
    }

    /**
     * Applies the DTO's permissions to the entity. A permission the DTO does not provide becomes false.
     *
     * @param target
     *            the entity to update
     * @param source
     *            the DTO to read from
     */
    private static void applyPermissions(final UserRankEntity target, final UserRankDto source) {
        for (final var permission : Permission.values()) {
            setPermission(target, permission, source.has(permission));
        }
    }

    /**
     * Normalizes a rank name to canonical plain text: the name is put in NFKC form, runs of whitespace are collapsed to
     * single spaces, and surrounding whitespace and control characters (everything up to U+0020, as
     * {@code String.trim()} removes) are trimmed. A null input yields an empty string.
     *
     * @param name
     *            the raw rank name
     * @return the normalized name, or an empty string if {@code name} is null or holds only such characters
     */
    private String normalizeRankName(@Nullable final String name) {
        if (name == null) {
            return "";
        }
        return WHITESPACE_PATTERN.matcher(Normalizer.normalize(name, Normalizer.Form.NFKC)).replaceAll(" ").trim();
    }

    /**
     * Normalizes a rank name with {@link #normalizeRankName(String)} and validates it: null/blank, out-of-bounds
     * lengths and characters {@link #REFUSED_NAME_CHARACTER} matches are rejected. The message names the first such
     * character of the normalized name, which can differ from the one typed (U+3164 is reported as U+1160). The length
     * check enforces the same {@code @Size} bounds declared on {@link UserRankDto#name} against the normalized value,
     * so persisted names always satisfy them even though normalization can change the input's length.
     *
     * @param name
     *            the raw rank name from the DTO
     * @return the normalized, non-blank rank name
     * @throws ValidationException
     *             if the name is null/blank after normalization, outside the allowed length bounds, or holds a
     *             character {@link #REFUSED_NAME_CHARACTER} matches
     */
    private String normalizeAndValidateRankName(@Nullable final String name) {
        final String normalized = this.normalizeRankName(name);
        if (normalized.isEmpty()) {
            throw new ValidationException("Name is required");
        }
        if (normalized.length() < AppConstants.USERRANK_NAME_MIN_LENGTH
                || normalized.length() > AppConstants.USERRANK_NAME_MAX_LENGTH) {
            throw new ValidationException("Name must be between " + AppConstants.USERRANK_NAME_MIN_LENGTH + " and "
                    + AppConstants.USERRANK_NAME_MAX_LENGTH + " characters");
        }
        final var refused = REFUSED_NAME_CHARACTER.matcher(normalized);
        if (refused.find()) {
            throw new ValidationException(NAME_CHARACTERS_MESSAGE
                    + String.format(Locale.ROOT, " (found U+%04X)", refused.group().codePointAt(0)));
        }
        return normalized;
    }

    /** A rank loaded for an edit and the caller's permissions, read before the edit. */
    private record RankEdit(UserRankEntity rank, Set<Permission> ceiling) {
    }

    /**
     * Takes the administrator lock, checks the edit permission, loads the rank, and refuses it above the caller's
     * ceiling or when {@code version} is stale, all before anything is modified.
     */
    private RankEdit loadRankForEdit(final String publicId, @Nullable final Long version) {
        this.userRepository.lockAdministrators();
        this.permissionService.requireUserRankEdit();

        final UserRankEntity rank = this.requireRankFound(publicId);
        // Read before the edit: the caller's own rank may be the one being edited
        final Set<Permission> ceiling = this.requireCallerPermissions();
        requireWithin(rank, ceiling);
        rank.requireVersion(version);
        return new RankEdit(rank, ceiling);
    }

    private UserRankEntity requireRankFound(final String publicId) {
        final var existing = this.userRankRepository.findByPublicId(publicId).orElse(null);
        if (existing == null) {
            throw new ValidationException("User rank not found");
        }
        return existing;
    }
}
