package de.vptr.aimathtutor.view.admin;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.Stream;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;

import com.vaadin.flow.component.HasValidation;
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
import de.vptr.aimathtutor.dto.CommentFilter;
import de.vptr.aimathtutor.dto.CommentViewDto;
import de.vptr.aimathtutor.service.ExerciseService;
import de.vptr.aimathtutor.service.comment.CommentService;
import de.vptr.aimathtutor.util.AdminFilterUtil;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.AppStyles;
import de.vptr.aimathtutor.util.AsyncDataLoader;
import de.vptr.aimathtutor.util.DateTimeFormatterUtil;
import de.vptr.aimathtutor.util.NotificationUtil;
import de.vptr.aimathtutor.util.ServiceRejectionUtil;
import de.vptr.aimathtutor.util.VisibleTextUtil;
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

    private static final String LOAD_ERROR = "Failed to load comments. Please try again.";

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
    private Select<CommentStatus> statusFilterSelect;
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

    /** The last applied filter, loaded again after a write so the list keeps it. */
    @Nullable
    private CommentFilter appliedFilter;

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
        // Set on every navigation: a reused instance shows all comments once the parameter is gone
        final var values = event.getLocation().getQueryParameters().getParameters().get("exerciseId");
        this.queryExercisePublicId = values == null || values.isEmpty() ? null : values.get(0);
    }

    @Override
    protected void loadData() {
        final var publicId = this.queryExercisePublicId;
        if (publicId == null || publicId.isBlank()) {
            this.applyFilters();
            return;
        }
        AsyncDataLoader.load(() -> this.exerciseService.findByPublicId(publicId), this, found -> {
            if (!publicId.equals(this.queryExercisePublicId)) {
                return; // a later navigation of this instance shows something else
            }
            found.ifPresentOrElse(exercise -> {
                if (this.exerciseIdField.isEmpty()) { // an ID entered while the lookup ran stays
                    this.exerciseIdField.setValue(Math.toIntExact(exercise.id));
                }
            }, () -> NotificationUtil.showWarning("This exercise no longer exists."));
            this.applyFilters();
        }, LOAD_ERROR);
    }

    /** Loads the comments that meet the conditions of all filled filter fields. */
    private void applyFilters() {
        if (this.readFilters()) {
            this.reloadComments();
        }
    }

    /**
     * Takes the filter fields into the applied filter.
     *
     * @return false if they are refused (warning shown); the applied filter then stays as it was
     */
    private boolean readFilters() {
        // A field whose text cannot be read has no value, as an empty one does, but is marked invalid
        if (Stream.<HasValidation>of(this.startDatePicker, this.endDatePicker, this.userIdField, this.exerciseIdField,
                this.flagsFilterField).anyMatch(HasValidation::isInvalid)) {
            NotificationUtil.showWarning("Please check the filter fields for errors");
            return false;
        }
        final var startDate = this.startDatePicker.getValue();
        final var endDate = this.endDatePicker.getValue();
        if (!AdminFilterUtil.checkDateOrder(startDate, endDate)) {
            return false;
        }

        this.appliedFilter = new CommentFilter(this.searchField.getValue(), startDate, endDate, toId(this.userIdField),
                toId(this.exerciseIdField), this.statusFilterSelect.getValue(),
                Objects.requireNonNullElse(this.flagsFilterField.getValue(), 0));
        return true;
    }

    @Nullable
    private static Long toId(final IntegerField field) {
        final var value = field.getValue();
        return value == null ? null : value.longValue();
    }

    /** The query of the last applied filter. Call it on the UI thread: it captures the session's credentials. */
    private Supplier<List<CommentViewDto>> appliedQuery() {
        final var filter = this.appliedFilter;
        final var credentials = this.authService.currentSessionCredentials();
        return () -> this.commentService.findComments(credentials, filter);
    }

    /** Loads the last applied filter again, without reading the fields. */
    private void reloadComments() {
        AsyncDataLoader.load(this.appliedQuery(), this, comments -> this.grid.setItems(comments), LOAD_ERROR);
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
                this.applyFilters();
            }
        }, ignored -> this.searchComments(), "Search by content...", "Search Comments");

        this.searchButton = searchLayout.getButton();
        this.searchField = searchLayout.getTextfield();

        // Date range filter
        final var dateFilterLayout = new DateFilterLayout(ignored -> this.applyFilters());
        this.startDatePicker = dateFilterLayout.getStartDatePicker();
        this.endDatePicker = dateFilterLayout.getEndDatePicker();

        // User ID filter
        final var userFilterLayout =
                new IntegerFilterLayout(ignored -> this.applyFilters(), "Enter User ID...", "Filter by User");
        this.userIdField = userFilterLayout.getIntegerField();

        // Exercise ID filter
        final var exerciseFilterLayout =
                new IntegerFilterLayout(ignored -> this.applyFilters(), "Enter Exercise ID...", "Filter by Exercise");
        this.exerciseIdField = exerciseFilterLayout.getIntegerField();

        // Status filter; empty lists every status
        this.statusFilterSelect = new Select<>();
        this.statusFilterSelect.setLabel("Filter by Status");
        this.statusFilterSelect.setItems(CommentStatus.values());
        this.statusFilterSelect.setEmptySelectionAllowed(true);
        this.statusFilterSelect.setEmptySelectionCaption("All");
        this.statusFilterSelect.addValueChangeListener(ignored -> this.applyFilters());

        // Flags filter (show comments with N+ flags)
        this.flagsFilterField = new IntegerField();
        this.flagsFilterField.setLabel("Min Flags (0+)");
        this.flagsFilterField.setMin(0);
        this.flagsFilterField.setMax(1000);
        this.flagsFilterField.setValue(0);
        this.flagsFilterField.setWidth("150px");
        this.flagsFilterField.addValueChangeListener(ignored -> this.applyFilters());
        // Emptying the field after a text it could not read changes no value; the field only becomes valid again
        this.flagsFilterField.addValidationStatusChangeListener(event -> {
            if (event.getNewStatus()) {
                this.applyFilters();
            }
        });

        final var statusAndFlagsLayout = new HorizontalLayout(this.statusFilterSelect, this.flagsFilterField);
        statusAndFlagsLayout.setAlignItems(Alignment.END);
        statusAndFlagsLayout.setSpacing(true);

        searchLayout.add(dateFilterLayout, userFilterLayout, exerciseFilterLayout, statusAndFlagsLayout);
        return searchLayout;
    }

    private HorizontalLayout createButtonLayout() {
        final var layout = new HorizontalLayout();
        layout.setSpacing(true);

        final var refreshButton = new RefreshButton(ignored -> this.applyFilters());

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
        final var span = new Span(VisibleTextUtil.shorten(content, 50));
        span.setTitle(VisibleTextUtil.shorten(content.trim(), 200));
        return span;
    }

    private static Span createStatusCell(final CommentViewDto comment) {
        final var status = comment.status;
        final var statusSpan = new Span(status.name());
        statusSpan.getStyle().set("font-weight", "600");

        // Color-code status
        statusSpan.getStyle().set("color", switch (status) {
            case VISIBLE -> AppStyles.SUCCESS;
            case HIDDEN -> AppStyles.WARNING;
            case DELETED -> AppStyles.ERROR;
        });
        statusSpan.getElement().setAttribute("aria-label", status.name());

        return statusSpan;
    }

    private HorizontalLayout createActionButtons(final CommentViewDto comment) {
        final var layout = new HorizontalLayout();
        layout.setSpacing(true);

        // Edit button
        final var editButton = new EditButton(ignored -> this.openCommentDialog(comment.toCommentDto()));

        // Hide/Show button (toggle moderation)
        final Button moderateButton;
        if (comment.status == CommentStatus.VISIBLE) {
            moderateButton = new HideButton(ignored -> this.hideComment(comment));
        } else if (comment.status == CommentStatus.HIDDEN) {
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
        if (!writeForm(this.binder, this.currentComment)) {
            return;
        }
        if (ServiceRejectionUtil.runWrite(() -> this.commentService
                .editComment(Objects.requireNonNull(this.currentComment.publicId), this.currentComment),
                "An error occurred while saving the comment.")) {
            NotificationUtil.showSuccess("Comment updated successfully");
            this.commentDialog.close();
        }
        // A refusal or failure keeps the dialog open with its text; the list behind it is reloaded either way
        this.reloadComments();
    }

    private void deleteComment(final CommentDto comment) {
        if (ServiceRejectionUtil.runWrite(
                () -> this.commentService.deleteComment(Objects.requireNonNull(comment.publicId), true),
                "An error occurred while deleting the comment.")) {
            NotificationUtil.showSuccess("Comment deleted successfully");
        }
        this.reloadComments();
    }

    private void searchComments() {
        if (this.readFilters()) {
            this.loadSearch(this.searchButton, this.appliedQuery(), comments -> this.grid.setItems(comments),
                    LOAD_ERROR);
        }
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
     *         stays open with the typed reason. The list behind the dialog is reloaded whatever the outcome.
     */
    private boolean moderate(final CommentViewDto comment, final String action, final String reason,
            final String pastTense, final String gerund) {
        final boolean done = ServiceRejectionUtil.runWrite(
                () -> this.commentService.moderateComment(Objects.requireNonNull(comment.publicId), action, reason),
                "An error occurred while " + gerund + " the comment.");
        if (done) {
            NotificationUtil.showSuccess("Comment " + pastTense + " successfully");
        }
        this.reloadComments();
        return done;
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
