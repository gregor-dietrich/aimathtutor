package de.vptr.aimathtutor.view.admin;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;

import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;

import de.vptr.aimathtutor.component.button.RefreshButton;
import de.vptr.aimathtutor.component.layout.ActivityFilterLayout;
import de.vptr.aimathtutor.dto.ActivityFilter;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.service.AnalyticsService;
import de.vptr.aimathtutor.util.AsyncDataLoader;
import de.vptr.aimathtutor.util.DateTimeFormatterUtil;

/**
 * An admin list of student activity: a heading, the filter row, a refresh button and a grid of what meets the filters.
 *
 * @param <T>
 *            the listed row type
 */
public abstract class AbstractActivityView<T> extends AbstractAdminView {

    @Inject
    protected transient AnalyticsService analyticsService;

    @Inject
    protected transient DateTimeFormatterUtil dateTimeFormatter;

    private final String title;
    private final String searchPlaceholder;
    private final String searchTooltip;
    private final String loadError;

    @Nullable
    private Grid<T> grid;
    @Nullable
    private ActivityFilterLayout filterLayout;

    /**
     * Constructs the view with full size and padding.
     *
     * @param title
     *            the heading
     * @param searchPlaceholder
     *            the placeholder of the search field
     * @param searchTooltip
     *            the tooltip of the search button
     * @param loadError
     *            the message shown when a load fails
     */
    protected AbstractActivityView(final String title, final String searchPlaceholder, final String searchTooltip,
            final String loadError) {
        this.title = title;
        this.searchPlaceholder = searchPlaceholder;
        this.searchTooltip = searchTooltip;
        this.loadError = loadError;
        this.setSizeFull();
        this.setPadding(true);
        this.setSpacing(true);
    }

    /**
     * Creates the grid with its columns.
     *
     * @return the grid
     */
    protected abstract Grid<T> createGrid();

    /**
     * Reads the rows that meet the filter. Runs off the UI thread.
     *
     * @param credentials
     *            the credentials of the calling session, or null without one
     * @param filter
     *            the conditions
     * @return the rows
     */
    protected abstract List<T> query(@Nullable SessionCredentials credentials, ActivityFilter filter);

    @Override
    protected void loadData() {
        this.applyFilters();
    }

    @Override
    protected void buildUi() {
        this.removeAll();

        final var filters = new ActivityFilterLayout(this.searchPlaceholder, this.searchTooltip, this::searchActivity,
                this::applyFilters);
        final var rows = this.createGrid();
        rows.addThemeVariants(GridVariant.ROW_STRIPES);
        rows.setSizeFull();
        this.filterLayout = filters;
        this.grid = rows;

        this.add(new H2(this.title), filters, new HorizontalLayout(new RefreshButton(ignored -> this.applyFilters())),
                rows);
    }

    /** Loads what meets the conditions of all filled filter fields. */
    private void applyFilters() {
        final var query = this.readQuery();
        if (query != null) {
            AsyncDataLoader.load(query, this, this.ifLatest(Objects.requireNonNull(this.grid)::setItems),
                    this.loadError);
        }
    }

    private void searchActivity() {
        final var query = this.readQuery();
        if (query != null) {
            this.loadSearch(Objects.requireNonNull(this.filterLayout).getButton(), query,
                    Objects.requireNonNull(this.grid)::setItems, this.loadError);
        }
    }

    /** The query for the filled filter fields, or null if they are refused (warning shown). */
    @Nullable
    private Supplier<List<T>> readQuery() {
        final var filter = Objects.requireNonNull(this.filterLayout).readFilter();
        final var credentials = this.authService.currentSessionCredentials();
        return filter == null ? null : () -> this.query(credentials, filter);
    }
}
