package de.vptr.aimathtutor.view.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.BeforeEnterEvent;

import de.vptr.aimathtutor.dto.Permission;
import de.vptr.aimathtutor.dto.UserRankViewDto;
import de.vptr.aimathtutor.entity.UserRankEntity;
import de.vptr.aimathtutor.service.UserRankService;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.view.LoginView;

@DisplayName("AbstractAdminView")
class AbstractAdminViewTest {

    /** Records the order in which the base class calls its hooks. */
    private static final class RecordingView extends AbstractAdminView {
        private final List<String> calls = new ArrayList<>();

        @Override
        protected void buildUi() {
            this.calls.add("build");
        }

        @Override
        protected void loadData() {
            this.calls.add("load");
        }
    }

    @Mock
    private AuthService authService;

    @Mock
    private UserRankService userRankService;

    @InjectMocks
    private RecordingView view;

    private final BeforeEnterEvent beforeEnter = mock(BeforeEnterEvent.class);
    private final AfterNavigationEvent afterNavigation = mock(AfterNavigationEvent.class);

    private AutoCloseable mocks;

    /** Stubs a signed-in user who may view the administration, as every admin view requires. */
    static void signInAdmin(final AuthService authService, final UserRankService userRankService) {
        final var rank = new UserRankViewDto(new UserRankEntity());
        rank.set(Permission.ADMIN_VIEW, true);
        when(userRankService.getCurrentUserRank()).thenReturn(rank);
        when(authService.isAuthenticated()).thenReturn(true);
    }

    @BeforeEach
    void setUp() {
        this.mocks = MockitoAnnotations.openMocks(this);
        signInAdmin(this.authService, this.userRankService);
    }

    @AfterEach
    void tearDown() throws Exception {
        this.mocks.close();
    }

    @Test
    @DisplayName("beforeEnter builds the UI and afterNavigation loads the data")
    void testNavigation_buildsAndLoads() {
        this.view.beforeEnter(this.beforeEnter);
        this.view.afterNavigation(this.afterNavigation);

        assertEquals(List.of("build", "load"), this.view.calls);
    }

    @Test
    @DisplayName("builds and loads again on every further navigation to the same instance")
    void testNavigation_reusedInstanceBuildsAndLoadsAgain() {
        this.view.beforeEnter(this.beforeEnter);
        this.view.afterNavigation(this.afterNavigation);
        this.view.beforeEnter(this.beforeEnter);
        this.view.afterNavigation(this.afterNavigation);

        assertEquals(List.of("build", "load", "build", "load"), this.view.calls);
    }

    @Test
    @DisplayName("builds nothing when the user is not authenticated")
    void testBeforeEnter_notAuthenticatedBuildsNothing() {
        when(this.authService.isAuthenticated()).thenReturn(false);

        this.view.beforeEnter(this.beforeEnter);

        assertTrue(this.view.calls.isEmpty());
        verify(this.beforeEnter).forwardTo(LoginView.class);
    }
}
