package de.vptr.aimathtutor.view.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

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

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        final var rank = mock(UserRankViewDto.class);
        when(rank.has(Permission.ADMIN_VIEW)).thenReturn(true);
        when(this.userRankService.getCurrentUserRank()).thenReturn(rank);
        when(this.authService.isAuthenticated()).thenReturn(true);
    }

    @Test
    @DisplayName("builds the UI, then loads the data, on the first navigation")
    void testNavigation_buildsThenLoads() {
        this.view.beforeEnter(this.beforeEnter);
        this.view.afterNavigation(this.afterNavigation);

        assertEquals(List.of("build", "load"), this.view.calls);
    }

    @Test
    @DisplayName("loads the data again after a navigation that reuses the instance")
    void testNavigation_reusedInstanceLoadsAgain() {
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
