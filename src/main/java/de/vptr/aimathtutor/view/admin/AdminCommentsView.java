package de.vptr.aimathtutor.view.admin;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.datepicker.DatePicker;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.select.Select;
import com.vaadin.flow.component.textfield.IntegerField;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.binder.Binder;
import com.vaadin.flow.data.binder.ValidationException;
import com.vaadin.flow.function.SerializableFunction;
import com.vaadin.flow.function.SerializablePredicate;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.Route;

import de.vptr.aimathtutor.component.button.DeleteButton;
import de.vptr.aimathtutor.component.button.EditButton;
import de.vptr.aimathtutor.component.button.HideButton;
import de.vptr.aimathtutor.component.button.RefreshButton;
import de.vptr.aimathtutor.component.button.RestoreButton;
import de.vptr.aimathtutor.component.button.ShowButton;
import de.vptr.aimathtutor.component.dialog.FormDialog;
import de.vptr.aimathtutor.component.layout.DateFilterLayout;
import de.vptr.aimathtutor.component.layout.IntegerFilterLayout;
import de.vptr.aimathtutor.component.layout.SearchLayout;
import de.vptr.aimathtutor.dto.CommentDto;
import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.dto.CommentViewDto;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.service.ExerciseService;
import de.vptr.aimathtutor.service.comment.CommentService;
import de.vptr.aimathtutor.util.AdminFilterUtil;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.AppStyles;
import de.vptr.aimathtutor.util.AsyncDataLoader;
import de.vptr.aimathtutor.util.DateTimeFormatterUtil;
import de.vptr.aimathtutor.util.LogUtil;
import de.vptr.aimathtutor.util.NotificationUtil;
import de.vptr.aimathtutor.util.ServiceRejectionUtil;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

/**
 * Administrative view for managing comments. Provides search, filtering, editing and moderation tools for
 * administrators.
 */
@Route(value = "admin/comments", layout = AdminMainLayout.class)
@SuppressWarnings("NullAway")
@SuppressFBWarnings(value = { "NP_NULL_ON_SOME_PATH", "NP_NULL_PARAM_DEREF" },
        justification = "Vaadin lifecycle: fields are built before these methods run")
public class AdminCommentsView extends AbstractAdminView {

    private static final Logger LOG = Logger.getLogger(AdminCommentsView.class);
    private static final String LOAD_ERROR = "Failed to load comments. Please try again.";
    private static final String FILTER_ERROR = "An error occurred while filtering comments. Please try again.";

    @Inject
    private transient CommentService commentService;
    @Inject
    private transient ExerciseService exerciseService;
    @Inject
    private transient DateTimeFormatterUtil dateTimeFormatter;

    @Nullable
    private Grid<CommentViewDto> grid;
    @Nullable
    private TextField searchField;
    @Nullable
    private Button searchButton;
    @Nullable
    private DatePicker startDatePicker;
    @Nullable
    private DatePicker endDatePicker;
    @Nullable
    private IntegerField userIdField;
    @Nullable
    private IntegerField exerciseIdField;
    @Nullable
    private Select<String> statusFilterSelect;
    @Nullable
    private IntegerField flagsFilterField;

    @Nullable
    private Dialog commentDialog;
    @Nullable
    private Binder<CommentDto> binder;
    @Nullable
    private transient CommentDto currentComment;

    @Nullable
    private transient String queryExercisePublicId;

    /** The query that produced the grid's rows, re-run after a write so the list keeps its filter. */
    private SerializableFunction<SessionCredentials, List<CommentViewDto>> currentQuery =
            credentials -> this.commentService.getAllComments(credentials);

    /**
     * Construct the admin comments view and initialize layout properties.
     */
    public AdminCommentsView() {
        this.setSizeFull();
        this.setPadding(true);
        this.setSpacing(true);
    }

    /**
     * Hook invoked before entering the view. Extracts query parameters.
     */
    @Override
    protected void onBeforeEnter(final BeforeEnterEvent event) {
        // If navigated with an exerciseId query parameter, store it for onAttach
        final var params = event.getLocation().getQueryParameters().getParameters();
        if (params.containsKey("exerciseId")) {
            this.queryExercisePublicId = params.get("exerciseId").get(0);
        }
    }

    @Override
    protected void onAttach(final AttachEvent event) {
        super.onAttach(event);
        final var publicId = this.queryExercisePublicId;
        if (publicId != null && !publicId.isBlank()) {
            this.loadComments(credentials -> {
                final var exercise = this.exerciseService.findByPublicId(publicId).orElse(null);
                if (exercise == null) {
                    return Collections.<CommentViewDto>emptyList();
                }
                return this.commentService.findByExerciseId(credentials, exercise.id);
            }, LOAD_ERROR);
            this.queryExercisePublicId = null; // Clear it so it doesn't reload on every re-attach
        } else {
            this.loadCommentsAsync();
        }
    }

    private void loadCommentsAsync() {
        LOG.info("Loading comments");
        this.loadComments(credentials -> this.commentService.getAllComments(credentials), LOAD_ERROR);
    }

    /** Re-runs the query that produced the grid's rows, keeping the active filter or search. */
    private void reloadComments() {
        this.loadComments(this.currentQuery, LOAD_ERROR);
    }

    private void loadComments(final SerializableFunction<SessionCredentials, List<CommentViewDto>> query,
            final String errorMessage) {
        this.currentQuery = query;
        final var credentials = this.authService.currentSessionCredentials();
        AsyncDataLoader.load(() -> query.apply(credentials), this, comments -> this.grid.setItems(comments),
                errorMessage);
    }

    /**
     * Construct the UI for the admin comments view.
     */
    @Override
    protected void buildUi() {
        this.removeAll();

        final var header = new H2("Comments");
        final var searchLayout = this.createSearchLayout();
        final var buttonLayout = this.createButtonLayout();
        this.createGrid();
        this.commentDialog = new FormDialog();

        this.add(header, searchLayout, buttonLayout, this.grid);
    }

    private HorizontalLayout createSearchLayout() {
        final var searchLayout = new SearchLayout(e -> {
            if (e.getValue() == null || e.getValue().isBlank()) {
                this.loadCommentsAsync();
            }
        }, ignored -> this.searchComments(), "Search by author or content...", "Search Comments");

        this.searchButton = searchLayout.getButton();
        this.searchField = searchLayout.getTextfield();

        // Date range filter
        final var dateFilterLayout = new DateFilterLayout(ignored -> this.filterByDateRange());
        this.startDatePicker = dateFilterLayout.getStartDatePicker();
        this.endDatePicker = dateFilterLayout.getEndDatePicker();

        // User ID filter
        final var userFilterLayout =
                new IntegerFilterLayout(ignored -> this.filterByUser(), "Enter User ID...", "Filter by User");
        this.userIdField = userFilterLayout.getIntegerField();

        // Exercise ID filter
        final var exerciseFilterLayout = new IntegerFilterLayout(ignored -> this.filterByExerciseId(),
                "Enter Exercise ID...", "Filter by Exercise");
        this.exerciseIdField = exerciseFilterLayout.getIntegerField();

        // Status filter (VISIBLE, HIDDEN, DELETED)
        this.statusFilterSelect = new Select<>();
        this.statusFilterSelect.setLabel("Filter by Status");
        this.statusFilterSelect.setItems(CommentStatus.VISIBLE.getValue(), CommentStatus.HIDDEN.getValue(),
                CommentStatus.DELETED.getValue());
        this.statusFilterSelect.setValue(CommentStatus.VISIBLE.getValue());
        this.statusFilterSelect.addValueChangeListener(ignored -> this.filterByStatus());

        // Flags filter (show comments with N+ flags)
        this.flagsFilterField = new IntegerField();
        this.flagsFilterField.setLabel("Min Flags (0+)");
        this.flagsFilterField.setMin(0);
        this.flagsFilterField.setMax(1000);
        this.flagsFilterField.setValue(0);
        this.flagsFilterField.setWidth("150px");
        this.flagsFilterField.addValueChangeListener(ignored -> this.filterByFlags());

        final var statusAndFlagsLayout = new HorizontalLayout(this.statusFilterSelect, this.flagsFilterField);
        statusAndFlagsLayout.setAlignItems(Alignment.END);
        statusAndFlagsLayout.setSpacing(true);

        searchLayout.add(dateFilterLayout, userFilterLayout, exerciseFilterLayout, statusAndFlagsLayout);
        return searchLayout;
    }

    private HorizontalLayout createButtonLayout() {
        final var layout = new HorizontalLayout();
        layout.setSpacing(true);

        final var refreshButton = new RefreshButton(ignored -> this.loadCommentsAsync());

        layout.add(refreshButton);
        return layout;
    }

    private void createGrid() {
        this.grid = new Grid<>(CommentViewDto.class, false);
        this.grid.addThemeVariants(GridVariant.ROW_STRIPES);
        this.grid.setSizeFull();

        // Exercise title column
        this.grid.addComponentColumn(AdminCommentsView::createExerciseTitleCell).setHeader("Exercise")
                .setWidth(AppConstants.GRID_NAME_WIDTH).setFlexGrow(1);

        // Author column
        this.grid.addColumn(comment -> comment.username != null ? comment.username : "(Unknown)").setHeader("Author")
                .setWidth("120px").setFlexGrow(0);

        // Content column with limited display
        this.grid.addComponentColumn(AdminCommentsView::createContentCell).setHeader("Content").setFlexGrow(2);

        this.grid.addColumn(comment -> this.dateTimeFormatter.formatDateTime(comment.created)).setHeader("Created")
                .setWidth("180px").setFlexGrow(0);

        // Status column
        this.grid.addComponentColumn(AdminCommentsView::createStatusCell).setHeader("Status").setWidth("100px")
                .setFlexGrow(0);

        // Flags column
        this.grid.addColumn(comment -> String.valueOf(comment.flagsCount)).setHeader("Flags")
                .setWidth(AppConstants.GRID_ID_WIDTH).setFlexGrow(0);

        // Add action column
        this.grid.addComponentColumn(this::createActionButtons).setHeader("Actions")
                .setWidth(AppConstants.GRID_NAME_WIDTH).setFlexGrow(0);
    }

    private static Span createExerciseTitleCell(final CommentViewDto comment) {
        final var title = comment.exerciseTitle != null ? comment.exerciseTitle : "(No title)";
        final var titleSpan = new Span(title);
        titleSpan.getStyle().set("color", "var(--vaadin-text-color-secondary)");
        titleSpan.getStyle().set("font-weight", "500");
        return titleSpan;
    }

    private static Span createContentCell(final CommentViewDto comment) {
        final var content = comment.content != null ? comment.content : "";
        final var truncated = content.length() > 50 ? content.substring(0, 50) + "..." : content;
        final var span = new Span(truncated);
        final var safeTitle = content.replaceAll("<[^>]*>", "").trim();
        span.setTitle(safeTitle.length() > 200 ? safeTitle.substring(0, 200) + "..." : safeTitle);
        return span;
    }

    private static Span createStatusCell(final CommentViewDto comment) {
        final var status = comment.status != null ? comment.status : CommentStatus.VISIBLE;
        final var statusSpan = new Span(status.getValue());
        statusSpan.getStyle().set("font-weight", "600");

        // Color-code status
        if (CommentStatus.VISIBLE.equals(status)) {
            statusSpan.getStyle().set("color", AppStyles.SUCCESS);
        } else if (CommentStatus.HIDDEN.equals(status)) {
            statusSpan.getStyle().set("color", AppStyles.WARNING);
        } else if (CommentStatus.DELETED.equals(status)) {
            statusSpan.getStyle().set("color", AppStyles.ERROR);
        }
        statusSpan.getElement().setAttribute("aria-label", status.getValue());

        return statusSpan;
    }

    private HorizontalLayout createActionButtons(final CommentViewDto comment) {
        final var layout = new HorizontalLayout();
        layout.setSpacing(true);

        // Edit button
        final var editButton = new EditButton(ignored -> this.openCommentDialog(comment.toCommentDto()));

        // Hide/Show button (toggle moderation)
        final Button moderateButton;
        if (CommentStatus.VISIBLE.equals(comment.status)) {
            moderateButton = new HideButton(ignored -> this.hideComment(comment));
        } else if (CommentStatus.HIDDEN.equals(comment.status)) {
            moderateButton = new ShowButton(ignored -> this.showComment(comment));
        } else {
            // DELETED - offer restore option
            moderateButton = new RestoreButton(ignored -> this.restoreComment(comment));
        }

        // Delete button
        final var deleteButton = new DeleteButton(ignored -> this.deleteComment(comment.toCommentDto()));

        layout.add(editButton, moderateButton, deleteButton);
        return layout;
    }

    private void openCommentDialog(final CommentDto comment) {
        this.commentDialog.removeAll();
        if (comment == null || comment.publicId == null) {
            NotificationUtil.showError("Cannot create new comments from the admin panel");
            return;
        }
        this.currentComment = comment;

        this.binder = new Binder<>(CommentDto.class);

        final var title = new H3("Edit Comment");

        final var form = new FormLayout();
        form.setResponsiveSteps(new FormLayout.ResponsiveStep("0", 1));

        // Form fields
        final var contentField = new TextArea("Content");
        contentField.setRequired(true);
        contentField.setMaxLength(AppConstants.COMMENT_CONTENT_MAX_LENGTH);
        contentField.setWidthFull();
        contentField.setHeight("200px");
        contentField.setInvalid(false); // Clear any previous validation state

        // Bind fields
        this.binder.bind(contentField, comment1 -> comment1.content, (comment1, value) -> comment1.content = value);

        form.add(contentField);

        // Button layout
        final var buttonLayout = new HorizontalLayout();
        buttonLayout.setSpacing(true);

        final var saveButton = new Button("Save", ignored -> this.saveComment());
        saveButton.addThemeVariants(ButtonVariant.PRIMARY);

        final var cancelButton = new Button("Cancel", ignored -> this.commentDialog.close());
        cancelButton.addThemeVariants(ButtonVariant.TERTIARY);

        buttonLayout.add(saveButton, cancelButton);

        final var dialogLayout = new VerticalLayout(title, form, buttonLayout);
        dialogLayout.setSpacing(true);
        dialogLayout.setPadding(false);
        dialogLayout.setSizeFull();

        this.commentDialog.add(dialogLayout);

        // Load current comment data
        this.binder.readBean(this.currentComment);

        this.commentDialog.open();
    }

    private void saveComment() {
        try {
            this.binder.writeBean(this.currentComment);

            final var saved = ServiceRejectionUtil.runOrShowRejection(() -> this.commentService
                    .editComment(Objects.requireNonNull(this.currentComment.publicId), this.currentComment));
            if (saved) {
                NotificationUtil.showSuccess("Comment updated successfully");
                this.commentDialog.close();
            }
            // A refusal keeps the dialog open with its text; the list behind it is reloaded either way
            this.reloadComments();

        } catch (final ValidationException e) {
            NotificationUtil.showError("Please check the form for errors");
        } catch (final PermissionDeniedException e) {
            NotificationUtil.showError(e.getMessage() != null ? e.getMessage() : "Permission denied");
        } catch (final Exception e) {
            LOG.error("Error saving comment", e);
            NotificationUtil.showError("An error occurred while saving the comment. Please try again.");
        }
    }

    private void deleteComment(final CommentDto comment) {
        try {
            if (ServiceRejectionUtil.runOrShowRejection(
                    () -> this.commentService.deleteComment(Objects.requireNonNull(comment.publicId), true))) {
                NotificationUtil.showSuccess("Comment deleted successfully");
            }
            this.reloadComments();
        } catch (final PermissionDeniedException e) {
            NotificationUtil.showError(e.getMessage() != null ? e.getMessage() : "Permission denied");
        } catch (final Exception e) {
            LOG.error("Error deleting comment", e);
            NotificationUtil.showError("An error occurred while deleting the comment. Please try again.");
        }
    }

    private void searchComments() {
        final String query = this.searchField.getValue();
        if (query == null || query.isBlank()) {
            this.loadCommentsAsync();
            return;
        }

        LOG.infof("Searching comments with query length: %s", query.length());
        final SerializableFunction<SessionCredentials, List<CommentViewDto>> search =
                credentials -> this.commentService.searchComments(credentials, query.trim());
        this.currentQuery = search;
        final var credentials = this.authService.currentSessionCredentials();
        this.loadSearch(this.searchButton, () -> search.apply(credentials), comments -> {
            LOG.infof("Successfully found %s comments", comments.size());
            this.grid.setItems(comments);
        }, "An error occurred while searching comments. Please try again.");
    }

    private void filterByDateRange() {
        final var range = AdminFilterUtil.validateDateRange(this.startDatePicker, this.endDatePicker);
        if (range.isEmpty()) {
            return;
        }

        final var start = range.get().start().toString();
        final var end = range.get().end().toString();
        this.loadComments(credentials -> this.commentService.findByDateRange(credentials, start, end), FILTER_ERROR);
    }

    private void filterByUser() {
        final Integer userId = this.userIdField.getValue();
        if (userId == null) {
            NotificationUtil.showWarning("Please enter a user ID");
            return;
        }

        this.loadComments(credentials -> this.commentService.findByUserId(credentials, userId.longValue()),
                FILTER_ERROR);
    }

    private void filterByExerciseId() {
        final Integer exerciseId = this.exerciseIdField.getValue();
        if (exerciseId == null) {
            NotificationUtil.showWarning("Please enter an exercise ID");
            return;
        }

        this.loadComments(credentials -> this.commentService.findByExerciseId(credentials, exerciseId.longValue()),
                FILTER_ERROR);
    }

    private void filterByStatus() {
        final String status = this.statusFilterSelect.getValue();
        if (status == null) {
            this.loadCommentsAsync();
            return;
        }

        this.loadComments(
                credentials -> this.commentService.findByStatus(credentials, CommentStatus.fromString(status)),
                FILTER_ERROR);
    }

    private void filterByFlags() {
        final Integer minFlags = this.flagsFilterField.getValue();
        if (minFlags == null || minFlags < 0) {
            NotificationUtil.showWarning("Please enter a valid minimum flag count");
            return;
        }

        this.loadComments(credentials -> this.commentService.findFlaggedComments(credentials, minFlags), FILTER_ERROR);
    }

    private void hideComment(final CommentViewDto comment) {
        this.showModerationReasonDialog("Hide Comment", "Why are you hiding this comment?",
                reason -> this.moderate(comment, "HIDE", reason, "hidden", "hiding"));
    }

    private void showComment(final CommentViewDto comment) {
        this.showModerationReasonDialog("Show Comment", "Why are you showing this comment again?",
                reason -> this.moderate(comment, "SHOW", reason, "shown", "showing"));
    }

    private void restoreComment(final CommentViewDto comment) {
        this.showModerationReasonDialog("Restore Comment", "Why are you restoring this comment?",
                reason -> this.moderate(comment, "RESTORE", reason, "restored", "restoring"));
    }

    /**
     * Moderates a comment and tells the reason dialog whether to close.
     *
     * @return true if the moderation completed; false if it was refused or failed, with the reason shown, so the dialog
     *         stays open with the typed reason. A shown service rejection also reloads the list behind it.
     */
    private boolean moderate(final CommentViewDto comment, final String action, final String reason,
            final String pastTense, final String gerund) {
        try {
            final var publicId = Objects.requireNonNull(comment.publicId);
            final boolean done = ServiceRejectionUtil
                    .runOrShowRejection(() -> this.commentService.moderateComment(publicId, action, reason));
            if (done) {
                NotificationUtil.showSuccess("Comment " + pastTense + " successfully");
            }
            this.reloadComments();
            return done;
        } catch (final PermissionDeniedException e) {
            NotificationUtil.showError(e.getMessage() != null ? e.getMessage() : "Permission denied");
        } catch (final Exception e) {
            LOG.errorf(e, "Error %s comment", LogUtil.safe(gerund));
            NotificationUtil.showError("An error occurred while " + gerund + " the comment. Please try again.");
        }
        return false;
    }

    private void showModerationReasonDialog(final String title, final String label,
            final SerializablePredicate<String> onConfirm) {
        final var dialog = new Dialog();
        dialog.setHeaderTitle(title);
        // Only Confirm or Cancel closes it, so a stray click does not lose the typed reason
        dialog.setCloseOnOutsideClick(false);

        final var reasonField = new TextArea();
        reasonField.setLabel(label);
        reasonField.setWidthFull();
        reasonField.setHeight("150px");
        reasonField.setMaxLength(500);

        final var buttonLayout = new HorizontalLayout();
        buttonLayout.setSpacing(true);

        final var confirmButton = new Button("Confirm", ignored -> {
            // A refusal keeps the dialog open, so the typed reason is not lost
            if (onConfirm.test(reasonField.getValue())) {
                dialog.close();
            }
        });
        confirmButton.addThemeVariants(ButtonVariant.PRIMARY);

        final var cancelButton = new Button("Cancel", ignored -> dialog.close());
        cancelButton.addThemeVariants(ButtonVariant.TERTIARY);

        buttonLayout.add(confirmButton, cancelButton);

        final var layout = new VerticalLayout(reasonField, buttonLayout);
        layout.setSpacing(true);
        layout.setPadding(false);

        dialog.add(layout);
        dialog.open();
    }
}
