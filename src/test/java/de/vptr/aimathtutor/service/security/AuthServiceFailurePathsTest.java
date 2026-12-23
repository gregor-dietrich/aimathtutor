package de.vptr.aimathtutor.service.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import jakarta.inject.Inject;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServletRequest;
import com.vaadin.flow.server.VaadinSession;

import de.vptr.aimathtutor.dto.AuthResultDto;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.ClientIpUtil;
import de.vptr.aimathtutor.util.TestLogCapture;
import de.vptr.aimathtutor.util.UlidUtil;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;

/** Tests of the sign-in paths that refuse or fail, of the auth cache window, and of where the password check runs. */
@QuarkusTest
class AuthServiceFailurePathsTest {

    @Inject
    private AuthService authService;

    @Inject
    private UserRepository userRepository;

    @InjectSpy
    private LoginAttemptService loginAttemptService;

    @InjectSpy
    private PasswordHashingService passwordHashingService;

    private static final String PASSWORD = "P@ssw0rd1";
    private static final String UNAVAILABLE = "Authentication service temporarily unavailable. Please try again later.";

    /** The kinds of user that must never get a real password check. */
    enum Ineligible {
        UNKNOWN, BANNED, NOT_ACTIVATED
    }

    /** Persists an active user with a unique username and the {@link #PASSWORD}. */
    private UserEntity persistUser() {
        final var user = new UserEntity();
        user.username = "failpath_" + UUID.randomUUID();
        user.password = this.passwordHashingService.hashPassword(PASSWORD);
        user.rank = Objects.requireNonNull(this.userRepository.findByUsername("student1")).rank;
        user.publicId = UlidUtil.generate();
        user.activated = true;
        this.userRepository.persist(user);
        return user;
    }

    @ParameterizedTest
    @EnumSource(Ineligible.class)
    @DisplayName("an unknown, banned or not activated user gets a dummy hash check and a recorded failure")
    @TestTransaction
    void ineligibleUserGetsDummyCheckAndFailureRecord(final Ineligible kind) {
        final var user = this.persistUser();
        final var storedHash = user.password;
        user.banned = kind == Ineligible.BANNED;
        user.activated = kind != Ineligible.NOT_ACTIVATED;
        final var username =
                kind == Ineligible.UNKNOWN ? "unknown_" + UUID.randomUUID() : Objects.requireNonNull(user.username);
        final var client = AuthServiceLoginThrottleTest.randomDocumentationIpv6();
        final var clientKey = Objects.requireNonNull(ClientIpUtil.loginClientKey(client));

        final var result = AuthServiceLoginThrottleTest.authenticateFrom(this.authService, mock(VaadinSession.class),
                username, PASSWORD, client);

        assertEquals("Invalid username or password", result.getMessage());
        final var hash = ArgumentCaptor.forClass(String.class);
        verify(this.passwordHashingService, times(1)).verifyPassword(eq(PASSWORD), hash.capture());
        assertNotEquals(storedHash, hash.getValue(), "the stored hash is never checked, only the dummy one");
        assertTrue(hash.getValue().startsWith("$2"), "the dummy is a bcrypt hash");
        verify(this.loginAttemptService).recordFailedAccountAttempt(username);
        verify(this.loginAttemptService).recordFailedAttempt(username + ":" + clientKey);
        verify(this.loginAttemptService).recordFailedAttempt(clientKey);
    }

    @Test
    @DisplayName("a failure that locks the account logs a warning naming no account")
    void accountLockWarnsWithoutTheUsername() {
        final var username = "locked_" + UUID.randomUUID();
        doReturn(600L).when(this.loginAttemptService).recordFailedAccountAttempt(username);

        final var warnings =
                TestLogCapture.warnings(LoginThrottle.class, () -> assertNotEquals(AuthResultDto.Status.SUCCESS,
                        this.authService.authenticate(username, PASSWORD).getStatus()));

        assertEquals(List.of("Sign-ins to one account are locked for 600s after repeated failures"), warnings);
    }

    @Test
    @DisplayName("a failure that locks the client again logs a warning with the new lock's length")
    void clientRelockWarnsWithItsLength() {
        final var client = AuthServiceLoginThrottleTest.randomDocumentationIpv6();
        final var clientKey = Objects.requireNonNull(ClientIpUtil.loginClientKey(client));
        doReturn(60L).when(this.loginAttemptService).recordFailedAttempt(clientKey);

        final var warnings = TestLogCapture.warnings(LoginThrottle.class,
                () -> AuthServiceLoginThrottleTest.authenticateFrom(this.authService, mock(VaadinSession.class),
                        "relock_" + UUID.randomUUID(), PASSWORD, client));

        assertEquals(List.of("Sign-ins from client " + clientKey + " are locked for 60s after repeated failures"),
                warnings);
    }

    @Test
    @DisplayName("a locked account refuses a sign-in as throttled, without a password check")
    void lockedAccountRefusesWithoutPasswordCheck() {
        final var username = "locked_" + UUID.randomUUID();
        doReturn(true).when(this.loginAttemptService).isAccountLockedOut(username);

        final var logged = TestLogCapture.infoOrAbove(LoginThrottle.class, () -> {
            final var result = this.authService.authenticate(username, PASSWORD);
            assertEquals(AuthResultDto.Status.THROTTLED, result.getStatus());
            assertEquals("Too many failed attempts. Try again later.", result.getMessage());
        });
        assertEquals(List.of(), logged, "a refusal by the account bucket logs nothing above DEBUG");
        verify(this.passwordHashingService, never()).verifyPassword(anyString(), anyString());
    }

    /**
     * Signs in as a stored user whose account bucket is unlocked at {@code check} and locked at the commit, the order
     * an overlapping sign-in can see, and asserts that the outcome is withheld and nothing is recorded.
     */
    private void assertOutcomeWithheldWhenAccountLocksDuringPasswordCheck(final String password) {
        final var user = this.persistUser();
        this.assertOutcomeWithheld(Objects.requireNonNull(user.username), password);
    }

    /**
     * Signs in as {@code username} with an account bucket that is unlocked at {@code check} and locked at the commit,
     * and asserts the outcome is withheld after one password check and nothing is recorded.
     */
    private void assertOutcomeWithheld(final String username, final String password) {
        doReturn(false).doReturn(true).when(this.loginAttemptService)
                .isAccountLockedOut(username.toLowerCase(Locale.ROOT));
        final var session = mock(VaadinSession.class);

        final var result = AuthServiceLoginThrottleTest.authenticateFrom(this.authService, session, username, password,
                AuthServiceLoginThrottleTest.randomDocumentationIpv6());

        assertEquals(AuthResultDto.Status.THROTTLED, result.getStatus());
        assertEquals("Too many failed attempts. Try again later.", result.getMessage());
        verify(this.passwordHashingService, times(1)).verifyPassword(eq(password), anyString());
        verify(this.loginAttemptService, never()).recordFailedAccountAttempt(anyString());
        verify(this.loginAttemptService, never()).recordFailedAttempt(anyString());
        verify(this.loginAttemptService, never()).recordSuccessfulAccountLogin(anyString());
        verify(this.loginAttemptService, never()).recordSuccessfulLogin(anyString(), any());
        verify(session, never()).setAttribute(AuthServiceTest.AUTHENTICATED_KEY, true);
        verify(session, never()).setAttribute(eq(AppConstants.SESSION_KEY_USER_PUBLIC_ID), any());
    }

    @ParameterizedTest
    @EnumSource(Ineligible.class)
    @DisplayName("an unknown, banned or not activated user whose account locked during the dummy check is refused")
    @TestTransaction
    void ineligibleUserWithheldWhenAccountLocksDuringCheck(final Ineligible kind) {
        final var user = this.persistUser();
        user.banned = kind == Ineligible.BANNED;
        user.activated = kind != Ineligible.NOT_ACTIVATED;
        final var username =
                kind == Ineligible.UNKNOWN ? "unknown_" + UUID.randomUUID() : Objects.requireNonNull(user.username);

        this.assertOutcomeWithheld(username, PASSWORD);
    }

    @Test
    @DisplayName("a username longer than its column is refused before the throttle, which keeps nothing of it")
    void overLongUsernameRefusedBeforeTheThrottle() {
        this.assertRefusedBeforeTheThrottle("u".repeat(256));
    }

    @Test
    @DisplayName("a username holding U+0000 is refused as invalid credentials before the throttle, logging below INFO")
    void usernameWithNulRefusedBeforeTheThrottle() {
        this.assertRefusedBeforeTheThrottle("a\0b");
    }

    private void assertRefusedBeforeTheThrottle(final String username) {
        final var results = new ArrayList<AuthResultDto>();
        final var lines =
                TestLogCapture.infoOrAbove(AuthService.class,
                        () -> results.add(AuthServiceLoginThrottleTest.authenticateFrom(this.authService,
                                mock(VaadinSession.class), username, PASSWORD,
                                AuthServiceLoginThrottleTest.randomDocumentationIpv6())));

        assertEquals("Invalid username or password", results.getFirst().getMessage());
        assertTrue(lines.isEmpty(), () -> "Unexpected log lines: " + lines);
        verify(this.passwordHashingService, never()).verifyPassword(anyString(), anyString());
        verify(this.loginAttemptService, never()).isAccountLockedOut(anyString());
        verify(this.loginAttemptService, never()).makeRoom(anyString(), anyString(), any());
    }

    @Test
    @DisplayName("a username as long as its column once trimmed still gets the dummy check and a recorded failure")
    void columnLengthUsernameGetsTheDummyCheck() {
        final var unique = "unknown_" + UUID.randomUUID();
        final var username = unique + "u".repeat(255 - unique.length());

        // Padded to 258 characters: the bound applies to the trimmed name, as the throttle keys it
        final var result = AuthServiceLoginThrottleTest.authenticateFrom(this.authService, mock(VaadinSession.class),
                "  " + username + " ", PASSWORD, AuthServiceLoginThrottleTest.randomDocumentationIpv6());

        assertEquals("Invalid username or password", result.getMessage());
        verify(this.passwordHashingService, times(1)).verifyPassword(eq(PASSWORD), anyString());
        verify(this.loginAttemptService).recordFailedAccountAttempt(username);
    }

    @Test
    @DisplayName("a right password whose account locked during the password check is refused, and nothing is recorded")
    @TestTransaction
    void rightPasswordWithheldWhenAccountLocksDuringCheck() {
        this.assertOutcomeWithheldWhenAccountLocksDuringPasswordCheck(PASSWORD);
    }

    @Test
    @DisplayName("a wrong password whose account locked during the password check is refused, and nothing is recorded")
    @TestTransaction
    void wrongPasswordWithheldWhenAccountLocksDuringCheck() {
        this.assertOutcomeWithheldWhenAccountLocksDuringPasswordCheck("wrong-" + PASSWORD);
    }

    @Test
    @DisplayName("no transaction is active during the password check, the real one or the dummy one")
    void noTransactionIsActiveDuringThePasswordCheck() {
        final var user = QuarkusTransaction.requiringNew().call(this::persistUser);
        final var username = Objects.requireNonNull(user.username);
        final var publicId = Objects.requireNonNull(user.publicId);
        try {
            final var statusDuringCheck = new CopyOnWriteArrayList<Integer>();
            doAnswer(invocation -> {
                statusDuringCheck.add(QuarkusTransaction.getStatus());
                return invocation.callRealMethod();
            }).when(this.passwordHashingService).verifyPassword(anyString(), anyString());

            final var rightPassword =
                    AuthServiceLoginThrottleTest.authenticateFrom(this.authService, mock(VaadinSession.class), username,
                            PASSWORD, AuthServiceLoginThrottleTest.randomDocumentationIpv6());
            final var wrongPassword =
                    AuthServiceLoginThrottleTest.authenticateFrom(this.authService, mock(VaadinSession.class), username,
                            "wrong-" + PASSWORD, AuthServiceLoginThrottleTest.randomDocumentationIpv6());
            final var unknownUser = AuthServiceLoginThrottleTest.authenticateFrom(this.authService,
                    mock(VaadinSession.class), "unknown_" + UUID.randomUUID(), PASSWORD,
                    AuthServiceLoginThrottleTest.randomDocumentationIpv6());

            assertEquals(AuthResultDto.Status.SUCCESS, rightPassword.getStatus());
            assertEquals("Invalid username or password", wrongPassword.getMessage());
            assertEquals("Invalid username or password", unknownUser.getMessage());
            final var noTransaction = Status.STATUS_NO_TRANSACTION;
            assertEquals(List.of(noTransaction, noTransaction, noTransaction), statusDuringCheck,
                    "the real, the wrong and the dummy check each run outside a transaction");
        } finally {
            QuarkusTransaction.requiringNew().run(() -> this.userRepository.deleteByPublicId(publicId));
        }
    }

    @Test
    @DisplayName("a database error during the user lookup answers that the service is unavailable")
    void persistenceExceptionOnLookupReportsUnavailable() {
        final var repository = mock(UserRepository.class);
        when(repository.findByUsername(anyString())).thenThrow(new PersistenceException("database is down"));
        QuarkusMock.installMockForType(repository, UserRepository.class);

        final var result = this.authService.authenticate("db_down_" + UUID.randomUUID(), PASSWORD);

        assertEquals(AuthResultDto.Status.BACKEND_UNAVAILABLE, result.getStatus());
        assertEquals(UNAVAILABLE, result.getMessage());
    }

    @Test
    @DisplayName("a lookup whose transaction cannot commit answers unavailable, with no password check")
    void transactionFailureOnLookupReportsUnavailable() {
        final var repository = mock(UserRepository.class);
        when(repository.findByUsername(anyString())).thenAnswer(invocation -> {
            QuarkusTransaction.setRollbackOnly();
            return null;
        });
        QuarkusMock.installMockForType(repository, UserRepository.class);

        final var result = this.authService.authenticate("tx_fails_" + UUID.randomUUID(), PASSWORD);

        assertEquals(AuthResultDto.Status.BACKEND_UNAVAILABLE, result.getStatus());
        assertEquals(UNAVAILABLE, result.getMessage());
        verify(this.passwordHashingService, never()).verifyPassword(anyString(), anyString());
    }

    @Test
    @DisplayName("a failure while completing the login answers that the service is unavailable and signs nobody in")
    @TestTransaction
    @SuppressWarnings("removal")
    void failureWhileCompletingLoginReportsUnavailable() {
        final var user = this.persistUser();
        final var session = mock(AppVaadinSession.class);
        try (MockedStatic<VaadinRequest> mockedRequest = mockStatic(VaadinRequest.class);
                MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class);
                MockedStatic<VaadinService> mockedService = mockStatic(VaadinService.class)) {
            final var request = mock(VaadinServletRequest.class);
            when(request.getRemoteAddr()).thenReturn(AuthServiceLoginThrottleTest.randomDocumentationIpv6());
            mockedRequest.when(VaadinRequest::getCurrent).thenReturn(request);
            mockedSession.when(VaadinSession::getCurrent).thenReturn(session);
            mockedService.when(() -> VaadinService.reinitializeSession(request))
                    .thenThrow(new IllegalStateException("session store is down"));

            final var result = this.authService.authenticate(Objects.requireNonNull(user.username), PASSWORD);

            assertEquals(AuthResultDto.Status.BACKEND_UNAVAILABLE, result.getStatus());
            assertEquals(UNAVAILABLE, result.getMessage());
        }
        verify(session).renewPushId();
        verify(session, never()).setAttribute(AuthServiceTest.AUTHENTICATED_KEY, true);
        verify(session, never()).setAttribute(eq(AppConstants.SESSION_KEY_USER_PUBLIC_ID), any());
    }

    @Test
    @DisplayName("isAuthenticated checks the database again once the last check is older than the cache window")
    @TestTransaction
    void expiredCacheWindowChecksDatabaseAgain() {
        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            // A fresh user, so that no eviction another test recorded for a seeded account cuts the window short
            final var session = AuthServiceTest.sessionFor(this.persistUser());
            final long expired = System.currentTimeMillis() - 31_000L;
            when(session.getAttribute(AuthServiceTest.AUTHENTICATED_KEY)).thenReturn(true);
            when(session.getAttribute(AuthServiceTest.LAST_DB_CHECK_KEY)).thenReturn(expired);
            mockedSession.when(VaadinSession::getCurrent).thenReturn(session);

            final long before = System.currentTimeMillis();
            assertTrue(this.authService.isAuthenticated());

            final var stored = ArgumentCaptor.forClass(Long.class);
            verify(session).setAttribute(eq(AuthServiceTest.LAST_DB_CHECK_KEY), stored.capture());
            assertTrue(stored.getValue() >= before, "the check time is renewed");
        }
    }
}
