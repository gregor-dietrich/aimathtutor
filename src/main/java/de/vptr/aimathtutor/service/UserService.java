package de.vptr.aimathtutor.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.ValidationException;
import jakarta.validation.Validator;

import org.jboss.logging.Logger;

import de.vptr.aimathtutor.dto.Appearance;
import de.vptr.aimathtutor.dto.Permission;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.dto.UserDto;
import de.vptr.aimathtutor.dto.UserSettingsDto;
import de.vptr.aimathtutor.dto.UserViewDto;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.entity.UserRankEntity;
import de.vptr.aimathtutor.event.UserAccountChangedEvent;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.repository.UserRankRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.service.security.LoginAttemptService;
import de.vptr.aimathtutor.service.security.LoginAttemptService.PasswordChangeAttempt;
import de.vptr.aimathtutor.service.security.PasswordHashingService;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.LogUtil;

/**
 * Service for managing user accounts and authentication. Provides CRUD operations with password hashing, email
 * normalization, and rank assignment. Handles username/email uniqueness validation and password verification.
 */
// The class total is over PMD's limit unless the account writes are split across beans. This also hides each
// method's own cyclomatic finding, as the build allows no narrower suppression, so the cognitive and NPath rules are
// the per-method check here
@SuppressWarnings("PMD.CyclomaticComplexity")
@ApplicationScoped
public class UserService {

    private static final Logger LOG = Logger.getLogger(UserService.class);

    /** The Admin rank seeded by V1. */
    private static final String ADMIN_RANK_PUBLIC_ID = "01ARZ3NDEKTSV4RRFFQ69G5FAV";

    /** The admin account seeded by releases before 5.0.0. Every seeded account's published password is its username. */
    private static final String SEEDED_ADMIN_USERNAME = "admin";

    /** The demo accounts seeded by releases before 5.0.0. */
    private static final List<String> SEEDED_DEMO_USERNAMES = List.of("teacher", "student1", "student2");

    @Inject
    PasswordHashingService passwordHashingService;

    @Inject
    UserRepository userRepository;

    @Inject
    UserRankRepository userRankRepository;

    @Inject
    UserRankService userRankService;

    @Inject
    PermissionService permissionService;

    @Inject
    AuthService authService;

    @Inject
    Validator validator;

    @Inject
    LoginAttemptService loginAttemptService;

    @Inject
    Event<UserAccountChangedEvent> accountChangedEvent;

    /**
     * Retrieves all users in the system.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @return a list of all {@link UserViewDto}s
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not view the administration
     */
    @Transactional
    public List<UserViewDto> getAllUsers(@Nullable final SessionCredentials credentials) {
        this.permissionService.requireAdminView(credentials);
        return this.userRepository.findAll().stream().map(UserViewDto::new).toList();
    }

    /**
     * Finds a user by username.
     *
     * @param username
     *            the username to search for
     * @return an {@link Optional} containing the {@link UserViewDto}, or empty if not found
     */
    private Optional<UserViewDto> findByUsername(final String username) {
        return this.userRepository.findByUsernameOptional(username).map(UserViewDto::new);
    }

    /**
     * Creates a new user account with provided information. Validates required fields (username, password), checks for
     * duplicate username/email, hashes password with bcrypt, and requires an existing rank. Without the admin view
     * permission the caller cannot activate or ban: {@code activated} and {@code banned} in the DTO are ignored and the
     * new user is neither. The rank is not gated by {@code userRankEdit}; it stays required and bounded by the caller's
     * own permissions.
     *
     * @param userDto
     *            the user data transfer object with creation details
     * @return the created {@link UserViewDto}
     * @throws ValidationException
     *             if username/email is duplicate, required fields are missing, the username or the password is invalid,
     *             the rank is not found or grants a permission the caller's rank lacks, or the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not add users
     */
    @Transactional
    public UserViewDto createUser(final @Valid UserDto userDto) {
        this.permissionService.requireUserAdd();
        return this.insertUser(userDto, this.userRankService.requireCallerRank());
    }

    /**
     * Tells whether any user account exists.
     *
     * @return true if at least one user exists
     */
    @Transactional
    public boolean hasUsers() {
        return this.userRepository.countAll() > 0;
    }

    /**
     * Tells whether an activated, unbanned user holds every permission.
     *
     * @return true if at least one active administrator exists
     */
    @Transactional
    public boolean hasActiveAdministrator() {
        return this.userRepository.countActiveAdministrators() > 0;
    }

    /**
     * Creates the initial admin account, but only while no user exists. It needs no permission check because there is
     * nobody yet who could hold one; once any account exists, it does nothing.
     *
     * @param username
     *            the admin username
     * @param password
     *            the admin password; must satisfy the regular password rules
     * @return true if the admin was created, false if users already exist
     * @throws ValidationException
     *             if the username or password is invalid
     */
    @Transactional
    public boolean createInitialAdmin(final String username, final String password) {
        if (this.hasUsers()) {
            return false;
        }
        final var admin = new UserDto(username, password, null, ADMIN_RANK_PUBLIC_ID, false, true);
        final var violations = this.validator.validate(admin);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        // A startup action has no caller whose rank could cap the new account, so no ceiling applies
        this.insertUser(admin, null);
        return true;
    }

    /**
     * Tells whether the admin account seeded by releases before 5.0.0 still accepts its published password.
     *
     * @return true if the seeded admin exists and its password is still {@code admin}
     */
    @Transactional
    public boolean hasSeededAdminPassword() {
        return this.findWithPublishedPassword(SEEDED_ADMIN_USERNAME).isPresent();
    }

    /**
     * Replaces the published password of the admin account seeded by releases before 5.0.0. It needs no permission
     * check because the replaced password is public; accounts with any other password are left alone.
     *
     * @param password
     *            the new password; must satisfy the regular password rules
     * @return true if the password was replaced, false if the seeded admin is gone or already has another password
     * @throws ValidationException
     *             if the password is invalid
     */
    @Transactional
    public boolean replaceSeededAdminPassword(final String password) {
        final var admin = this.findWithPublishedPassword(SEEDED_ADMIN_USERNAME);
        admin.ifPresent(user -> {
            UserInputRules.validatePassword(password);
            user.password = this.passwordHashingService.hashPassword(password);
        });
        return admin.isPresent();
    }

    /**
     * Deactivates the demo accounts seeded by releases before 5.0.0 that still accept their published passwords. An
     * admin can set new passwords and reactivate them.
     *
     * @return the usernames of the accounts deactivated by this call
     */
    @Transactional
    public List<String> deactivateSeededDemoAccounts() {
        final var deactivated = new ArrayList<String>();
        for (final String username : SEEDED_DEMO_USERNAMES) {
            this.findWithPublishedPassword(username).filter(user -> user.activated).ifPresent(user -> {
                user.activated = false;
                deactivated.add(username);
            });
        }
        return deactivated;
    }

    private Optional<UserEntity> findWithPublishedPassword(final String seededUsername) {
        return this.userRepository.findByUsernameOptional(seededUsername)
                .filter(user -> this.passwordHashingService.verifyPassword(seededUsername, user.password));
    }

    private UserViewDto insertUser(final UserDto userDto, @Nullable final UserRankEntity caller) {
        // Validate required fields for POST
        if (userDto.username == null || userDto.username.isBlank()) {
            throw new ValidationException("Username is required for creating a user");
        }
        final String password = userDto.password;
        if (password == null) {
            throw new ValidationException("Password is required");
        }
        UserInputRules.validatePassword(password);

        final String normalizedUsername = UserInputRules.normalizeUsername(userDto.username);
        this.requireUsernameFree(normalizedUsername, null);
        final String normalizedEmail = UserInputRules.normalizeEmail(userDto.email);
        this.requireEmailFree(normalizedEmail, null);

        final UserEntity user = new UserEntity();
        user.username = normalizedUsername;
        user.email = normalizedEmail;
        final boolean setsStatus = caller == null || caller.has(Permission.ADMIN_VIEW);
        user.banned = setsStatus && Boolean.TRUE.equals(userDto.banned);
        user.activated = setsStatus && Boolean.TRUE.equals(userDto.activated);
        user.activationKey = UUID.randomUUID().toString();

        // Hash password with bcrypt
        user.password = this.passwordHashingService.hashPassword(password);

        this.applyRankToUser(user, userDto.rankPublicId, caller == null ? null : caller.granted());
        // Ensure avatar emoji defaults are set so Hibernate doesn't insert NULL
        user.userAvatarEmoji = AppConstants.AVATAR_DEFAULT_USER;
        user.tutorAvatarEmoji = AppConstants.AVATAR_DEFAULT_TUTOR;

        this.userRepository.persist(user);
        return new UserViewDto(user);
    }

    /**
     * Refuses a username another user holds.
     * <p>
     * Accepted risk, here and in {@link #requireEmailFree}: two overlapping writes of the same username or email both
     * pass the check, and the second fails on the column's {@code UNIQUE} constraint as an unexpected failure. No catch
     * refuses it, as rank and group writes do, because {@code users} has two such columns ({@code username},
     * {@code email_blind_index}) and a refusal may go only by the constraint's kind. The race is rare and the
     * constraint keeps the data correct. Reopen it if it is reported.
     *
     * @param normalized
     *            the normalized username
     * @param current
     *            the username the user being changed holds, which needs no check; null for a new user
     */
    private void requireUsernameFree(final String normalized, @Nullable final String current) {
        if (!normalized.equals(current) && this.findByUsername(normalized).isPresent()) {
            throw new ValidationException("Username '" + normalized + "' is already taken");
        }
    }

    /**
     * Refuses an email address another user holds. The lookup goes through the blind index, which ignores letter case,
     * so a match that is the user being changed is not a conflict: changing only the case of one's own address is
     * allowed. Overlapping writes of the same address are an accepted risk (see {@link #requireUsernameFree}).
     *
     * @param normalized
     *            the normalized email address, or null if none is given, which needs no check
     * @param targetPublicId
     *            the public ID of the user being changed; null for a new user
     */
    private void requireEmailFree(@Nullable final String normalized, @Nullable final String targetPublicId) {
        if (normalized != null && this.userRepository.findByEmailOptional(normalized)
                .filter(holder -> !Objects.equals(holder.publicId, targetPublicId)).isPresent()) {
            throw new ValidationException("Email '" + normalized + "' is already in use");
        }
    }

    private UserEntity loadUser(final String publicId) {
        return this.userRepository.findByPublicId(publicId)
                .orElseThrow(() -> new ValidationException("User not found"));
    }

    /**
     * Completely replaces an existing user account (PUT semantics). Updates username, email, banned/activated status,
     * rank, and password if provided. Validates duplicate username/email (the user's own is not a conflict). A new
     * password is validated and hashed first, before the administrator lock, so an invalid one is refused before every
     * check this method makes under the lock, a missing permission and an ended session among them. Fields the caller's
     * rank does not entitle them to change are ignored and keep their stored value: {@code activated} and
     * {@code banned} without the admin view permission, the rank (so {@code rankPublicId} may then be absent) without
     * the user rank edit permission. A non-null {@code userDto.version} must equal the stored version, or the update is
     * refused as stale; the check runs after the target is loaded and the privilege ceiling is checked, before anything
     * is modified. Null skips the check.
     *
     * @param publicId
     *            the user public ID to update
     * @param userDto
     *            the new user data
     * @return the updated {@link UserViewDto}
     * @throws ValidationException
     *             if the username or the new password is invalid, the user or the new rank is not found, username/email
     *             is duplicate, required fields missing, the user's current or new rank grants a permission the
     *             caller's rank lacks, the change would leave no active Administrator, it sets the caller's own
     *             password, or the DTO's version is stale, or the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not edit users
     */
    @Transactional
    public UserViewDto updateUser(final String publicId, final @Valid UserDto userDto) {
        final String passwordHash = this.hashNewPassword(userDto.password);
        this.userRepository.lockAdministrators();
        this.permissionService.requireUserEdit();

        // Validate required fields for PUT
        if (userDto.username == null || userDto.username.isBlank()) {
            throw new ValidationException("Username is required for updating a user");
        }

        final UserEntity existingUser = this.loadUser(publicId);
        final UserRankEntity caller = this.requireWithinCaller(existingUser);
        existingUser.requireVersion(userDto.version);

        final String normalizedUsername = UserInputRules.normalizeUsername(userDto.username);
        this.requireUsernameFree(normalizedUsername, existingUser.username);
        final String normalizedEmail = UserInputRules.normalizeEmail(userDto.email);
        this.requireEmailFree(normalizedEmail, existingUser.publicId);

        final boolean wasAdministrator = UserRepository.isActiveAdministrator(existingUser);
        // Complete replacement (PUT semantics)
        existingUser.username = normalizedUsername;
        existingUser.email = normalizedEmail;
        if (caller.has(Permission.ADMIN_VIEW)) {
            existingUser.banned = Boolean.TRUE.equals(userDto.banned);
            existingUser.activated = Boolean.TRUE.equals(userDto.activated);
        }

        // Handle password and rank updates
        this.applyPasswordToUser(existingUser, passwordHash);
        if (caller.has(Permission.USER_RANK_EDIT)) {
            this.applyRankToUser(existingUser, userDto.rankPublicId, caller.granted());
        }
        return this.saveUpdatedUser(existingUser, wasAdministrator);
    }

    /**
     * Partially updates an existing user account (PATCH semantics). Only updates user properties that are explicitly
     * provided in the DTO; null values are ignored. Validates duplicate username/email (the user's own is not a
     * conflict). A new password is validated and hashed first, as in {@link #updateUser}. Fields the caller's rank does
     * not entitle them to change are ignored as well: {@code activated} and {@code banned} without the admin view
     * permission, {@code rankPublicId} without the user rank edit permission. A non-null {@code userDto.version} is
     * checked like a full update's; null skips the check.
     *
     * @param publicId
     *            the user public ID to update
     * @param userDto
     *            the partial user data with selected fields to update
     * @return the updated {@link UserViewDto}
     * @throws ValidationException
     *             if the username or the new password is invalid, the user or the new rank is not found, username/email
     *             is duplicate, the user's current or new rank grants a permission the caller's rank lacks, the change
     *             would leave no active Administrator, it sets the caller's own password, or the DTO's version is
     *             stale, or the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not edit users
     */
    @Transactional
    public UserViewDto patchUser(final String publicId, final @Valid UserDto userDto) {
        final String passwordHash = this.hashNewPassword(userDto.password);
        this.userRepository.lockAdministrators();
        this.permissionService.requireUserEdit();

        final UserEntity existingUser = this.loadUser(publicId);
        final UserRankEntity caller = this.requireWithinCaller(existingUser);
        existingUser.requireVersion(userDto.version);

        // Only a provided, non-blank username is changed
        final String normalizedUsername = UserInputRules.normalizeProvidedUsername(userDto.username);
        if (normalizedUsername != null) {
            this.requireUsernameFree(normalizedUsername, existingUser.username);
        }
        final String normalizedEmail = UserInputRules.normalizeEmail(userDto.email);
        this.requireEmailFree(normalizedEmail, existingUser.publicId);

        final boolean wasAdministrator = UserRepository.isActiveAdministrator(existingUser);
        // Partial update (PATCH semantics) - only update provided fields
        if (normalizedUsername != null) {
            existingUser.username = normalizedUsername;
        }
        if (userDto.email != null) {
            existingUser.email = normalizedEmail;
        }
        if (caller.has(Permission.ADMIN_VIEW)) {
            patchStatus(existingUser, userDto);
        }

        // Handle password and rank updates (PATCH: only if provided)
        this.applyPasswordToUser(existingUser, passwordHash);
        if (caller.has(Permission.USER_RANK_EDIT) && userDto.rankPublicId != null) {
            this.applyRankToUser(existingUser, userDto.rankPublicId, caller.granted());
        }
        return this.saveUpdatedUser(existingUser, wasAdministrator);
    }

    private static void patchStatus(final UserEntity user, final UserDto userDto) {
        if (userDto.banned != null) {
            user.banned = userDto.banned;
        }
        if (userDto.activated != null) {
            user.activated = userDto.activated;
        }
    }

    /**
     * Deletes a user account by public ID.
     *
     * @param publicId
     *            the user public ID to delete
     * @return {@code true} if deletion succeeded, {@code false} if user not found
     * @throws ValidationException
     *             if the user's rank grants a permission the caller's rank lacks, or the user is the last active
     *             Administrator, or the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not delete users
     */
    @Transactional
    public boolean deleteUser(final String publicId) {
        this.userRepository.lockAdministrators();
        this.permissionService.requireUserDelete();
        final var user = this.userRepository.findByPublicId(publicId).orElse(null);
        if (user == null) {
            return false;
        }
        this.requireWithinCaller(user);
        this.requireAdministratorRemains(user, UserRepository.isActiveAdministrator(user), false);
        final var deleted = this.userRepository.deleteByPublicId(publicId);
        this.fireAccountChanged(user);
        return deleted;
    }

    /**
     * Finishes an update: refuses it if it would leave no active Administrator, persists the user, and fires a
     * {@link UserAccountChangedEvent}, which evicts the authentication cache after the transaction commits.
     *
     * @param user
     *            the modified user
     * @param wasAdministrator
     *            whether the user was an active Administrator before the modification
     * @return the updated {@link UserViewDto}
     * @throws ValidationException
     *             if the user was the last active Administrator and no longer is
     */
    private UserViewDto saveUpdatedUser(final UserEntity user, final boolean wasAdministrator) {
        this.requireAdministratorRemains(user, wasAdministrator, UserRepository.isActiveAdministrator(user));
        this.userRepository.persist(user);
        // @Version advances at flush: flush so the returned DTO carries the new version
        this.userRepository.flush();
        this.fireAccountChanged(user);
        return new UserViewDto(user);
    }

    /**
     * Fires a {@link UserAccountChangedEvent} for the user; observers run after the transaction commits.
     */
    private void fireAccountChanged(final UserEntity user) {
        if (user.publicId != null) {
            this.accountChangedEvent.fire(new UserAccountChangedEvent(user.publicId));
        }
    }

    /**
     * Refuses a change that would leave no active Administrator (see {@link UserRepository#isActiveAdministrator}): one
     * that takes the status from a user while no other user holds it. The caller's transaction rolls back on the
     * exception, discarding changes already applied to the entity.
     *
     * @param user
     *            the user being changed or deleted
     * @param wasAdministrator
     *            whether the user was an active Administrator before the change
     * @param isAdministrator
     *            whether the user is one after it; false for a deletion
     * @throws ValidationException
     *             if the user was the last active Administrator and no longer is
     */
    private void requireAdministratorRemains(final UserEntity user, final boolean wasAdministrator,
            final boolean isAdministrator) {
        if (wasAdministrator && !isAdministrator && user.id != null
                && this.userRepository.countOtherActiveAdministrators(user.id) == 0) {
            throw new ValidationException(AppConstants.LAST_ADMINISTRATOR_MESSAGE);
        }
    }

    /**
     * Searches users whose username contains the query, or whose email address is the query when it contains {@code @},
     * case-insensitively. Returns all users if the query is null or blank.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @param query
     *            the raw search term: part of a username, or a whole email address
     * @return a list of matching {@link UserViewDto}s
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not view the administration
     */
    @Transactional
    public List<UserViewDto> searchUsers(@Nullable final SessionCredentials credentials, final String query) {
        this.permissionService.requireAdminView(credentials);
        if (query == null || query.isBlank()) {
            return this.userRepository.findAll().stream().map(UserViewDto::new).toList();
        }
        // The repository takes the RAW term: it routes "@"-containing terms to the blind-index email
        // lookup (which needs the unmodified plaintext) and escapes/wraps everything else itself.
        final List<UserEntity> users = this.userRepository.search(query.trim());
        return users.stream().map(UserViewDto::new).toList();
    }

    /**
     * Change user password after verifying current password. The caller's session is verified inside the transaction
     * (the user still exists, is active and the session's credential stamp is current), so a session revoked while a
     * page stayed open cannot change the password. The current-password check is throttled per session, apart from the
     * login throttles, so guessing it through a hijacked session is slowed down without locking the account out of the
     * login form.
     * 
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @param currentPassword
     *            The current password for verification
     * @param newPassword
     *            The new password to set
     * @return the account's new credential stamp, to hand to {@link AuthService#renewCredentialStamp}
     * @throws ValidationException
     *             if the session has ended, too many wrong guesses were made recently, the current password is wrong,
     *             or the new password is invalid
     */
    @Transactional
    public String changePassword(final SessionCredentials credentials, final String currentPassword,
            final String newPassword) {
        final UserEntity user = this.authService.requireSessionUser(credentials);
        // Validated before the current password is checked: otherwise the new password's rejection would confirm a
        // correct guess without changing anything.
        UserInputRules.validatePassword(newPassword);

        final var attempt = this.loginAttemptService.tryRecordPasswordChangeAttempt(credentials.throttleKey());
        if (attempt == PasswordChangeAttempt.LOCKED) {
            LOG.debugf("Refused a password change for user %s: too many wrong current passwords in this session",
                    LogUtil.safe(user.publicId));
            throw new ValidationException("Too many failed attempts. Try again later.");
        }

        // Verify current password
        if (user.password == null || !this.passwordHashingService.verifyPassword(currentPassword, user.password)) {
            if (attempt == PasswordChangeAttempt.LAST_GUESS) {
                LOG.warnf("Locked password changes in a session of user %s: too many wrong current passwords",
                        LogUtil.safe(user.publicId));
            }
            throw new ValidationException("Current password is incorrect");
        }
        this.loginAttemptService.clearPasswordChangeAttempts(credentials.throttleKey());

        // Hash new password with bcrypt
        final var hashedPassword = this.passwordHashingService.hashPassword(newPassword);
        user.password = hashedPassword;
        this.userRepository.persist(user);

        final var stamp = Objects.requireNonNull(AuthService.credentialStamp(hashedPassword));
        this.fireAccountChanged(user);
        return stamp;
    }

    /**
     * Update the calling user's appearance. The session is verified like in {@link #changePassword}. An appearance
     * change does not end any session, so no {@link UserAccountChangedEvent} is fired.
     * <p>
     * A null argument leaves that field as stored, so each control writes only the field it owns and cannot revert a
     * change made elsewhere.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @param design
     *            the design to store, or null to keep the stored one
     * @param colorMode
     *            the colour mode to store, or null to keep the stored one
     * @return the appearance the row now holds
     * @throws ValidationException
     *             if the session has ended
     */
    @Transactional
    public Appearance updateAppearance(final SessionCredentials credentials, @Nullable final Appearance.Design design,
            @Nullable final Appearance.ColorMode colorMode) {
        final UserEntity user = this.authService.requireSessionUser(credentials);
        if (design != null) {
            user.design = design;
        }
        if (colorMode != null) {
            user.colorMode = colorMode;
        }
        this.userRepository.persist(user);
        return new Appearance(user.design, user.colorMode);
    }

    /**
     * Update the calling user's avatar emojis. The session is verified like in {@link #changePassword}.
     * 
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @param userEmoji
     *            The emoji for the user
     * @param tutorEmoji
     *            The emoji for the AI tutor
     * @throws ValidationException
     *             if the session has ended or an emoji is invalid
     */
    @Transactional
    public void updateAvatars(@Nullable final SessionCredentials credentials, final String userEmoji,
            final String tutorEmoji) {
        final UserEntity user = this.authService.requireSessionUser(credentials);

        UserInputRules.requireAvatarEmojis(userEmoji, tutorEmoji);

        user.userAvatarEmoji = userEmoji;
        user.tutorAvatarEmoji = tutorEmoji;
        this.userRepository.persist(user);
    }

    /**
     * Get user settings (avatars only, no passwords).
     * 
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @return UserSettingsDto with avatar settings
     * @throws ValidationException
     *             if the session has ended
     */
    @Transactional
    public UserSettingsDto getSettings(@Nullable final SessionCredentials credentials) {
        final UserEntity user = this.authService.requireSessionUser(credentials);

        return new UserSettingsDto(
                user.userAvatarEmoji != null ? user.userAvatarEmoji : AppConstants.AVATAR_DEFAULT_USER,
                user.tutorAvatarEmoji != null ? user.tutorAvatarEmoji : AppConstants.AVATAR_DEFAULT_TUTOR);
    }

    /**
     * Validates and hashes a new password for the admin path. {@link #updateUser} and {@link #patchUser} call it before
     * {@link UserRepository#lockAdministrators()}, so that no other user or rank write waits behind a hash. Keep it the
     * first thing either method does: a database read before it would hold a pooled connection for the length of the
     * hash.
     * <p>
     * Accepted risk: it runs before every check made under the lock, so a password change refused there has still cost
     * one hash. Reaching it takes an open admin page, not the permission to edit users, since the admin views gate on
     * the privilege ceiling alone. Only the admin view permission opens such a page, but one left open keeps reaching
     * the hash after its session ended, a refusal logged only at DEBUG, or after its rank lost that permission. Nothing
     * limits the rate but the Vaadin session lock (one hash at a time per session), and an account may hold several
     * sessions. Sign-in already costs anyone, without an account, up to one password check per attempt
     * ({@code AGENTS.md}, "Total sign-in load"). Reopen it (check the permission in a short transaction of its own
     * before the hash, as {@code AiConfigService} checks before it validates) if CPU load from the admin pages is
     * reported, if these writes become reachable by an account that never held the admin view permission, or if sign-in
     * gets a bound on concurrent password checks, which this path would then be outside.
     *
     * @param password
     *            the new password; null or blank means none was given
     * @return the hash, or null when no password was given
     * @throws ValidationException
     *             if the password is invalid
     */
    @Nullable
    private String hashNewPassword(@Nullable final String password) {
        if (password == null || password.isBlank()) {
            return null;
        }
        UserInputRules.validatePassword(password);
        return this.passwordHashingService.hashPassword(password);
    }

    /**
     * Applies a new password's hash to a user if one was given. The caller's own password is refused: only
     * {@link #changePassword} changes it, after checking the current one with a per-session attempt limit, so a
     * hijacked session can't reset its own account's password through the admin path.
     *
     * @param user
     *            the user to update
     * @param passwordHash
     *            the hash from {@link #hashNewPassword}; null leaves the password unchanged
     * @throws ValidationException
     *             if a hash is given and the user is the caller
     */
    private void applyPasswordToUser(final UserEntity user, @Nullable final String passwordHash) {
        if (passwordHash != null) {
            if (Objects.equals(user.id, this.authService.getUserId())) {
                throw new ValidationException(AppConstants.OWN_PASSWORD_MESSAGE);
            }
            user.password = passwordHash;
        }
    }

    /**
     * Applies a rank to a user by public ID. There is deliberately no default rank: the old fallback was row 1, the
     * Admin rank, so a caller that omitted the rank, or sent one deleted in the meantime, created an admin.
     *
     * @param user
     *            the user to update
     * @param rankPublicId
     *            the rank public ID
     * @param ceiling
     *            the caller's permissions, which the rank may not exceed; null only for a startup action, which has no
     *            caller
     * @throws ValidationException
     *             if {@code rankPublicId} is null, no rank has it, or the rank grants a permission the caller lacks
     */
    private void applyRankToUser(final UserEntity user, @Nullable final String rankPublicId,
            @Nullable final Set<Permission> ceiling) {
        if (rankPublicId == null) {
            throw new ValidationException("Rank is required");
        }
        final UserRankEntity rank = this.userRankRepository.findByPublicId(rankPublicId)
                .orElseThrow(() -> new ValidationException("Rank with public ID " + rankPublicId + " not found"));
        if (ceiling != null) {
            UserRankService.requireWithin(rank, ceiling);
        }
        user.rank = rank;
    }

    /**
     * Refuses to act on a user whose current rank grants a permission the caller's rank lacks. A user's own rank never
     * exceeds itself, so this never blocks changes to one's own account.
     *
     * @param user
     *            the user about to be changed or deleted
     * @return the caller's rank facts, for checking a newly assigned rank and gating fields
     * @throws ValidationException
     *             if the user's rank grants a permission the caller's rank lacks
     */
    private UserRankEntity requireWithinCaller(final UserEntity user) {
        final UserRankEntity caller = this.userRankService.requireCallerRank();
        UserRankService.requireWithin(user.rank, caller.granted());
        return caller;
    }
}
