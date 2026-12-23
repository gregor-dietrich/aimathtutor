package de.vptr.aimathtutor.service.security;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.annotation.Nullable;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.event.TransactionPhase;
import jakarta.inject.Inject;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;
import jakarta.validation.ValidationException;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServletRequest;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.shared.communication.PushMode;

import de.vptr.aimathtutor.dto.Appearance;
import de.vptr.aimathtutor.dto.AuthResultDto;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.event.UserAccountChangedEvent;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.ClientIpUtil;
import de.vptr.aimathtutor.util.LogUtil;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.narayana.jta.QuarkusTransactionException;

/**
 * Authentication helper service offering login/logout and current user info.
 */
@ApplicationScoped
public class AuthService {
    private static final Logger LOG = Logger.getLogger(AuthService.class);

    @Inject
    PasswordHashingService passwordHashingService;

    @Inject
    UserRepository userRepository;

    @Inject
    LoginThrottle loginThrottle;

    @ConfigProperty(name = "app.security.trusted-proxy-ips", defaultValue = "127.0.0.1,::1")
    @Nullable
    String trustedProxyIpsConfig;

    private Set<InetAddress> trustedProxyIps;

    private ForwarderWarnings forwarderWarnings;

    @PostConstruct
    void init() {
        final var config = Objects.requireNonNullElseGet(this.trustedProxyIpsConfig, () -> String.join(",",
                AppConstants.BLOCKED_HOST_LOOPBACK_IPV4, AppConstants.BLOCKED_HOST_LOOPBACK_IPV6));
        final Set<InetAddress> trusted = new HashSet<>();
        for (final var entry : config.split(",", -1)) {
            if (entry.isBlank()) {
                continue;
            }
            final var address = ClientIpUtil.parseLiteral(entry);
            if (address == null) {
                LOG.warnf("Ignoring app.security.trusted-proxy-ips entry that is not an IP address: %s",
                        LogUtil.safe(entry.trim()));
            } else {
                trusted.add(address);
            }
        }
        this.trustedProxyIps = Set.copyOf(trusted);
        this.forwarderWarnings = new ForwarderWarnings(this.trustedProxyIps);
    }

    private static final String USER_PUBLIC_ID_KEY = AppConstants.SESSION_KEY_USER_PUBLIC_ID;
    private static final String CREDENTIAL_STAMP_KEY = AppConstants.SESSION_KEY_CREDENTIAL_STAMP;
    private static final String SESSION_TOKEN_KEY = "authenticated.sessionToken";
    private static final String AUTHENTICATED_KEY = "authenticated.status";
    private static final String LAST_DB_CHECK_KEY = "authenticated.lastDbCheck";
    private static final String APPEARANCE_KEY = "authenticated.appearance";

    // Pre-computed bcrypt hash used for constant-time dummy verification on early-exit
    // authentication paths (user not found, banned, not activated). Prevents username
    // enumeration via timing side-channel by ensuring every sign-in that reaches the user
    // lookup pays approximately one bcrypt cost regardless of whether the user exists.
    private static final String DUMMY_BCRYPT_HASH = "$2a$10$EixZaYVK1fsbw1ZfbX3OXePaWxn96p36zLdGaohNuXiUeKMTfXrvy";

    /** The length of the {@code users.username} column: no stored username is longer. */
    private static final int USERNAME_COLUMN_LENGTH = 255;

    /**
     * How long an {@link #isAuthenticated()} result may be served from the session without re-validating against the
     * database. Keeps {@code beforeEnter} navigation checks off the DB while still picking up bans/deactivations within
     * a short window.
     */
    private static final long AUTH_CACHE_TTL_MILLIS = 30_000L;

    /**
     * Global eviction map to handle immediate revocation (bans/deactivations) across all sessions for a specific user.
     * Maps user public ID to the timestamp of the most recent eviction request.
     */
    private final Map<String, Long> globalEvictionTimestamps = new ConcurrentHashMap<>();

    /**
     * Evicts the authentication cache for the specified user. This forces the next {@link #isAuthenticated()} call for
     * this user (in any session) to re-validate against the database, regardless of the TTL.
     *
     * @param publicId
     *            the public ID of the user to evict
     */
    public void evictCache(final String publicId) {
        if (publicId != null) {
            final long now = System.currentTimeMillis();
            this.globalEvictionTimestamps.entrySet().removeIf(e -> e.getValue() < now - AUTH_CACHE_TTL_MILLIS);
            this.globalEvictionTimestamps.put(publicId, now);
        }
    }

    /**
     * Computes the credential stamp of a stored password hash: the Base64 of its SHA-256 digest. The stamp changes
     * exactly when the password changes (bcrypt salts every hash, so even re-setting the same password yields a new
     * one), so a session holding an older stamp is revoked. The hash itself never goes into the session.
     *
     * @param passwordHash
     *            the stored bcrypt hash, or null
     * @return the credential stamp, or null if there is no hash
     */
    @Nullable
    public static String credentialStamp(@Nullable final String passwordHash) {
        if (passwordHash == null) {
            return null;
        }
        try {
            final var digest =
                    MessageDigest.getInstance("SHA-256").digest(passwordHash.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(digest);
        } catch (final NoSuchAlgorithmException e) {
            // SHA-256 is mandatory in every Java platform implementation.
            throw new IllegalStateException(e);
        }
    }

    /**
     * Tells whether a credential stamp is the current one of the user, comparing in constant time.
     *
     * @param user
     *            the user
     * @param stamp
     *            the stamp a session holds, or null
     * @return true if the stamp equals the stamp of the user's current password hash; false if either is null
     */
    public static boolean holdsStamp(final UserEntity user, @Nullable final String stamp) {
        final var current = credentialStamp(user.password);
        return current != null && stamp != null && MessageDigest.isEqual(current.getBytes(StandardCharsets.UTF_8),
                stamp.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Reacts to a committed change of a user account: evicts the cached authentication state of the account in every
     * session. It never re-stamps a session: only {@code UserService.changePassword} changes one's own password, and
     * its caller renews the stamp through {@link #renewCredentialStamp}. It runs after the transaction commits: an
     * eviction recorded before the commit lets a concurrent {@link #isAuthenticated()} read the old state and cache it
     * again for up to the TTL, and a rolled-back change must evict nothing.
     *
     * @param event
     *            the committed account change
     */
    void onUserAccountChanged(@Observes(during = TransactionPhase.AFTER_SUCCESS) final UserAccountChangedEvent event) {
        this.evictCache(event.publicId());
    }

    /**
     * Gives a session the new credential stamp after its own self-service password change, the only path that renews a
     * stamp; {@link #onUserAccountChanged} only evicts. The change runs off the UI thread. Called on that thread after
     * {@code UserService.changePassword}: the database check runs there, and only the attribute write takes the session
     * lock, so the UI never waits on the database. This is safe because it only installs a stamp equal to the account's
     * current one, which cannot be derived without the stored hash, and the check refuses a stamp that a concurrent
     * change has already replaced; otherwise nothing happens. A change racing the write leaves a stale stamp, which
     * fails closed.
     *
     * @param session
     *            the session that made the change, captured on the UI thread
     * @param userPublicId
     *            the public ID of the account the session belonged to when it made the change
     * @param credentialStamp
     *            the stamp returned by {@code UserService.changePassword}
     */
    @Transactional
    public void renewCredentialStamp(final VaadinSession session, final String userPublicId,
            final String credentialStamp) {
        if (this.userRepository.findByPublicId(userPublicId).filter(user -> holdsStamp(user, credentialStamp))
                .isEmpty()) {
            return;
        }
        session.lock();
        try {
            // The session may have signed out or into another account meanwhile
            if (userPublicId.equals(session.getAttribute(USER_PUBLIC_ID_KEY))) {
                session.setAttribute(CREDENTIAL_STAMP_KEY, credentialStamp);
            }
        } finally {
            session.unlock();
        }
    }

    /**
     * Returns the signed-in user's appearance as stored in the current session, without touching the database.
     *
     * @return the appearance, or null if there is no session or nobody is signed in
     */
    @Nullable
    public Appearance sessionAppearance() {
        final var session = VaadinSession.getCurrent();
        return session != null && session.getAttribute(APPEARANCE_KEY) instanceof final Appearance appearance
                ? appearance : null;
    }

    /**
     * Stores a freshly saved appearance in the session that saved it, so the next page of that session needs no
     * database read. Writes only if the session still belongs to the account, as it may have signed out or into another
     * one meanwhile.
     *
     * @param session
     *            the session that made the change, captured on the UI thread
     * @param userPublicId
     *            the public ID of the account the session belonged to when it made the change
     * @param appearance
     *            the saved appearance
     */
    public void rememberAppearance(final VaadinSession session, final String userPublicId,
            final Appearance appearance) {
        session.lock();
        try {
            if (userPublicId.equals(session.getAttribute(USER_PUBLIC_ID_KEY))) {
                session.setAttribute(APPEARANCE_KEY, appearance);
            }
        } finally {
            session.unlock();
        }
    }

    /**
     * Authenticates a user with the provided credentials. Validates username and password, checks user activation and
     * ban status, and stores authentication information in the session. The user lookup runs in a short transaction of
     * its own, and the password check and the throttle commit run after it, so a sign-in holds a database connection
     * only for the lookup, not for the password check. Call it outside a transaction: inside one, the lookup joins it,
     * and the password check holds that transaction's connection.
     *
     * @param username
     *            the username to authenticate
     * @param password
     *            the plaintext password to verify
     * @return an {@link AuthResultDto} indicating success or the reason for failure
     */
    public AuthResultDto authenticate(final String username, final String password) {
        LOG.trace("Starting authentication");

        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            LOG.trace("Username or password is empty");
            return AuthResultDto.invalidInput();
        }

        final String usernameKey = username.toLowerCase(Locale.ROOT).trim();
        // No account has a longer username or one holding U+0000 (PostgreSQL text cannot store it), so either is
        // refused before the throttle, whose keys would keep every character of it, and before a lookup that would
        // fail as a database error
        if (noAccountCanHave(usernameKey)) {
            LOG.trace("Username is longer than any stored one or holds U+0000");
            return AuthResultDto.invalidCredentials();
        }

        final String clientKey = ClientIpUtil.loginClientKey(this.extractClientIp());
        final String usernameIpKey = usernameKey + ":" + Objects.requireNonNullElse(clientKey, "unknown");

        final var throttled = this.loginThrottle.check(usernameKey, usernameIpKey, clientKey);
        if (throttled != null) {
            return throttled;
        }

        final UserEntity user;
        try {
            // Find user by normalized username in a short transaction: the connection goes back to the pool before
            // the password check
            user = QuarkusTransaction.joiningExisting().call(() -> this.userRepository.findByUsername(usernameKey));
        } catch (final PersistenceException | QuarkusTransactionException e) {
            // QuarkusTransactionException: the transaction could not begin or commit
            LOG.errorf(e, "Database error during authentication");
            return AuthResultDto.backendUnavailable();
        }

        final var rejection = this.rejectIneligibleUser(user, password, usernameKey, usernameIpKey, clientKey);
        if (rejection != null) {
            return rejection;
        }
        // No rejection means the user exists
        Objects.requireNonNull(user);

        return this.signIn(user, password, usernameKey, usernameIpKey, clientKey);
    }

    /** Whether no account can have this username key: it is longer than the column or holds U+0000. */
    private static boolean noAccountCanHave(final String usernameKey) {
        return usernameKey.length() > USERNAME_COLUMN_LENGTH || usernameKey.chars().anyMatch(c -> c == 0);
    }

    /**
     * Checks the password and commits the outcome to the throttle. The sign-in is completed only for a right password
     * whose success the throttle did not withhold.
     *
     * @return the sign-in's result: a refusal for a wrong password or a withheld outcome, otherwise the result of
     *         {@code completeLogin}
     */
    private AuthResultDto signIn(final UserEntity user, final String password, final String usernameKey,
            final String usernameIpKey, @Nullable final String clientKey) {
        if (!this.passwordHashingService.verifyPassword(password, user.password)) {
            return this.loginThrottle.commitFailure(usernameKey, usernameIpKey, clientKey);
        }
        final var withheld = this.loginThrottle.commitSuccess(usernameKey, usernameIpKey, clientKey);
        return withheld != null ? withheld : this.completeLogin(user);
    }

    /**
     * Refuses a sign-in for an unknown, banned or deactivated user. Their real password is never checked; a dummy
     * bcrypt check evens out the timing instead.
     *
     * @return the refusal, or null if the user may sign in
     */
    @Nullable
    private AuthResultDto rejectIneligibleUser(@Nullable final UserEntity user, final String password,
            final String usernameKey, final String usernameIpKey, @Nullable final String clientKey) {
        if (user == null) {
            LOG.trace("Authentication failed - user not found");
        } else if (user.banned) {
            LOG.trace("Authentication failed - user is banned");
        } else if (!user.activated) {
            LOG.trace("Authentication failed - user is not activated");
        } else {
            return null;
        }
        // Dummy bcrypt call to normalise timing and prevent username enumeration
        this.passwordHashingService.verifyPassword(password, DUMMY_BCRYPT_HASH);
        return this.loginThrottle.commitFailure(usernameKey, usernameIpKey, clientKey);
    }

    private AuthResultDto completeLogin(final UserEntity user) {
        try {
            final var session = VaadinSession.getCurrent();
            renewSession(session);
            if (session != null) {
                session.setAttribute(USER_PUBLIC_ID_KEY, user.publicId);
                session.setAttribute(CREDENTIAL_STAMP_KEY, credentialStamp(user.password));
                session.setAttribute(SESSION_TOKEN_KEY, UUID.randomUUID().toString());
                session.setAttribute(AUTHENTICATED_KEY, true);
                // No database check time: the lookup ran before the password check, so a ban committed meanwhile
                // must not be cached past it. The first navigation reads the user again.
                session.setAttribute(LAST_DB_CHECK_KEY, null);
                session.setAttribute(APPEARANCE_KEY, new Appearance(user.design, user.colorMode));
            }
        } catch (final RuntimeException e) {
            LOG.errorf(e, "Failed to complete login: %s", LogUtil.safe(e.getMessage()));
            return AuthResultDto.backendUnavailable();
        }

        LOG.trace("User authenticated successfully");
        return AuthResultDto.success();
    }

    @Nullable
    private String extractClientIp() {
        final VaadinRequest request = VaadinRequest.getCurrent();
        if (request == null) {
            return null;
        }
        final var headers = request.getHeaders("X-Forwarded-For");
        final List<String> forwardedFor = headers != null ? Collections.list(headers) : List.of();
        this.forwarderWarnings.warnIfUntrusted(request.getRemoteAddr(), forwardedFor);
        return ClientIpUtil.resolveClientIp(request.getRemoteAddr(), forwardedFor, this.trustedProxyIps);
    }

    private static void clearAuthAttributes(final VaadinSession session) {
        session.setAttribute(USER_PUBLIC_ID_KEY, null);
        session.setAttribute(CREDENTIAL_STAMP_KEY, null);
        session.setAttribute(SESSION_TOKEN_KEY, null);
        session.setAttribute(AUTHENTICATED_KEY, false);
        session.setAttribute(LAST_DB_CHECK_KEY, null);
        session.setAttribute(APPEARANCE_KEY, null);
    }

    /**
     * Replaces the servlet session, which defeats session fixation, and closes the session's other pages. Replacing it
     * ends the old session, so a request opened under the old ID and still waiting on the session lock cannot carry on
     * into the signed-in (or signed-out) session. {@code changeSessionId()} only renames the session and leaves that
     * request in it (measured: a concurrent request then reads the signed-in page). Push is switched off on the current
     * page first, because ending the session would otherwise let a dropped push connection block the server for about a
     * minute.
     *
     * <p>
     * {@code VaadinService.reinitializeSession} is deprecated for removal and used deliberately, because
     * {@code changeSessionId()} does not end the old session. Once Vaadin removes the method, whatever replaces it must
     * still end the old servlet session (see the "Session at sign-in" rule in {@code AGENTS.md}).
     */
    @SuppressWarnings("removal")
    private static void renewSession(@Nullable final VaadinSession session) {
        final var request = VaadinServletRequest.getCurrent();
        final var current = UI.getCurrent();
        if (current != null) {
            current.getPushConfiguration().setPushMode(PushMode.DISABLED);
        }
        if (request != null) {
            VaadinService.reinitializeSession(request);
        }
        if (session != null) {
            for (final var ui : List.copyOf(session.getUIs())) {
                if (!ui.equals(current)) {
                    ui.close();
                }
            }
        }
    }

    /**
     * Clears the session's sign-in attributes, replaces the servlet session and closes the session's other pages.
     */
    public void logout() {
        LOG.trace("Logging out user");

        final var session = VaadinSession.getCurrent();
        if (session == null) {
            return;
        }
        clearAuthAttributes(session);

        // A leaked pre-logout ID cannot be reused at a later sign-in from this browser.
        renewSession(session);

        LOG.trace("User logged out");
    }

    /**
     * Checks if the current user is authenticated.
     *
     * @return true if the user has an active authenticated session, false otherwise
     */
    public boolean isAuthenticated() {
        final var session = VaadinSession.getCurrent();
        if (session == null) {
            return false;
        }

        final var authenticated = (Boolean) session.getAttribute(AUTHENTICATED_KEY);
        if (authenticated == null || !authenticated) {
            return false;
        }

        // Verify the user still exists and is active to prevent stale session bypass
        final var publicId = (String) session.getAttribute(USER_PUBLIC_ID_KEY);
        if (publicId == null || publicId.isBlank()) {
            return false;
        }

        // Skip the DB lookup when we re-validated within the cache window.
        // Vaadin navigation calls beforeEnter on every route change, and the
        // user lookup otherwise dominates page-to-page latency.
        final var lastCheck = (Long) session.getAttribute(LAST_DB_CHECK_KEY);
        final long now = System.currentTimeMillis();
        this.globalEvictionTimestamps.entrySet().removeIf(e -> e.getValue() < now - AUTH_CACHE_TTL_MILLIS);
        final var globalEviction = this.globalEvictionTimestamps.get(publicId);

        if (isWithinCacheWindow(lastCheck, now, globalEviction)) {
            return true;
        }

        final var user = this.getCurrentUserEntity();
        final var result = user != null && user.isActive();
        // Store the time taken before the read: a read that began before a commit must not outlive an eviction
        // recorded after that commit.
        if (result) {
            session.setAttribute(LAST_DB_CHECK_KEY, now);
        } else {
            // A revoked session stays revoked: a later unban or re-activation must not revive it.
            clearAuthAttributes(session);
        }
        LOG.tracef("Checking authentication status (DB hit): %s", result);
        return result;
    }

    /**
     * Tells whether a session's last database check is recent enough to skip another, and no eviction came after it.
     */
    private static boolean isWithinCacheWindow(@Nullable final Long lastCheck, final long now,
            @Nullable final Long globalEviction) {
        return lastCheck != null && (now - lastCheck < AUTH_CACHE_TTL_MILLIS)
                && (globalEviction == null || lastCheck > globalEviction);
    }

    /**
     * Captures the credentials of the current session for work that runs off the UI thread, or for telling which
     * account the session belongs to without a database access. Reads the session only; a receiver that acts on them
     * verifies them in its own transaction.
     *
     * @return the session's credentials, or null if there is no session or it is not signed in
     */
    @Nullable
    public SessionCredentials currentSessionCredentials() {
        final var session = VaadinSession.getCurrent();
        if (session != null && session.getAttribute(USER_PUBLIC_ID_KEY) instanceof final String publicId
                && session.getAttribute(CREDENTIAL_STAMP_KEY) instanceof final String stamp
                && session.getAttribute(SESSION_TOKEN_KEY) instanceof final String token) {
            return new SessionCredentials(publicId, stamp, token);
        }
        return null;
    }

    /**
     * Retrieves the username of the currently authenticated user. Resolved from the database on every call, so a rename
     * shows up immediately.
     *
     * @return the current username of the user, or null if not authenticated
     */
    @Nullable
    public String getUsername() {
        return Optional.ofNullable(this.getCurrentUserEntity()).map(user -> user.username).orElse(null);
    }

    /**
     * Retrieves the user ID of the currently authenticated user.
     *
     * @return the ID of the current user, or null if not authenticated or user not found
     */
    @Nullable
    public Long getUserId() {
        return Optional.ofNullable(this.getCurrentUserEntity()).map(user -> user.id).orElse(null);
    }

    /**
     * Resolves the session's user: the single resolver every other lookup goes through. The user is looked up by the
     * public ID in the session and only returned if the credential stamp of their current password hash equals the
     * session's stamp, so a session that predates a password change resolves to no one. It does not check activation or
     * ban status; callers do.
     *
     * @return the current {@link UserEntity}, or null if there is no session, the user no longer exists, or the
     *         session's credentials are revoked
     */
    @Nullable
    public UserEntity getCurrentUserEntity() {
        // VaadinSession.getCurrent() can return null outside UI request context.
        final var session = VaadinSession.getCurrent();
        if (session == null) {
            return null;
        }
        final var publicId = (String) session.getAttribute(USER_PUBLIC_ID_KEY);
        if (publicId == null) {
            return null;
        }
        final var stamp = (String) session.getAttribute(CREDENTIAL_STAMP_KEY);
        return this.userRepository.findByPublicId(publicId).filter(user -> holdsStamp(user, stamp)).orElse(null);
    }

    /**
     * Resolves the session's user for an action on the UI thread, refusing a session that has ended. Reads the Vaadin
     * session, so it must not be called off the UI thread; work on another thread takes
     * {@link #currentSessionCredentials()} on the UI thread and passes them to
     * {@link #requireSessionUser(SessionCredentials)}.
     *
     * @return the current, activated and not banned {@link UserEntity}
     * @throws ValidationException
     *             if there is no session, its credentials are revoked, or the account is deactivated or banned
     */
    public UserEntity requireCurrentUser() {
        return requireActive(this.getCurrentUserEntity());
    }

    /**
     * Verifies captured session credentials against the database and returns their user. Any thread; it reads through
     * the repository in the caller's transaction, which it requires.
     *
     * @param credentials
     *            the credentials captured by {@link #currentSessionCredentials()}, or null
     * @return the activated and not banned {@link UserEntity} the credentials belong to
     * @throws ValidationException
     *             if the credentials are null, the user is unknown, the credential stamp is stale, or the account is
     *             deactivated or banned
     */
    @Transactional(TxType.MANDATORY)
    public UserEntity requireSessionUser(@Nullable final SessionCredentials credentials) {
        if (credentials == null) {
            throw new ValidationException(AppConstants.SESSION_ENDED_MESSAGE);
        }
        return requireActive(this.userRepository.findByPublicId(credentials.userPublicId())
                .filter(user -> holdsStamp(user, credentials.credentialStamp())).orElse(null));
    }

    private static UserEntity requireActive(@Nullable final UserEntity user) {
        if (user == null || !user.isActive()) {
            throw new ValidationException(AppConstants.SESSION_ENDED_MESSAGE);
        }
        return user;
    }
}
