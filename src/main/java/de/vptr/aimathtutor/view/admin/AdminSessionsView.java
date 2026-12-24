package de.vptr.aimathtutor.view.admin;

import java.util.List;

import jakarta.annotation.Nullable;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import de.vptr.aimathtutor.dto.ActivityFilter;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.dto.StudentSessionViewDto;
import de.vptr.aimathtutor.util.AppStyles;

/**
 * Admin view for displaying all student sessions with filtering and detail options. Shows session information including
 * student, exercise, duration, and completion status.
 */
@Route(value = "admin/sessions", layout = AdminMainLayout.class)
@PageTitle("Student Sessions - AI Math Tutor")
@SuppressWarnings("NullAway")
public class AdminSessionsView extends AbstractActivityView<StudentSessionViewDto> {

    /**
     * Constructs the AdminSessionsView.
     */
    public AdminSessionsView() {
        super("Student Sessions", "Search by student or exercise...", "Search Sessions",
                "Failed to load sessions. Please try again.");
    }

    @Override
    protected Grid<StudentSessionViewDto> createGrid() {
        final var grid = new Grid<>(StudentSessionViewDto.class, false);

        // Make the username column clickable like a hyperlink
        grid.addComponentColumn(session -> {
            final var usernameSpan = new Span(session.username);
            usernameSpan.addClassName(AppStyles.GRID_LINK);
            usernameSpan.addClickListener(ignored -> UI.getCurrent().navigate("admin/session/" + session.sessionId));
            return usernameSpan;
        }).setHeader("Student").setFlexGrow(1);

        grid.addColumn(session -> session.exerciseTitle).setHeader("Exercise").setFlexGrow(1);

        grid.addColumn(session -> this.dateTimeFormatter.formatDateTime(session.startTime)).setHeader("Start Time")
                .setWidth("180px").setFlexGrow(0);

        grid.addColumn(StudentSessionViewDto::getFormattedDuration).setHeader("Duration").setFlexGrow(0);

        grid.addColumn(session -> session.completed ? "✓" : "✗").setHeader("Completed").setFlexGrow(0);
        return grid;
    }

    @Override
    protected List<StudentSessionViewDto> query(@Nullable final SessionCredentials credentials,
            final ActivityFilter filter) {
        return this.analyticsService.getSessions(credentials, filter);
    }
}
