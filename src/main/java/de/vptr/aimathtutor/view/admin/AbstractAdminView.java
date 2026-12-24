package de.vptr.aimathtutor.view.admin;

import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.binder.Binder;
import com.vaadin.flow.data.binder.Setter;
import com.vaadin.flow.function.ValueProvider;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.AfterNavigationObserver;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;

import de.vptr.aimathtutor.dto.Permission;
import de.vptr.aimathtutor.dto.UserRankViewDto;
import de.vptr.aimathtutor.service.UserRankService;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.util.AsyncDataLoader;
import de.vptr.aimathtutor.util.NotificationUtil;
import de.vptr.aimathtutor.util.VisibleTextUtil;
import de.vptr.aimathtutor.view.LoginView;

/**
 * Abstract base class for admin views providing standardized authentication and authorization checks.
 *
 * <p>
 * Subclasses should call {@code super.beforeEnter(event)} at the start of their own {@code beforeEnter} override, or
 * rely on the default behaviour which verifies the user is authenticated and authorised before initialising the view.
 * </p>
 *
 * <p>
 * The router may reuse an instance for a navigation to the same route: {@code beforeEnter} then builds the UI again,
 * but {@code onAttach} does not run. A view therefore starts its data loads in {@link #loadData()}, which runs after
 * every navigation.
 * </p>
 */
public abstract class AbstractAdminView extends VerticalLayout implements BeforeEnterObserver, AfterNavigationObserver {

    private static final Logger LOG = Logger.getLogger(AbstractAdminView.class);

    @Inject
    protected transient AuthService authService;

    @Inject
    protected transient UserRankService userRankService;

    /**
     * The signed-in user's rank, as {@link #isAuthOk} loaded it for this navigation; null before that, after
     * deserialization, or if they have none. A null value fails closed: {@link #isAuthorized()} refuses it and views
     * offer no permission-gated control. It decides which controls a view offers; the services still check every
     * action.
     */
    @Nullable
    protected transient UserRankViewDto callerRank;

    /** How many loads of the view's list have started; see {@link #ifLatest}. */
    private int listLoads;

    /**
     * The permissions the signed-in user's rank holds, which cap what a view offers; empty before {@link #callerRank}
     * is loaded or if they have no rank, so a view offers nothing it cannot confirm.
     *
     * @return the caller's permissions, never null
     */
    protected Set<Permission> callerPermissions() {
        return this.callerRank == null ? Set.of() : this.callerRank.granted();
    }

    /**
     * Performs authentication and authorization checks before the view is shown. Redirects unauthenticated users to the
     * login page and unauthorised users to the home page. If authorized, triggers the {@link #onBeforeEnter} hook and
     * {@link #buildUi()}, on a reused instance as well as a new one.
     *
     * @param event
     *            the before-enter navigation event
     */
    @Override
    public void beforeEnter(final BeforeEnterEvent event) {
        if (this.isAuthOk(event)) {
            this.onBeforeEnter(event);
            this.buildUi();
        }
    }

    /**
     * Hook for subclasses to perform logic before UI construction (e.g. extracting route parameters).
     *
     * @param event
     *            the before-enter navigation event
     */
    protected void onBeforeEnter(final BeforeEnterEvent event) {
        LOG.tracef("Entering admin view: %s", this.getClass().getSimpleName());
    }

    /**
     * Constructs the UI for this admin view. Called automatically by {@link #beforeEnter(BeforeEnterEvent)} after
     * security checks pass.
     */
    protected abstract void buildUi();

    /**
     * Starts the view's data loads. It runs after every navigation to the view, also one that reuses the instance
     * (where {@code onAttach} does not run again). A view must not start its page's load in {@code onAttach} or
     * {@link #buildUi()}.
     */
    protected abstract void loadData();

    @Override
    public final void afterNavigation(final AfterNavigationEvent event) {
        this.loadData();
    }

    /**
     * Checks authentication and authorization. Returns {@code true} if the user may proceed, otherwise forwards the
     * navigation and returns {@code false}.
     *
     * <p>
     * Subclasses overriding {@code beforeEnter} should call this method and return early when it yields {@code false}:
     * </p>
     *
     * <pre>
     * if (!isAuthOk(event)) {
     *     return;
     * }
     * </pre>
     *
     * @param event
     *            the before-enter navigation event
     * @return true if the user is authenticated and authorised
     */
    protected boolean isAuthOk(final BeforeEnterEvent event) {
        if (!this.authService.isAuthenticated()) {
            event.forwardTo(LoginView.class);
            return false;
        }
        this.refreshCallerRank();
        if (!this.isAuthorized()) {
            event.forwardTo("");
            return false;
        }
        return true;
    }

    /**
     * Determines whether the current user is authorised to access this admin view. The default implementation requires
     * {@code has(Permission.ADMIN_VIEW)} on the user's rank, which {@link #isAuthOk} has loaded into
     * {@link #callerRank} (once per navigation).
     *
     * <p>
     * Subclasses with different permission requirements (e.g. {@link AdminConfigView}) can override this method.
     * </p>
     *
     * @return true if the user is authorised, false otherwise
     */
    protected boolean isAuthorized() {
        return this.callerRank != null && this.callerRank.has(Permission.ADMIN_VIEW);
    }

    /**
     * Re-reads the signed-in user's rank into {@link #callerRank}. Call it on the UI thread only: the rank comes from
     * the {@code VaadinSession}, which a worker thread cannot see (it would read null and disable every action).
     *
     * @return the caller's rank, or null if there is none
     */
    @Nullable
    protected UserRankViewDto refreshCallerRank() {
        this.callerRank = this.userRankService.getCurrentUserRank();
        return this.callerRank;
    }

    /**
     * Creates a required "Name" field bound to the given binder, refusing a name that displays as blank.
     *
     * @param <T>
     *            the bound bean type
     * @param binder
     *            the dialog's binder
     * @param getter
     *            reads the name from the bean
     * @param setter
     *            writes the name to the bean
     * @return the bound name field
     */
    protected static <T> TextField createNameField(final Binder<T> binder, final ValueProvider<T, String> getter,
            final Setter<T, String> setter) {
        final var nameField = new TextField("Name");
        nameField.setRequired(true);
        nameField.setInvalid(false); // Clear any previous validation state
        binder.forField(nameField).withValidator(value -> !VisibleTextUtil.displaysAsBlank(value), "Name is required")
                .bind(getter, setter);
        return nameField;
    }

    /**
     * Writes a dialog's form into its bean if every field is valid; otherwise writes nothing, so the fields show what
     * to correct, and says so.
     *
     * @param <T>
     *            the bound bean type
     * @param binder
     *            the dialog's binder
     * @param bean
     *            the bean to write into
     * @return true if the form was written, false if it was not valid
     */
    protected static <T> boolean writeForm(final Binder<T> binder, final T bean) {
        if (binder.writeBeanIfValid(bean)) {
            return true;
        }
        NotificationUtil.showError("Please check the form for errors");
        return false;
    }

    /**
     * Wraps the display of the view's list, so that a result is dropped once a later load of the list has started. Call
     * it when a load starts.
     *
     * @param <T>
     *            the result type
     * @param show
     *            shows a result
     * @return the callback for the load
     */
    protected <T> Consumer<T> ifLatest(final Consumer<T> show) {
        final var load = ++this.listLoads;
        return result -> {
            if (load == this.listLoads) {
                show.accept(result);
            }
        };
    }

    /**
     * Runs a search of the view's list through {@link AsyncDataLoader}, with the search button disabled and labelled
     * "Searching..." until the search succeeds or fails, then restores the button's own label. A result is dropped once
     * a later load of the list has started; see {@link #ifLatest}.
     *
     * @param <T>
     *            the search result type
     * @param searchButton
     *            the button that started the search
     * @param search
     *            the blocking search call
     * @param onSuccess
     *            applies the result on the UI thread
     * @param errorMessage
     *            the message shown when the search fails
     */
    protected <T> void loadSearch(final Button searchButton, final Supplier<T> search, final Consumer<T> onSuccess,
            final String errorMessage) {
        final var label = searchButton.getText();
        searchButton.setEnabled(false);
        searchButton.setText("Searching...");
        final Runnable reset = () -> {
            searchButton.setEnabled(true);
            searchButton.setText(label);
        };
        final var show = this.ifLatest(onSuccess);
        AsyncDataLoader.load(search, this, result -> {
            reset.run();
            show.accept(result);
        }, reset, errorMessage);
    }
}
