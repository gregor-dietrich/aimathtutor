package de.vptr.aimathtutor.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.BeforeEnterEvent;

import de.vptr.aimathtutor.dto.Appearance;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.service.ThemeService;
import de.vptr.aimathtutor.service.UserService;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.util.AsyncDataLoader;

@DisplayName("UserSettingsView")
class UserSettingsViewTest {

    private static final long LOAD_TIMEOUT_MS = 5000;

    @Mock
    private AuthService authService;

    @Mock
    private UserService userService;

    @Mock
    private ThemeService themeService;

    @InjectMocks
    private UserSettingsView view;

    private final BeforeEnterEvent beforeEnter = mock(BeforeEnterEvent.class);
    private final AfterNavigationEvent afterNavigation = mock(AfterNavigationEvent.class);
    private final SessionCredentials credentials = new SessionCredentials("user", "stamp", "key");

    private AutoCloseable mocks;

    @BeforeEach
    void setUp() {
        this.mocks = MockitoAnnotations.openMocks(this);
        final var user = new UserEntity();
        user.username = "student";
        when(this.authService.isAuthenticated()).thenReturn(true);
        when(this.authService.getCurrentUserEntity()).thenReturn(user);
        when(this.authService.currentSessionCredentials()).thenReturn(this.credentials);
        when(this.themeService.current()).thenReturn(Appearance.DEFAULT);
    }

    @AfterEach
    void tearDown() throws Exception {
        this.mocks.close();
    }

    @Test
    @DisplayName("a reused instance holds one form")
    void testBeforeEnter_reusedInstanceHoldsOneForm() {
        this.view.beforeEnter(this.beforeEnter);
        this.view.beforeEnter(this.beforeEnter);

        assertEquals(1, this.view.getComponentCount());
    }

    @Test
    @DisplayName("each navigation starts the settings load")
    void testNavigation_startsLoadEachTime() {
        this.view.beforeEnter(this.beforeEnter);
        this.view.afterNavigation(this.afterNavigation);
        verify(this.userService, timeout(LOAD_TIMEOUT_MS)).getSettings(this.credentials);

        this.view.beforeEnter(this.beforeEnter);
        this.view.afterNavigation(this.afterNavigation);
        verify(this.userService, timeout(LOAD_TIMEOUT_MS).times(2)).getSettings(this.credentials);
    }

    @Test
    @DisplayName("beforeEnter alone starts no load")
    void testBeforeEnter_startsNoLoad() {
        // The static mock sees the test thread's calls, which is where a view starts a load.
        try (var loader = mockStatic(AsyncDataLoader.class)) {
            this.view.beforeEnter(this.beforeEnter);

            loader.verifyNoInteractions();
        }
    }

    @Test
    @DisplayName("builds nothing when the user is not authenticated")
    void testBeforeEnter_notAuthenticatedBuildsNothing() {
        when(this.authService.isAuthenticated()).thenReturn(false);

        this.view.beforeEnter(this.beforeEnter);

        assertEquals(0, this.view.getComponentCount());
        verify(this.beforeEnter).forwardTo(LoginView.class);
        verify(this.authService, never()).getCurrentUserEntity();
    }
}
