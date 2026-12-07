package de.vptr.aimathtutor.view.admin;

import java.util.ArrayList;
import java.util.List;

import jakarta.inject.Inject;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.badge.Badge;
import com.vaadin.flow.component.badge.BadgeVariant;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import de.vptr.aimathtutor.component.GlassAccentBar;
import de.vptr.aimathtutor.component.dashboard.DashboardKpiCard;
import de.vptr.aimathtutor.dto.AiInteractionViewDto;
import de.vptr.aimathtutor.dto.StudentSessionViewDto;
import de.vptr.aimathtutor.service.AnalyticsService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.AppStyles;
import de.vptr.aimathtutor.util.AsyncDataLoader;
import de.vptr.aimathtutor.util.DateTimeFormatterUtil;
import de.vptr.aimathtutor.util.NotificationUtil;

/**
 * Admin view for displaying detailed information about a specific student session.
 */
@Route(value = "admin/session/:sessionId", layout = AdminMainLayout.class)
@PageTitle("Session Details - AI Math Tutor")
@SuppressWarnings("NullAway")
public class AdminSessionView extends AbstractAdminView {

    @Inject
    private transient AnalyticsService analyticsService;

    @Inject
    private transient DateTimeFormatterUtil dateTimeFormatter;

    private transient String sessionId;
    private transient StudentSessionViewDto session;

    private transient Span headerSubtitle;
    private transient Badge statusBadge;

    private transient DashboardKpiCard actionsCard;
    private transient DashboardKpiCard correctActionsCard;
    private transient DashboardKpiCard successRateCard;
    private transient DashboardKpiCard hintsCard;

    private transient DashboardKpiCard studentCard;
    private transient DashboardKpiCard exerciseCard;
    private transient DashboardKpiCard startTimeCard;
    private transient DashboardKpiCard endTimeCard;

    private transient DashboardKpiCard finalExpressionCard;

    private transient Grid<AiInteractionViewDto> interactionsGrid;
    private transient Button loadMoreButton;
    private transient int lastLoadedPage;
    private transient int buildId;

    /**
     * Constructs the AdminSessionView with scrollable full-width layout.
     */
    public AdminSessionView() {
        this.setWidthFull();
        this.setPadding(true);
        this.setSpacing(true);
        this.getStyle().set("overflow-y", "auto");
    }

    @Override
    protected void onBeforeEnter(final BeforeEnterEvent event) {
        this.sessionId = event.getRouteParameters().get("sessionId").orElse(null);

        if (this.sessionId == null) {
            event.forwardTo(AdminSessionsView.class);
        }
    }

    @Override
    protected void onAttach(final AttachEvent event) {
        super.onAttach(event);
        // Loads on attach only. The router reuses this instance for another session's URL without attaching it again,
        // and the page then stays on "Loading"; no link leads from one session's page to another's.
        this.loadSessionDetails();
    }

    @Override
    protected void buildUi() {
        // A load started for the page this replaces finds another buildId and drops its result
        this.buildId++;
        this.removeAll();

        // Header
        final var title = new H2("Session Details");
        title.addClassName(AppStyles.PAGE_TITLE);
        title.getStyle().set("display", "inline");

        this.statusBadge = new Badge("Loading");
        this.statusBadge.addThemeVariants(BadgeVariant.CONTRAST);

        final var titleRow = new Div(title, this.statusBadge);
        titleRow.getStyle().set("display", "flex").set("align-items", "center").set("gap", "12px").set("margin-bottom",
                "4px");
        this.add(titleRow);

        this.headerSubtitle = new Span("Loading session information...");
        this.headerSubtitle.addClassName(AppStyles.PAGE_SUBTITLE);
        this.add(this.headerSubtitle);

        // Row 1: stats KPI cards
        this.actionsCard = new DashboardKpiCard("Total Actions", "—");
        this.correctActionsCard = new DashboardKpiCard("Correct Actions", "—");
        this.successRateCard = new DashboardKpiCard("Success Rate", "—");
        this.hintsCard = new DashboardKpiCard("Hints Used", "—");

        final var statsRow = new Div(this.actionsCard, this.correctActionsCard, this.successRateCard, this.hintsCard);
        statsRow.setWidthFull();
        statsRow.getStyle().set("display", "grid").set("grid-template-columns", "repeat(4, 1fr)").set("gap", "14px");
        this.add(statsRow);

        // Row 2: session context KPI cards
        this.studentCard = new DashboardKpiCard("Student", "—");
        this.exerciseCard = new DashboardKpiCard("Exercise", "—");
        this.startTimeCard = new DashboardKpiCard("Start Time", "—");
        this.endTimeCard = new DashboardKpiCard("End Time", "—");

        final var contextRow = new Div(this.studentCard, this.exerciseCard, this.startTimeCard, this.endTimeCard);
        contextRow.setWidthFull();
        contextRow.getStyle().set("display", "grid").set("grid-template-columns", "repeat(4, 1fr)").set("gap", "14px");
        this.add(contextRow);

        // Row 3: final expression (single full-width card)
        this.finalExpressionCard = new DashboardKpiCard("Final Expression", "—");
        this.finalExpressionCard.scrollLongValue();
        final var expressionRow = new Div(this.finalExpressionCard);
        expressionRow.setWidthFull();
        this.add(expressionRow);

        this.add(this.buildGridCard());
    }

    private VerticalLayout buildGridCard() {
        final var card = new VerticalLayout();
        card.setPadding(false);
        card.setSpacing(false);
        card.setWidthFull();
        card.addClassNames(AppStyles.GLASS_CARD, AppStyles.LIFT_ON_HOVER);
        card.getStyle().set("overflow", "hidden");

        final var accentBar = new GlassAccentBar();
        final var cardTitle = new Span("Interactions & Feedback");
        cardTitle.addClassName(AppStyles.CARD_TITLE);
        cardTitle.getStyle().set("padding", "12px 16px 4px");

        this.interactionsGrid = new Grid<>(AiInteractionViewDto.class, false);
        this.interactionsGrid.addThemeVariants(GridVariant.ROW_STRIPES);
        this.interactionsGrid.setWidthFull();
        this.interactionsGrid.getStyle().set("padding", "0 8px 8px");

        this.interactionsGrid.addColumn(interaction -> this.dateTimeFormatter.formatDateTime(interaction.created))
                .setHeader("Time").setFlexGrow(0).setWidth(AppConstants.GRID_ACTION_WIDTH);

        this.interactionsGrid.addColumn(interaction -> {
            if (interaction.studentMessage != null && !interaction.studentMessage.isEmpty()) {
                return "Student";
            } else if (interaction.feedbackMessage != null && !interaction.feedbackMessage.isEmpty()) {
                return "AI Tutor";
            }
            return "Event";
        }).setHeader("Source").setFlexGrow(0).setWidth("100px");

        this.interactionsGrid.addColumn(interaction -> {
            if (interaction.studentMessage != null && !interaction.studentMessage.isEmpty()) {
                return interaction.studentMessage;
            } else if (interaction.feedbackMessage != null && !interaction.feedbackMessage.isEmpty()) {
                return interaction.feedbackMessage;
            } else if (interaction.expressionBefore != null && interaction.expressionAfter != null) {
                return interaction.expressionBefore + " → " + interaction.expressionAfter;
            }
            return "";
        }).setHeader("Message").setFlexGrow(2);

        this.interactionsGrid.addColumn(interaction -> interaction.feedbackType != null ? interaction.feedbackType : "")
                .setHeader("Feedback Type").setFlexGrow(0).setWidth("100px");

        this.loadMoreButton = new Button("Load More Interactions");
        this.loadMoreButton.setDisableOnClick(true);
        this.loadMoreButton.setVisible(false);
        this.loadMoreButton.getStyle().set("margin", "0 var(--vaadin-gap-s) var(--vaadin-gap-s)");
        this.loadMoreButton.addClickListener(e -> this.loadMoreInteractions());

        card.add(accentBar, cardTitle, this.interactionsGrid, this.loadMoreButton);
        return card;
    }

    private void loadSessionDetails() {
        final var credentials = this.authService.currentSessionCredentials();
        final var id = this.sessionId;
        final var build = this.buildId;
        AsyncDataLoader.load(() -> {
            this.session = this.analyticsService.getSessionBySessionId(credentials, id);
            if (this.session == null) {
                return null;
            }
            return this.analyticsService.getAiInteractionsBySession(credentials, id, 0, AppConstants.DEFAULT_PAGE_SIZE);
        }, this, interactions -> {
            if (build != this.buildId) {
                return;
            }
            if (interactions == null) {
                NotificationUtil.showError("Session not found");
                this.getUI().ifPresent(ui -> ui.navigate(AdminSessionsView.class));
                return;
            }
            this.updateSessionInfo();
            this.updateInteractionsGrid(interactions);
        }, "Failed to load session details");
    }

    private void updateSessionInfo() {
        if (this.session == null) {
            return;
        }

        this.updateHeader(this.session);
        this.updateMetricCards(this.session);
        this.updateDetailCards(this.session);
    }

    private void updateHeader(final StudentSessionViewDto session) {
        final var duration = session.getFormattedDuration() != null ? session.getFormattedDuration() : "N/A";
        this.headerSubtitle.setText("(" + duration + ") Session ID: " + session.sessionId);

        this.statusBadge.setText(session.completed ? "Completed" : "In Progress");
        this.statusBadge.removeThemeVariants(BadgeVariant.SUCCESS, BadgeVariant.CONTRAST);
        this.statusBadge.addThemeVariants(session.completed ? BadgeVariant.SUCCESS : BadgeVariant.CONTRAST);
    }

    private void updateMetricCards(final StudentSessionViewDto session) {
        this.actionsCard.setValue(String.valueOf(session.actionsCount));
        this.correctActionsCard.setValue(String.valueOf(session.correctActions));
        this.successRateCard.setValue(session.getSuccessRatePercentage());
        this.hintsCard.setValue(String.valueOf(session.hintsUsed));
    }

    private void updateDetailCards(final StudentSessionViewDto session) {
        this.studentCard.setValue(session.username != null ? session.username : "N/A");
        this.exerciseCard.setValue(session.exerciseTitle != null ? session.exerciseTitle : "N/A");
        this.startTimeCard
                .setValue(session.startTime != null ? this.dateTimeFormatter.formatDateTime(session.startTime) : "N/A");
        this.endTimeCard.setValue(
                session.endTime != null ? this.dateTimeFormatter.formatDateTime(session.endTime) : "In Progress");
        this.finalExpressionCard.setValue(session.finalExpression != null ? session.finalExpression : "—");
    }

    private void updateInteractionsGrid(final List<AiInteractionViewDto> interactions) {
        this.interactionsGrid.setItems(new ArrayList<>(interactions));
        this.showLoaded(0, interactions.size());
    }

    private void loadMoreInteractions() {
        final var credentials = this.authService.currentSessionCredentials();
        final var page = this.lastLoadedPage + 1;
        final var id = this.sessionId;
        final var build = this.buildId;
        AsyncDataLoader.load(() -> this.analyticsService.getAiInteractionsBySession(credentials, id, page,
                AppConstants.DEFAULT_PAGE_SIZE), this, interactions -> {
                    if (build != this.buildId) {
                        return;
                    }
                    this.interactionsGrid.getListDataView().addItems(interactions);
                    this.showLoaded(page, interactions.size());
                }, () -> this.loadMoreButton.setEnabled(true), "Failed to load more interactions");
    }

    private void showLoaded(final int page, final int pageSize) {
        this.lastLoadedPage = page;
        this.loadMoreButton.setEnabled(true);
        this.loadMoreButton.setVisible(pageSize >= AppConstants.DEFAULT_PAGE_SIZE);
    }
}
