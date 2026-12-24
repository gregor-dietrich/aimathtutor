package de.vptr.aimathtutor.view;

import java.util.Objects;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.HasElement;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.RouterLayout;

import de.vptr.aimathtutor.component.NavigationTabs;
import de.vptr.aimathtutor.component.TopBar;
import de.vptr.aimathtutor.component.button.AdminViewButton;
import de.vptr.aimathtutor.component.button.LogoutButton;
import de.vptr.aimathtutor.component.button.SettingsViewButton;
import de.vptr.aimathtutor.dto.Permission;
import de.vptr.aimathtutor.service.ThemeService;
import de.vptr.aimathtutor.service.UserRankService;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.util.AppStyles;
import de.vptr.aimathtutor.util.LayoutNavigationUtil;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

/**
 * Main application layout wrapping views with navigation and header.
 */
public class MainLayout extends VerticalLayout implements RouterLayout, BeforeEnterObserver {

    private static final Logger LOG = Logger.getLogger(MainLayout.class);

    @Nullable
    private Button adminViewButton;
    @Nullable
    private Button settingsButton;
    @Nullable
    private Button logoutButton;
    @Nullable
    private HorizontalLayout navigation;

    @Inject
    private transient AuthService authService;

    @Inject
    private transient ThemeService themeService;

    @Inject
    private transient UserRankService userRankService;

    @Nullable
    private TopBar topBar;
    private final Div contentArea = new Div();
    private boolean initialized = false;

    /**
     * Shows the routed view in the content area.
     *
     * @param content
     *            the view to display
     */
    @Override
    public void showRouterLayoutContent(final HasElement content) {
        this.contentArea.getElement().appendChild(content.getElement());
    }

    /**
     * Attaches event listener when layout is added to the UI tree. Updates logout button visibility based on
     * authentication state.
     *
     * @param attachEvent
     *            the attach event containing lifecycle information
     */
    @Override
    protected void onAttach(final AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        this.updateLogoutButtonVisibility();
    }

    /**
     * Called before navigation occurs. Initializes layout on first entry, checks authentication, and shows/hides
     * navigation tabs based on target view.
     *
     * @param event
     *            the before enter navigation event
     */
    @Override
    public void beforeEnter(final BeforeEnterEvent event) {
        if (!this.initialized) {
            this.initializeLayout();
            this.initialized = true;
        }

        final var targetView = event.getNavigationTarget();

        LOG.tracef("MainLayout.beforeEnter - Target: %s", targetView.getSimpleName());

        // No backend health check needed since we're using direct database access
        LOG.trace("User authenticated, building UI");

        // Skip auth check for the login view
        if (targetView == LoginView.class) {
            LOG.trace("Navigating to login view, skipping authentication check");
            this.removeButtonsFromTopBar(); // Hide logout button on login view
            this.hideNavigationTabs(); // Hide navigation tabs on login view
            return;
        }

        // Check authentication for all other views
        if (!this.authService.isAuthenticated()) {
            LOG.trace("User not authenticated, redirecting to login");
            event.forwardTo(LoginView.class);
            return;
        }

        // User is authenticated - show logout button and navigation tabs
        this.addButtonsToTopBar();
        this.showNavigationTabs();

        LOG.tracef("All checks passed for %s", targetView.getSimpleName());
    }

    private void updateLogoutButtonVisibility() {
        LayoutNavigationUtil.updateButtonVisibility(this.getUI(), this.authService.isAuthenticated(),
                path -> !"login".equals(path) && !path.startsWith("admin"), () -> {
                    this.addButtonsToTopBar();
                    this.showNavigationTabs();
                }, () -> {
                    this.removeButtonsFromTopBar();
                    this.hideNavigationTabs();
                });
    }

    private void initializeLayout() {
        this.setSizeFull();
        this.setPadding(false);
        this.setSpacing(false);

        final var appName = new H1("AI Math Tutor");
        appName.addClassName(AppStyles.APP_NAME);
        final var tabs = new NavigationTabs();
        this.navigation = new HorizontalLayout(appName, tabs);
        this.navigation.setAlignItems(Alignment.CENTER);
        // Both let the tabs shrink and scroll on a narrow window instead of pushing the buttons out of it
        this.navigation.setMinWidth("0");
        tabs.setMinWidth("0");

        // Grows with a view taller than the window, so what a design draws in it reaches the end of the page
        this.contentArea.addClassName(AppStyles.CONTENT_AREA);
        this.contentArea.setWidthFull();
        this.contentArea.getStyle().set("flex", "1 0 auto");

        this.topBar = new TopBar(this.themeService, this.authService);
        this.add(this.topBar, this.contentArea);
    }

    private void showNavigationTabs() {
        if (this.navigation != null && this.topBar != null) {
            this.topBar.setLeftContent(this.navigation);
        }
    }

    private void hideNavigationTabs() {
        if (this.topBar != null) {
            this.topBar.setLeftContent(null);
        }
    }

    @SuppressWarnings("NullAway")
    @SuppressFBWarnings(value = "NP_NULL_ON_SOME_PATH",
            justification = "Vaadin lifecycle: topBar is built before this method runs")
    private void addButtonsToTopBar() {
        if (this.topBar == null) {
            return;
        }
        this.topBar.setThemeToggleVisible(true);
        // Avoid adding twice
        if (this.logoutButton != null
                && this.topBar.getRightSide().getChildren().anyMatch(c -> Objects.equals(c, this.logoutButton))) {
            return;
        }

        // Only create admin button if user has admin:view permission
        final var userRank = this.userRankService.getCurrentUserRank();
        if (userRank != null && userRank.has(Permission.ADMIN_VIEW)) {
            this.adminViewButton =
                    new AdminViewButton(e -> this.getUI().ifPresent(ui -> ui.navigate("admin/dashboard")));
        } else {
            this.adminViewButton = null;
        }

        this.settingsButton = new SettingsViewButton(e -> {
            final var currentLocation = UI.getCurrent().getInternals().getActiveViewLocation();
            if (currentLocation == null || !"settings".equals(currentLocation.getPath())) {
                this.getUI().ifPresent(ui -> ui.navigate(UserSettingsView.class));
            }
        });

        this.logoutButton = new LogoutButton(e -> {
            this.authService.logout();
            this.getUI().ifPresent(LoginView::reloadToLogin);
        });

        this.topBar.addRightSideButtons(this.adminViewButton, this.settingsButton, this.logoutButton);
    }

    @SuppressWarnings("NullAway")
    private void removeButtonsFromTopBar() {
        if (this.topBar == null) {
            return;
        }
        this.topBar.setThemeToggleVisible(false);
        this.topBar.removeFromRightSide(this.adminViewButton, this.settingsButton, this.logoutButton);
        this.adminViewButton = null;
        this.settingsButton = null;
        this.logoutButton = null;
    }
}
