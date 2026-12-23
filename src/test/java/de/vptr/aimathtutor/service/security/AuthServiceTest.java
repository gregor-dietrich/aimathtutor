package de.vptr.aimathtutor.service.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import com.vaadin.flow.component.PushConfiguration;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.internal.UIInternals;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServletRequest;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.shared.communication.PushMode;

import de.vptr.aimathtutor.dto.Appearance;
import de.vptr.aimathtutor.dto.AuthResultDto;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.ClientIpUtil;
import de.vptr.aimathtutor.util.UlidUtil;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class AuthServiceTest {

    @Inject
    private AuthService authService;

    @Inject
    private UserRepository userRepository;

    @Inject
    private PasswordHashingService passwordHashingService;

    @Inject
    private LoginAttemptService loginAttemptService;

    private static final String PASSWORD = "P@ssw0rd1";
    private static final String USER_PUBLIC_ID_KEY = AppConstants.SESSION_KEY_USER_PUBLIC_ID;
    private static final String CREDENTIAL_STAMP_KEY = AppConstants.SESSION_KEY_CREDENTIAL_STAMP;
    static final String AUTHENTICATED_KEY = "authenticated.status";
    static final String LAST_DB_CHECK_KEY = "authenticated.lastDbCheck";
    private static final String APPEARANCE_KEY = "authenticated.appearance";

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should return invalid input when username is null")
    void shouldReturnInvalidInputWhenUsernameIsNull() {
        final var result = this.authService.authenticate(null, "password");
        assertNotEquals(AuthResultDto.Status.SUCCESS, result.getStatus());
        assertEquals("Username and password are required", result.getMessage());
    }

    @Test
    @DisplayName("Should return invalid input when username is empty")
    void shouldReturnInvalidInputWhenUsernameIsEmpty() {
        final var result = this.authService.authenticate("", "password");
        assertNotEquals(AuthResultDto.Status.SUCCESS, result.getStatus());
        assertEquals("Username and password are required", result.getMessage());
    }

    @Test
    @DisplayName("Should return invalid input when username is whitespace")
    void shouldReturnInvalidInputWhenUsernameIsWhitespace() {
        final var result = this.authService.authenticate("   ", "password");
        assertNotEquals(AuthResultDto.Status.SUCCESS, result.getStatus());
        assertEquals("Username and password are required", result.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should return invalid input when password is null")
    void shouldReturnInvalidInputWhenPasswordIsNull() {
        final var result = this.authService.authenticate("username", null);
        assertNotEquals(AuthResultDto.Status.SUCCESS, result.getStatus());
        assertEquals("Username and password are required", result.getMessage());
    }

    @Test
    @DisplayName("Should return invalid input when password is empty")
    void shouldReturnInvalidInputWhenPasswordIsEmpty() {
        final var result = this.authService.authenticate("username", "");
        assertNotEquals(AuthResultDto.Status.SUCCESS, result.getStatus());
        assertEquals("Username and password are required", result.getMessage());
    }

    @Test
    @DisplayName("Should return invalid input when password is whitespace")
    void shouldReturnInvalidInputWhenPasswordIsWhitespace() {
        final var result = this.authService.authenticate("username", "   ");
        assertNotEquals(AuthResultDto.Status.SUCCESS, result.getStatus());
        assertEquals("Username and password are required", result.getMessage());
    }

    @Test
    @DisplayName("Should authenticate valid seeded user")
    @TestTransaction
    void shouldAuthenticateValidSeededUser() {
        final AuthResultDto result = AuthServiceLoginThrottleTest.authenticateFrom(this.authService,
                mock(VaadinSession.class), "admin", "admin", AuthServiceLoginThrottleTest.randomDocumentationIpv6());
        assertEquals(AuthResultDto.Status.SUCCESS, result.getStatus(),
                "Expected success but got: " + result.getMessage());
        assertEquals("Authentication successful", result.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("authenticate stores the user's appearance in the session")
    @TestTransaction
    void authenticateStoresAppearance() {
        final VaadinSession mockSess = mock(VaadinSession.class);
        final var user = new UserEntity();
        user.username = "appearance_" + UUID.randomUUID().toString().substring(0, 8);
        user.password = this.passwordHashingService.hashPassword(PASSWORD);
        user.rank = this.userRepository.findByUsername("student1").rank;
        user.publicId = UlidUtil.generate();
        user.activated = true;
        user.design = Appearance.Design.CHALKBOARD;
        user.colorMode = Appearance.ColorMode.DARK;
        this.userRepository.persist(user);

        assertEquals(AuthResultDto.Status.SUCCESS, AuthServiceLoginThrottleTest.authenticateFrom(this.authService,
                mockSess, user.username, PASSWORD, AuthServiceLoginThrottleTest.randomDocumentationIpv6()).getStatus());

        verify(mockSess).setAttribute(APPEARANCE_KEY,
                new Appearance(Appearance.Design.CHALKBOARD, Appearance.ColorMode.DARK));
    }

    @Test
    @DisplayName("a sign-in closes push, replaces the session, renews the push ID, then closes the other pages")
    void successfulSignInReplacesTheSession() {
        final var mockReq = mock(VaadinServletRequest.class);
        when(mockReq.getRemoteAddr()).thenReturn(AuthServiceLoginThrottleTest.randomDocumentationIpv6());
        final var mockSess = mock(AppVaadinSession.class);
        final var page = CurrentPage.create();
        final var current = page.ui();
        final var other1 = mock(UI.class);
        final var other2 = mock(UI.class);
        when(mockSess.getUIs()).thenReturn(List.of(other1, current, other2));
        UI.setCurrent(current);
        try (var statics = mockVaadinStatics(mockReq, mockSess)) {

            assertEquals(AuthResultDto.Status.SUCCESS,
                    this.authService.authenticate("student1", "student1").getStatus());

            final var order = inOrder(VaadinService.class, page.push(), page.internals(), other1, other2, mockSess);
            page.verifyRenewal(order, statics, mockReq, mockSess);
            order.verify(other1).close();
            order.verify(other2).close();
            order.verify(mockSess).setAttribute(eq(USER_PUBLIC_ID_KEY), any());
        } finally {
            UI.setCurrent(null);
        }
        verify(current, never()).close();
    }

    private AuthResultDto authenticateBehindProxy(final String username, final String forwarded) {
        try (MockedStatic<VaadinRequest> mockedRequest = mockStatic(VaadinRequest.class)) {
            final VaadinRequest mockReq = mock(VaadinRequest.class);
            when(mockReq.getRemoteAddr()).thenReturn(AppConstants.BLOCKED_HOST_LOOPBACK_IPV4);
            when(mockReq.getHeaders("X-Forwarded-For")).thenReturn(Collections.enumeration(List.of(forwarded)));
            mockedRequest.when(VaadinRequest::getCurrent).thenReturn(mockReq);
            return this.authService.authenticate(username, "wrong-" + PASSWORD);
        }
    }

    private void lock(final String key) {
        for (var i = 0; i < 5; i++) {
            this.loginAttemptService.recordFailedAttempt(key);
        }
        assertTrue(this.loginAttemptService.isLockedOut(key));
    }

    @Test
    @DisplayName("authenticate throttles by the rightmost X-Forwarded-For entry, in normalised form")
    void authenticateThrottlesByRightmostForwardedEntry() {
        final var username = UUID.randomUUID().toString();
        final var forged = AuthServiceLoginThrottleTest.randomDocumentationIpv6();
        final var real = AuthServiceLoginThrottleTest.randomDocumentationIpv6();
        final var realKey = username + ":" + ClientIpUtil.loginClientKey(real);
        try {
            this.lock(realKey);
            final var result = this.authenticateBehindProxy(username, forged + ", " + real.toUpperCase(Locale.ROOT));
            assertTrue(result.getMessage().contains("Too many failed attempts"), result.getMessage());
        } finally {
            this.loginAttemptService.recordSuccessfulLogin(realKey, null);
        }
    }

    @Test
    @DisplayName("a throttled authenticate records no failure, so attempts while locked do not escalate")
    void throttledAuthenticateRecordsNothing() {
        final var username = UUID.randomUUID().toString();
        final var real = AuthServiceLoginThrottleTest.randomDocumentationIpv6();
        final var realKey = username + ":" + ClientIpUtil.loginClientKey(real);
        try {
            this.lock(realKey);
            final var result = this.authenticateBehindProxy(username, real);
            assertTrue(result.getMessage().contains("Too many failed attempts"), result.getMessage());
            // the 6th failure locks for 60s; a recorded attempt while locked would have made it longer
            assertEquals(60, this.loginAttemptService.recordFailedAttempt(realKey));
        } finally {
            this.loginAttemptService.recordSuccessfulLogin(realKey, null);
        }
    }

    @Test
    @DisplayName("authenticate ignores a locked bucket of the forged leading X-Forwarded-For entry")
    void authenticateIgnoresForgedForwardedEntry() {
        final var username = UUID.randomUUID().toString();
        final var forged = AuthServiceLoginThrottleTest.randomDocumentationIpv6();
        final var real = AuthServiceLoginThrottleTest.randomDocumentationIpv6();
        final var forgedKey = username + ":" + ClientIpUtil.loginClientKey(forged);
        final var realKey = username + ":" + ClientIpUtil.loginClientKey(real);
        try {
            this.lock(forgedKey);
            final var result = this.authenticateBehindProxy(username, forged + ", " + real);
            assertEquals("Invalid username or password", result.getMessage());
        } finally {
            this.loginAttemptService.recordSuccessfulLogin(forgedKey, null);
            this.loginAttemptService.recordSuccessfulLogin(realKey, null);
        }
    }

    @Test
    @DisplayName("Should reject wrong password")
    @TestTransaction
    void shouldRejectWrongPassword() {
        final AuthResultDto result = this.authService.authenticate("admin", "wrongpassword");
        assertNotEquals(AuthResultDto.Status.SUCCESS, result.getStatus());
        assertEquals("Invalid username or password", result.getMessage());
    }

    @Test
    @DisplayName("Should reject non-existent user")
    @TestTransaction
    void shouldRejectNonExistentUser() {
        final AuthResultDto result = this.authService.authenticate("nonexistent", "password");
        assertNotEquals(AuthResultDto.Status.SUCCESS, result.getStatus());
        assertEquals("Invalid username or password", result.getMessage());
    }

    @Test
    @DisplayName("Should reject banned user")
    @TestTransaction
    void shouldRejectBannedUser() {
        final var student = this.userRepository.findByUsername("student1");
        assertNotNull(student, "Seeded student1 must exist");
        student.banned = true;
        this.userRepository.persist(student);

        final AuthResultDto result = this.authService.authenticate("student1", "student1");
        assertNotEquals(AuthResultDto.Status.SUCCESS, result.getStatus());
        assertEquals("Invalid username or password", result.getMessage());
    }

    @Test
    @DisplayName("Should reject non-activated user")
    @TestTransaction
    void shouldRejectNonActivatedUser() {
        final var student = this.userRepository.findByUsername("student2");
        assertNotNull(student, "Seeded student2 must exist");
        student.activated = false;
        this.userRepository.persist(student);

        final AuthResultDto result = this.authService.authenticate("student2", "student2");
        assertNotEquals(AuthResultDto.Status.SUCCESS, result.getStatus());
        assertEquals("Invalid username or password", result.getMessage());
    }

    @Test
    @DisplayName("logout clears and replaces the session, renews the push ID and closes the other pages")
    void testLogout_withSession() {
        final var mockReq = mock(VaadinServletRequest.class);
        final var mockSess = mock(AppVaadinSession.class);
        final var page = CurrentPage.create();
        final var current = page.ui();
        final var other = mock(UI.class);
        when(mockSess.getUIs()).thenReturn(List.of(current, other));
        UI.setCurrent(current);
        try (var statics = mockVaadinStatics(mockReq, mockSess)) {

            this.authService.logout();

            verify(mockSess).setAttribute(USER_PUBLIC_ID_KEY, null);
            verify(mockSess).setAttribute(CREDENTIAL_STAMP_KEY, null);
            verify(mockSess).setAttribute(AUTHENTICATED_KEY, false);
            verify(mockSess).setAttribute(LAST_DB_CHECK_KEY, null);
            final var order = inOrder(VaadinService.class, mockSess, page.push(), page.internals(), other);
            order.verify(mockSess).setAttribute(APPEARANCE_KEY, null);
            page.verifyRenewal(order, statics, mockReq, mockSess);
            order.verify(other).close();
            verify(current, never()).close();

            // No current request and no current UI: every page of the session is closed
            UI.setCurrent(null);
            statics.request().when(VaadinRequest::getCurrent).thenReturn(null);

            this.authService.logout();

            verify(current).close();
            verify(other, times(2)).close();
        } finally {
            UI.setCurrent(null);
        }
    }

    /** The page whose request signs in or out, with the two parts of it that hold its push connection. */
    private record CurrentPage(UI ui, PushConfiguration push, UIInternals internals) {

        static CurrentPage create() {
            final var page = new CurrentPage(mock(UI.class), mock(PushConfiguration.class), mock(UIInternals.class));
            when(page.ui.getPushConfiguration()).thenReturn(page.push);
            when(page.ui.getInternals()).thenReturn(page.internals);
            return page;
        }

        /** Push is closed while the old servlet session still exists, and the push ID changes with the session. */
        @SuppressWarnings("removal")
        void verifyRenewal(final InOrder order, final VaadinStatics statics, final VaadinServletRequest request,
                final AppVaadinSession session) {
            order.verify(this.push).setPushMode(PushMode.DISABLED);
            order.verify(this.internals).setPushConnection(null);
            order.verify(statics.service(), () -> VaadinService.reinitializeSession(request));
            order.verify(session).renewPushId();
        }
    }

    /**
     * Opens Mockito static mocks for {@link VaadinRequest}, {@link VaadinSession} and {@link VaadinService}, stubbing
     * the current request and session. The caller closes the returned handle to release the mocks.
     */
    private static VaadinStatics mockVaadinStatics(final VaadinServletRequest request, final VaadinSession session) {
        final var requestMock = mockStatic(VaadinRequest.class);
        final var sessionMock = mockStatic(VaadinSession.class);
        final var serviceMock = mockStatic(VaadinService.class);
        requestMock.when(VaadinRequest::getCurrent).thenReturn(request);
        sessionMock.when(VaadinSession::getCurrent).thenReturn(session);
        return new VaadinStatics(requestMock, sessionMock, serviceMock);
    }

    private record VaadinStatics(MockedStatic<VaadinRequest> request, MockedStatic<VaadinSession> session,
            MockedStatic<VaadinService> service) implements AutoCloseable {
        @Override
        public void close() {
            this.service.close();
            this.session.close();
            this.request.close();
        }
    }

    @Test
    @DisplayName("isAuthenticated returns true when session has a user public ID and a valid check")
    void testIsAuthenticated_withSession() {
        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            final VaadinSession mockSess = mock(VaadinSession.class);
            when(mockSess.getAttribute(USER_PUBLIC_ID_KEY)).thenReturn("some-public-id");
            when(mockSess.getAttribute(AUTHENTICATED_KEY)).thenReturn(true);
            when(mockSess.getAttribute(LAST_DB_CHECK_KEY)).thenReturn(System.currentTimeMillis());
            mockedSession.when(VaadinSession::getCurrent).thenReturn(mockSess);

            assertTrue(this.authService.isAuthenticated());
        }
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("getUsername returns the current username of the session's user")
    @TestTransaction
    void testGetUsername_withSession() {
        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            final VaadinSession mockSess = sessionFor(this.userRepository.findByUsername("admin"));
            mockedSession.when(VaadinSession::getCurrent).thenReturn(mockSess);

            assertEquals("admin", this.authService.getUsername());
        }
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("getUserId returns userId from session user")
    @TestTransaction
    void testGetUserId_withSession() {
        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            final VaadinSession mockSess = sessionFor(this.userRepository.findByUsername("admin"));
            mockedSession.when(VaadinSession::getCurrent).thenReturn(mockSess);

            final Long userId = this.authService.getUserId();
            assertNotNull(userId);
            final var user = this.userRepository.findByUsername("admin");
            assertEquals(user.id, userId);
        }
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("getCurrentUserEntity returns entity for session user")
    @TestTransaction
    void testGetCurrentUserEntity_withSession() {
        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            final VaadinSession mockSess = sessionFor(this.userRepository.findByUsername("admin"));
            mockedSession.when(VaadinSession::getCurrent).thenReturn(mockSess);

            final var user = this.authService.getCurrentUserEntity();
            assertNotNull(user);
            assertEquals("admin", user.username);
        }
    }

    @Test
    @DisplayName("logout returns silently when no session exists")
    void testLogout_noSession() {
        this.authService.logout();
        assertFalse(this.authService.isAuthenticated());
    }

    @Test
    @DisplayName("isAuthenticated returns false when no session exists")
    void testIsAuthenticated_noSession() {
        assertFalse(this.authService.isAuthenticated(), "isAuthenticated should return false when no VaadinSession");
    }

    @Test
    @DisplayName("getUsername returns null when no session exists")
    void testGetUsername_noSession() {
        assertNull(this.authService.getUsername(), "getUsername should return null when no VaadinSession");
    }

    @Test
    @DisplayName("getUserId returns null when no session exists")
    void testGetUserId_noSession() {
        assertNull(this.authService.getUserId(), "getUserId should return null when no VaadinSession");
    }

    @Test
    @DisplayName("getCurrentUserEntity returns null when no session exists")
    void testGetCurrentUserEntity_noSession() {
        assertNull(this.authService.getCurrentUserEntity(),
                "getCurrentUserEntity should return null when no VaadinSession");
    }

    @Test
    @DisplayName("isAuthenticated returns false when authenticated flag is null in session")
    void testIsAuthenticated_nullAuthenticatedFlag_returnsFalse() {
        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            final VaadinSession mockSess = mock(VaadinSession.class);
            when(mockSess.getAttribute(AUTHENTICATED_KEY)).thenReturn(null);
            mockedSession.when(VaadinSession::getCurrent).thenReturn(mockSess);
            assertFalse(this.authService.isAuthenticated());
        }
    }

    @Test
    @DisplayName("isAuthenticated returns false when authenticated flag is false in session")
    void testIsAuthenticated_falseAuthenticatedFlag_returnsFalse() {
        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            final VaadinSession mockSess = mock(VaadinSession.class);
            when(mockSess.getAttribute(AUTHENTICATED_KEY)).thenReturn(false);
            mockedSession.when(VaadinSession::getCurrent).thenReturn(mockSess);
            assertFalse(this.authService.isAuthenticated());
        }
    }

    @Test
    @DisplayName("isAuthenticated returns false when the public ID is null despite authenticated flag")
    void testIsAuthenticated_nullPublicId_returnsFalse() {
        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            final VaadinSession mockSess = mock(VaadinSession.class);
            when(mockSess.getAttribute(AUTHENTICATED_KEY)).thenReturn(true);
            when(mockSess.getAttribute(USER_PUBLIC_ID_KEY)).thenReturn(null);
            mockedSession.when(VaadinSession::getCurrent).thenReturn(mockSess);
            assertFalse(this.authService.isAuthenticated());
        }
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("isAuthenticated performs DB check and returns true when cache is stale")
    @TestTransaction
    void testIsAuthenticated_staleCacheNull_validUser_returnsTrue() {
        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            final VaadinSession mockSess = buildStaleCacheSession(this.userRepository.findByUsername("admin"));
            mockedSession.when(VaadinSession::getCurrent).thenReturn(mockSess);

            assertTrue(this.authService.isAuthenticated());
            verify(mockSess).setAttribute(eq(LAST_DB_CHECK_KEY), any(Long.class));
        }
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("isAuthenticated performs DB check and returns false when user not found")
    void testIsAuthenticated_staleCacheNull_noUser_returnsFalse() {
        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            final VaadinSession mockSess = buildStaleCacheSession(null);
            mockedSession.when(VaadinSession::getCurrent).thenReturn(mockSess);

            assertFalse(this.authService.isAuthenticated());
            verify(mockSess).setAttribute(LAST_DB_CHECK_KEY, null);
        }
    }

    /** A session logged in as the user, as {@code authenticate} leaves it; null stands for a public ID no user has. */
    static VaadinSession sessionFor(final UserEntity user) {
        final VaadinSession mockSess = mock(VaadinSession.class);
        when(mockSess.getAttribute(USER_PUBLIC_ID_KEY)).thenReturn(user != null ? user.publicId : "no-such-public-id");
        when(mockSess.getAttribute(CREDENTIAL_STAMP_KEY))
                .thenReturn(user != null ? AuthService.credentialStamp(user.password) : null);
        return mockSess;
    }

    static VaadinSession buildStaleCacheSession(final UserEntity user) {
        final VaadinSession mockSess = sessionFor(user);
        when(mockSess.getAttribute(AUTHENTICATED_KEY)).thenReturn(true);
        when(mockSess.getAttribute(LAST_DB_CHECK_KEY)).thenReturn(null);
        return mockSess;
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("getUserId returns null when the public ID in the session is not in DB")
    void testGetUserId_unknownPublicId_returnsNull() {
        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            final VaadinSession mockSess = sessionFor(null);
            mockedSession.when(VaadinSession::getCurrent).thenReturn(mockSess);
            assertNull(this.authService.getUserId());
        }
    }

    @Test
    @DisplayName("Should throttle after too many failed attempts")
    void shouldThrottleAfterTooManyFailedAttempts() {
        final String uniqueKey = "throttle_test_" + UUID.randomUUID().toString().substring(0, 8);
        final String compositeKey = uniqueKey + ":unknown";
        for (int i = 0; i < 5; i++) {
            this.loginAttemptService.recordFailedAttempt(compositeKey);
        }
        assertTrue(this.loginAttemptService.isLockedOut(compositeKey));

        final AuthResultDto result = this.authService.authenticate(uniqueKey, "anypassword");
        assertNotEquals(AuthResultDto.Status.SUCCESS, result.getStatus());
        assertTrue(result.getMessage().contains("Too many failed attempts"),
                "Expected throttle message, got: " + result.getMessage());

        this.loginAttemptService.recordSuccessfulLogin(compositeKey, null);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("isAuthenticated should re-validate against DB after cache eviction")
    @TestTransaction
    void testIsAuthenticated_afterEviction() {
        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            final var admin = this.userRepository.findByUsername("admin");
            final VaadinSession mockSess = sessionFor(admin);
            final long now = System.currentTimeMillis();

            when(mockSess.getAttribute(AUTHENTICATED_KEY)).thenReturn(true);
            // Valid cache (within TTL)
            when(mockSess.getAttribute(LAST_DB_CHECK_KEY)).thenReturn(now);
            mockedSession.when(VaadinSession::getCurrent).thenReturn(mockSess);

            // 1. Initially should be authenticated via cache
            assertTrue(this.authService.isAuthenticated());

            // 2. Evict cache for this user
            this.authService.evictCache(admin.publicId);

            // 3. Should now hit the DB even though lastCheck is recent
            assertTrue(this.authService.isAuthenticated());
            // Verify DB hit caused a new lastCheck to be set
            verify(mockSess).setAttribute(eq(LAST_DB_CHECK_KEY), any(Long.class));
        }
    }
}
