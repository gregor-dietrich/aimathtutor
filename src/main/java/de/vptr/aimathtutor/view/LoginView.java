package de.vptr.aimathtutor.view;

import jakarta.inject.Inject;

import org.jboss.logging.Logger;
import org.vaadin.lineawesome.LineAwesomeIcon;

import com.vaadin.flow.component.Key;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteConfiguration;

import de.vptr.aimathtutor.component.GlassAccentBar;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.util.AppStyles;
import de.vptr.aimathtutor.util.LogUtil;
import de.vptr.aimathtutor.util.NotificationUtil;

/**
 * Login view for the application. Provides username/password fields and handles user authentication via the
 * {@link AuthService}.
 */
@Route(value = "login", layout = MainLayout.class)
@PageTitle("AI Math Tutor - Login")
public class LoginView extends VerticalLayout {

    private static final Logger LOG = Logger.getLogger(LoginView.class);

    /**
     * Reloads the page onto the login route, so the bootstrap page renders the appearance of the now signed-out
     * session. The route's URL is relative to the app's base URI, so it reaches the login view from nested paths such
     * as {@code /admin/...} too.
     *
     * @param ui
     *            the UI to reload
     */
    public static void reloadToLogin(final UI ui) {
        ui.getPage().setLocation(RouteConfiguration.forApplicationScope().getUrl(LoginView.class));
    }

    @Inject
    private transient AuthService authService;

    /**
     * Construct the login view with username/password fields and a login handler.
     */
    public LoginView() {
        this.setSizeFull();
        this.setAlignItems(Alignment.CENTER);
        this.setJustifyContentMode(JustifyContentMode.CENTER);

        final var card = new Div();
        card.addClassName(AppStyles.GLASS_CARD);
        card.getStyle().set("display", "flex").set("flex-direction", "column")
                .set("padding", "var(--vaadin-padding-xl)").set("width", "100%").set("max-width", "360px")
                .set("box-sizing", "border-box");
        final var accentBar = new GlassAccentBar();

        final var title = new H2("Log in");
        title.getStyle().set("margin", "0 0 var(--vaadin-gap-m) 0").set("text-align", "center");

        final var usernameField = new TextField("Username");
        usernameField.setPrefixComponent(LineAwesomeIcon.USER_SOLID.create());
        usernameField.setRequired(true);
        usernameField.setWidthFull();

        final var passwordField = new PasswordField("Password");
        passwordField.setPrefixComponent(LineAwesomeIcon.LOCK_SOLID.create());
        passwordField.setRequired(true);
        passwordField.setWidthFull();

        final var loginButton = new Button("Log in");
        // INTENTIONALLY SYNCHRONOUS: Wrapping authService.authenticate() in
        // CompletableFuture causes ContextNotActiveException during navigation.
        loginButton.addClickListener(e -> {
            final var username = usernameField.getValue();
            final var password = passwordField.getValue();

            try {
                loginButton.setEnabled(false);
                loginButton.setText("Authenticating...");

                final var result = this.authService.authenticate(username, password);

                LOG.tracef("Authentication result - Status: %s, Message: %s", LogUtil.safe(result.getStatus()),
                        LogUtil.safe(result.getMessage()));

                switch (result.getStatus()) {
                    case SUCCESS -> {
                        LOG.trace("Authentication successful, navigating to main view");
                        // Full reload: the bootstrap page renders the signed-in user's appearance
                        this.getUI().ifPresent(ui -> ui.getPage().setLocation("./"));
                    }
                    case INVALID_CREDENTIALS -> {
                        LOG.trace("Invalid credentials, showing error message");
                        NotificationUtil.showError(result.getMessage());
                        passwordField.clear();
                        passwordField.focus();
                    }
                    // The service logs a backend failure itself, and the throttle logs a refused attempt at DEBUG
                    case THROTTLED, BACKEND_UNAVAILABLE -> NotificationUtil.showError(result.getMessage());
                    case INVALID_INPUT -> {
                        LOG.trace("Invalid input, showing warning");
                        NotificationUtil.showWarning(result.getMessage());
                    }
                    default -> {
                        LOG.errorf("Unknown authentication result status: %s", LogUtil.safe(result.getStatus()));
                        NotificationUtil.showError("Unknown error occurred");
                    }
                }

            } catch (final Exception ex) {
                LOG.error("Exception during authentication", ex);
                NotificationUtil.showError("An unexpected error occurred. Please try again.");
            } finally {
                loginButton.setEnabled(true);
                loginButton.setText("Log in");
            }
        });

        loginButton.addThemeVariants(ButtonVariant.PRIMARY);
        loginButton.addClickShortcut(Key.ENTER);
        loginButton.setWidthFull();
        loginButton.getStyle().set("margin-top", "var(--vaadin-gap-m)");

        card.add(accentBar, title, usernameField, passwordField, loginButton);
        this.add(card);

        usernameField.focus();
    }
}
