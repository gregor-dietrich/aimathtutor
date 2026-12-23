package de.vptr.aimathtutor.view.admin;

import java.util.List;

import jakarta.annotation.Nullable;

import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.function.ValueProvider;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import de.vptr.aimathtutor.dto.ActivityFilter;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.dto.StudentProgressSummaryDto;

/**
 * Admin view for displaying student progress summaries. Shows aggregate statistics for all students including
 * completion rates, success rates, and activity.
 */
@Route(value = "admin/progress", layout = AdminMainLayout.class)
@PageTitle("Student Progress - AI Math Tutor")
@SuppressWarnings("NullAway")
public class AdminProgressView extends AbstractActivityView<StudentProgressSummaryDto> {

    /**
     * Constructs the AdminProgressView.
     */
    public AdminProgressView() {
        super("Student Progress", "Search by username or full email...", "Search Students",
                "Failed to load progress data. Please try again.");
    }

    @Override
    protected Grid<StudentProgressSummaryDto> createGrid() {
        final var grid = new Grid<>(StudentProgressSummaryDto.class, false);

        grid.addColumn(progress -> progress.username).setHeader("Student").setFlexGrow(1);

        grid.addColumn(progress -> progress.totalSessions).setHeader("Sessions").setFlexGrow(0);

        grid.addColumn(progress -> progress.completedSessions).setHeader("Completed").setFlexGrow(0);

        grid.addColumn(
                (ValueProvider<StudentProgressSummaryDto, ?>) StudentProgressSummaryDto::getCompletionRatePercentage)
                .setHeader("Completion Rate").setFlexGrow(1);

        grid.addColumn(progress -> progress.totalProblems).setHeader("Problems").setFlexGrow(0);

        grid.addColumn(
                (ValueProvider<StudentProgressSummaryDto, ?>) StudentProgressSummaryDto::getSuccessRatePercentage)
                .setHeader("Success Rate").setFlexGrow(1);

        grid.addColumn(progress -> progress.hintsUsed).setHeader("Hints Used").setFlexGrow(0);

        grid.addColumn(
                (ValueProvider<StudentProgressSummaryDto, ?>) StudentProgressSummaryDto::getFormattedAverageActions)
                .setHeader("Avg Actions/Problem").setFlexGrow(1);

        grid.addColumn(progress -> this.dateTimeFormatter.formatDateTime(progress.lastActivity))
                .setHeader("Last Activity").setWidth("180px").setFlexGrow(0);
        return grid;
    }

    @Override
    protected List<StudentProgressSummaryDto> query(@Nullable final SessionCredentials credentials,
            final ActivityFilter filter) {
        return this.analyticsService.getProgressSummaries(credentials, filter);
    }
}
