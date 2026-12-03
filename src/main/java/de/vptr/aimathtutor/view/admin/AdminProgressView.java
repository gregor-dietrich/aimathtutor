package de.vptr.aimathtutor.view.admin;

import java.time.LocalDateTime;
import java.time.LocalTime;

import jakarta.inject.Inject;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.datepicker.DatePicker;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.function.ValueProvider;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import de.vptr.aimathtutor.dto.StudentProgressSummaryDto;
import de.vptr.aimathtutor.service.AnalyticsService;
import de.vptr.aimathtutor.util.AdminSearchLayoutFactory;
import de.vptr.aimathtutor.util.AsyncDataLoader;
import de.vptr.aimathtutor.util.DateTimeFormatterUtil;

/**
 * Admin view for displaying student progress summaries. Shows aggregate statistics for all students including
 * completion rates, success rates, and activity.
 */
@Route(value = "admin/progress", layout = AdminMainLayout.class)
@PageTitle("Student Progress - AI Math Tutor")
@SuppressWarnings("NullAway")
public class AdminProgressView extends AbstractAdminView {

    @Inject
    private transient AnalyticsService analyticsService;

    @Inject
    private transient DateTimeFormatterUtil dateTimeFormatter;

    private Grid<StudentProgressSummaryDto> grid;
    private TextField searchField;
    private DatePicker startDatePicker;
    private DatePicker endDatePicker;
    private HorizontalLayout buttonLayout;

    /**
     * Constructs the AdminProgressView with full size and padding.
     */
    public AdminProgressView() {
        this.setSizeFull();
        this.setPadding(true);
        this.setSpacing(true);
    }

    @Override
    protected void onAttach(final AttachEvent event) {
        super.onAttach(event);
        this.loadProgressData();
    }

    @Override
    protected void buildUi() {
        this.removeAll();

        // Title
        final var title = new H2("Student Progress");
        this.add(title);

        // Search layout
        final var searchLayout = this.createSearchLayout();
        this.add(searchLayout);

        // Button layout
        this.add(this.buttonLayout);

        // Create grid
        this.grid = new Grid<>(StudentProgressSummaryDto.class, false);
        this.grid.addThemeVariants(GridVariant.ROW_STRIPES);
        this.grid.setSizeFull();

        // Configure columns
        this.grid.addColumn(progress -> progress.username).setHeader("Student").setFlexGrow(1);

        this.grid.addColumn(progress -> progress.totalSessions).setHeader("Sessions").setFlexGrow(0);

        this.grid.addColumn(progress -> progress.completedSessions).setHeader("Completed").setFlexGrow(0);

        this.grid.addColumn(
                (ValueProvider<StudentProgressSummaryDto, ?>) StudentProgressSummaryDto::getCompletionRatePercentage)
                .setHeader("Completion Rate").setFlexGrow(1);

        this.grid.addColumn(progress -> progress.totalProblems).setHeader("Problems").setFlexGrow(0);

        this.grid.addColumn(
                (ValueProvider<StudentProgressSummaryDto, ?>) StudentProgressSummaryDto::getSuccessRatePercentage)
                .setHeader("Success Rate").setFlexGrow(1);

        this.grid.addColumn(progress -> progress.hintsUsed).setHeader("Hints Used").setFlexGrow(0);

        this.grid.addColumn(
                (ValueProvider<StudentProgressSummaryDto, ?>) StudentProgressSummaryDto::getFormattedAverageActions)
                .setHeader("Avg Actions/Problem").setFlexGrow(1);

        this.grid.addColumn(progress -> this.dateTimeFormatter.formatDateTime(progress.lastActivity))
                .setHeader("Last Activity").setWidth("180px").setFlexGrow(0);

        this.add(this.grid);
    }

    /**
     * Create the search layout including date filters and reset button.
     *
     * @return the constructed SearchLayout
     */
    private HorizontalLayout createSearchLayout() {
        final var components = new AdminSearchLayoutFactory.Components();
        final var searchLayout = AdminSearchLayoutFactory.create(this::loadProgressData, this::searchStudents,
                "Search by username or email...", "Search Students", this::filterByDateRange, this::resetFilters,
                this::loadProgressData, components);
        this.searchField = components.searchField;
        this.startDatePicker = components.startDatePicker;
        this.endDatePicker = components.endDatePicker;
        this.buttonLayout = components.buttonLayout;
        return searchLayout;
    }

    /**
     * Searches students by a username substring, or by a whole email address for a term containing {@code @}, and
     * updates the grid with the results. The search runs in the database.
     */
    private void searchStudents() {
        final String searchTerm = this.searchField.getValue();
        if (searchTerm == null || searchTerm.isBlank()) {
            this.loadProgressData();
            return;
        }

        final var credentials = this.authService.currentSessionCredentials();
        AsyncDataLoader.load(
                () -> this.analyticsService.getUsersProgressSummaryByUsernameSearch(credentials, searchTerm), this,
                progress -> this.grid.setItems(progress),
                "An error occurred while searching students. Please try again.");
    }

    /**
     * Load aggregated progress data asynchronously and populate the grid.
     */
    private void loadProgressData() {
        final var credentials = this.authService.currentSessionCredentials();
        AsyncDataLoader.load(() -> this.analyticsService.getAllUsersProgressSummary(credentials), this,
                progressData -> {
                    this.grid.setItems(progressData);
                }, "Failed to load progress data");
    }

    /**
     * Filter the progress data by the selected start and end date. Pushes date range filtering to the database.
     */
    private void filterByDateRange() {
        final var startDate = this.startDatePicker.getValue();
        final var endDate = this.endDatePicker.getValue();

        if (startDate == null && endDate == null) {
            this.loadProgressData();
            return;
        }

        final var startDateTime = startDate != null ? startDate.atStartOfDay() : LocalDateTime.of(1970, 1, 1, 0, 0);
        final var endDateTime =
                endDate != null ? endDate.atTime(LocalTime.MAX) : LocalDateTime.of(2099, 12, 31, 23, 59, 59);

        final var credentials = this.authService.currentSessionCredentials();
        AsyncDataLoader.load(
                () -> this.analyticsService.getUsersProgressSummaryByDateRange(credentials, startDateTime, endDateTime),
                this, progress -> this.grid.setItems(progress),
                "An error occurred while filtering by date range. Please try again.");
    }

    private void resetFilters() {
        this.searchField.clear();
        this.startDatePicker.clear();
        this.endDatePicker.clear();
        this.loadProgressData();
    }
}
