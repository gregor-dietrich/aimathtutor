package de.vptr.aimathtutor.component.layout;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import jakarta.annotation.Nullable;
import jakarta.enterprise.inject.spi.CDI;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.jboss.logging.Logger;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.Key;
import com.vaadin.flow.component.KeyModifier;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextArea;

import de.vptr.aimathtutor.component.button.DeleteButton;
import de.vptr.aimathtutor.component.button.EditButton;
import de.vptr.aimathtutor.component.button.ReplyButton;
import de.vptr.aimathtutor.component.button.ReportButton;
import de.vptr.aimathtutor.dto.CommentDto;
import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.dto.CommentThreadDto;
import de.vptr.aimathtutor.dto.CommentViewDto;
import de.vptr.aimathtutor.event.CommentCreatedEvent;
import de.vptr.aimathtutor.event.CommentCreatedEventBridge;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.service.comment.CommentService;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.util.AppStyles;
import de.vptr.aimathtutor.util.AsyncDataLoader;
import de.vptr.aimathtutor.util.NotificationUtil;
import de.vptr.aimathtutor.util.ServiceRejectionUtil;

/**
 * CommentsPanel: Reusable Vaadin component for displaying and creating comments on exercises. Supports threading,
 * permission-based UI, and pagination. This component is not a CDI bean and performs a programmatic lookup of the
 * services it uses when needed.
 *
 * NOTE: This class must NOT be @Vetoed and must NOT contain @Observes methods. @Vetoed classes cannot have CDI
 * observers. Real-time refresh uses CommentCreatedEventBridge with a programmatic listener.
 */
public class CommentsPanel extends VerticalLayout {

    private static final Logger LOG = Logger.getLogger(CommentsPanel.class);

    private final Long exerciseId;
    private final String exercisePublicId;
    private final String sessionId;
    /**
     * The viewer's id, used only to show edit and delete on their own comments. The services do not trust it: they
     * resolve the caller from the session.
     */
    private final Long currentUserId;
    private static final int PAGE_SIZE = 50;
    private static final int REPLIES_PER_THREAD = 3;

    private final Div commentsContainer = new Div();
    private final TextArea commentTextArea = new TextArea();
    private final Button submitButton = new Button("Post Comment");
    private final Button cancelReplyButton = new Button("Cancel");
    private int currentPage = 0;
    /**
     * Identifies the newest comments load; the callbacks of a load started before a detach do nothing, so a result
     * arriving after a detach and re-attach is dropped. A dropped load's failure notification still shows, since
     * {@link AsyncDataLoader} shows it before the error callback runs.
     */
    private int loadRequestId;
    /**
     * Loads are coalesced: while one is in flight, a further request only sets {@code reloadQueued} (a Load More click
     * is ignored) and no second load starts, so a page is never appended to a list another load is about to replace.
     * The queued reload is always the first page, the only one that is consistent after anything changed.
     */
    private boolean loading;
    private boolean reloadQueued;
    @Nullable
    private Button loadMoreButton;
    @Nullable
    private Span loadingPlaceholder;
    @Nullable
    private String currentParentPublicId = null;
    @Nullable
    private transient Consumer<CommentCreatedEvent> commentCreatedListener;

    /**
     * Create a comments panel for the specified exercise/session and user.
     *
     * @param exerciseId
     *            id of the exercise to display comments for
     * @param exercisePublicId
     *            public id of the exercise to display comments for
     * @param sessionId
     *            external session id (optional)
     * @param currentUserId
     *            the viewer's id, for display only (edit and delete on their own comments)
     */
    public CommentsPanel(final Long exerciseId, final String exercisePublicId, final String sessionId,
            final Long currentUserId) {
        this.exerciseId = exerciseId;
        this.exercisePublicId = exercisePublicId;
        this.sessionId = sessionId;
        this.currentUserId = currentUserId;
        this.buildUi();
    }

    // The services are looked up programmatically, because CommentsPanel is not a CDI bean (instantiated with new())

    private CommentService getCommentService() {
        return CDI.current().select(CommentService.class).get();
    }

    private AuthService getAuthService() {
        return CDI.current().select(AuthService.class).get();
    }

    private void buildUi() {
        this.setWidthFull();
        this.setPadding(true);
        this.setSpacing(true);
        this.addClassName("comments-panel");

        // Comments container
        this.commentsContainer.setWidthFull();
        this.commentsContainer.addClassName("comments-list");
        this.commentsContainer.setMaxHeight("400px");
        this.commentsContainer.getStyle().set("overflow-y", "auto");

        // New comment form
        final Div formContainer = this.createCommentForm();

        // Add all components
        this.add(this.commentsContainer, formContainer);
    }

    private Div createCommentForm() {
        final Div formContainer = new Div();
        formContainer.addClassNames("comment-form", AppStyles.INSET_PANEL);
        formContainer.getStyle().set("box-sizing", "border-box").set("width", "100%").set("display", "flex")
                .set("flex-direction", "column").set("align-items", "flex-start").set("gap", "var(--vaadin-gap-m)");

        // Textarea
        this.commentTextArea.setLabel("Your comment");
        this.commentTextArea.setPlaceholder("Write a comment...");
        this.commentTextArea.setMaxLength(1000);
        this.commentTextArea.setWidthFull();

        // Submit button
        this.submitButton.addThemeVariants(ButtonVariant.PRIMARY);
        this.submitButton.addClickListener(e -> this.onCommentSubmitted());
        this.submitButton.addClickShortcut(Key.ENTER, KeyModifier.CONTROL);

        // Shown only in reply mode, to go back to writing a new comment
        this.cancelReplyButton.setVisible(false);
        this.cancelReplyButton.addClickListener(e -> this.exitReplyMode());

        final Div buttons = new Div(this.submitButton, this.cancelReplyButton);
        buttons.getStyle().set("display", "flex").set("gap", "var(--vaadin-gap-s)");

        formContainer.add(this.commentTextArea, buttons);
        return formContainer;
    }

    /**
     * Loads one page of top-level comments with their replies off the UI thread. Must run on the UI thread: the session
     * credentials are captured here, since the worker thread has no session. While a load is in flight the request only
     * queues a reload of the first page.
     */
    private void loadPage(final int page) {
        if (!this.isAttached()) {
            return;
        }
        if (this.loading) {
            this.reloadQueued = true;
            return;
        }
        final var credentials = this.getAuthService().currentSessionCredentials();
        final var commentService = this.getCommentService();
        final int requestId = ++this.loadRequestId;
        AsyncDataLoader.load(
                () -> commentService.listCommentThreads(credentials, this.exerciseId, page, PAGE_SIZE,
                        REPLIES_PER_THREAD),
                this, threads -> this.onLoaded(requestId, page, threads), () -> this.onLoadFailed(requestId, page),
                "Failed to load comments");
        // Set only once the load has started; its callbacks go through ui.access, which never runs them inside this
        // call
        this.loading = true;
    }

    private void onLoaded(final int requestId, final int page, final List<CommentThreadDto> threads) {
        if (requestId != this.loadRequestId) {
            return;
        }
        try {
            // A later page must not be appended to a list the queued reload replaces; a first page is shown at once
            if (!this.reloadQueued || page == 0) {
                this.currentPage = page;
                this.displayComments(threads, page);
            }
        } finally {
            this.finishLoad();
        }
    }

    private void onLoadFailed(final int requestId, final int page) {
        if (requestId != this.loadRequestId) {
            return;
        }
        final Button button = this.loadMoreButton;
        if (button != null) {
            button.setEnabled(true);
        }
        if (page == 0 && this.loadingPlaceholder != null) {
            this.clearContainer();
            this.addToContainer(new Span("Comments could not be loaded."));
            this.addToContainer(new Button("Retry", e -> this.loadFirstPage()));
        }
        this.finishLoad();
    }

    /** Ends the newest load and starts the queued reload of the first page, if any. */
    private void finishLoad() {
        this.loading = false;
        if (this.reloadQueued) {
            this.reloadQueued = false;
            this.loadPage(0);
        }
    }

    private void displayComments(final List<CommentThreadDto> threads, final int page) {
        if (page == 0) {
            this.clearContainer();
        } else {
            this.removeLoadMoreButton();
        }

        if (threads.isEmpty()) {
            if (page == 0) {
                this.addToContainer(new Span("No comments yet. Be the first to comment!"));
            }
            return;
        }

        for (final CommentThreadDto thread : threads) {
            this.addCommentWithReplies(thread);
        }

        // Add load more button if we got full page
        if (threads.size() >= PAGE_SIZE) {
            final Button button = new Button("Load More Comments");
            button.setDisableOnClick(true);
            // Ignored while another load runs: that load, or the reload queued behind it, replaces or re-enables
            // this button
            button.addClickListener(e -> {
                if (!this.loading) {
                    this.loadPage(this.currentPage + 1);
                }
            });
            this.loadMoreButton = button;
            this.addToContainer(button);
        }
    }

    private void clearContainer() {
        this.commentsContainer.removeAll();
        this.loadMoreButton = null;
        this.loadingPlaceholder = null;
    }

    private void addToContainer(final Component component) {
        this.commentsContainer.add(component);
    }

    private void removeLoadMoreButton() {
        final Button button = this.loadMoreButton;
        if (button != null) {
            this.commentsContainer.remove(button);
        }
        this.loadMoreButton = null;
    }

    private void addCommentWithReplies(final CommentThreadDto thread) {
        this.addToContainer(this.createCommentElement(thread.comment()));
        if (!thread.replies().isEmpty()) {
            this.addToContainer(this.createRepliesContainer(thread.replies()));
        }
    }

    private Div createRepliesContainer(final List<CommentViewDto> replies) {
        final Div repliesContainer = new Div();
        repliesContainer.addClassName("comment-replies");
        repliesContainer.getStyle().set("margin-left", "2rem").set("margin-top", "0.5rem").set("padding-left", "1rem")
                .set("border-left", "2px solid var(--vaadin-border-color)");

        for (final CommentViewDto reply : replies) {
            repliesContainer.add(this.createCommentElement(reply));
        }
        return repliesContainer;
    }

    private Div createCommentElement(final CommentViewDto comment) {
        final Div commentDiv = new Div();
        commentDiv.addClassName("comment-item");
        commentDiv.getStyle().set("padding", "1rem").set("margin-bottom", "0.75rem")
                .set("background-color", "var(--vaadin-background-color)")
                .set("border", "1px solid var(--vaadin-border-color)").set("border-radius", "var(--vaadin-radius-m)");

        commentDiv.add(this.createHeader(comment));

        // Add edit timestamp if applicable
        if (comment.lastEdit != null) {
            final Span editedNote = new Span("(edited)");
            editedNote.addClassName("comment-edited");
            editedNote.getStyle().set("font-size", "0.75rem").set("color", "var(--vaadin-text-color-secondary)");
            commentDiv.add(editedNote);
        }

        commentDiv.add(createContent(comment));
        final Div actions = this.createActions(comment);
        if (actions.getComponentCount() > 0) {
            commentDiv.add(actions);
        }

        return commentDiv;
    }

    /** Header with author and date - styled differently from content. */
    private Span createHeader(final CommentViewDto comment) {
        final LocalDateTime created = comment.created;
        final String relativeDate = created != null ? this.formatRelativeDate(created) : "unknown";
        final Span header = new Span((comment.username != null ? comment.username : "Unknown") + " · " + relativeDate);
        header.addClassName("comment-header");
        header.getStyle().set("display", "block").set("font-weight", "600").set("font-size", "0.875rem").set("color",
                "var(--vaadin-text-color-secondary)");
        return header;
    }

    /** Content, on its own line below the header and the edited note. */
    private static Span createContent(final CommentViewDto comment) {
        final Span content = new Span(CommentStatus.DELETED.equals(comment.status) ? "[deleted]"
                : Objects.requireNonNullElse(comment.content, ""));
        content.addClassName("comment-content");
        content.getStyle().set("display", "block").set("word-wrap", "break-word").set("white-space", "pre-wrap");
        return content;
    }

    private Div createActions(final CommentViewDto comment) {
        final Div actions = new Div();
        actions.addClassName("comment-actions");
        actions.getStyle().set("display", "flex").set("gap", "0.5rem").set("margin-top", "0.75rem");

        final String publicId = comment.publicId;
        // A deleted comment is only listed as the placeholder above its replies, so it offers no action
        if (publicId == null || CommentStatus.DELETED.equals(comment.status)) {
            return actions;
        }
        actions.add(new ReplyButton(e -> this.onReplyClicked(publicId)));
        if (!this.currentUserId.equals(comment.authorId)) {
            actions.add(new ReportButton(e -> this.onReportClicked(publicId)));
            return actions;
        }
        final String commentText = comment.content;
        if (commentText != null) {
            actions.add(new EditButton(e -> this.onEditClicked(publicId, commentText)));
        }
        actions.add(new DeleteButton(e -> this.onDeleteClicked(publicId)));
        return actions;
    }

    private void onCommentSubmitted() {
        final String text = this.commentTextArea.getValue().trim();
        if (text.isEmpty()) {
            NotificationUtil.showError("Comment cannot be empty");
            return;
        }

        try {
            // Create DTO
            final CommentDto dto = new CommentDto();
            dto.content = text;
            dto.exercisePublicId = this.exercisePublicId;
            dto.parentCommentPublicId = this.currentParentPublicId;
            dto.sessionId = this.sessionId;

            // Call service
            if (!ServiceRejectionUtil.runOrShowRejection(() -> this.getCommentService().createComment(dto))) {
                return;
            }

            this.commentTextArea.clear();
            this.exitReplyMode();
            this.refresh();

            NotificationUtil.showSuccess("Comment posted!");
        } catch (final PermissionDeniedException e) {
            NotificationUtil.showError(e, "Permission denied");
        } catch (final WebApplicationException e) {
            // A refusal with a reason. A bad request in reply mode means the comment being replied to was deleted or
            // hidden meanwhile: leave reply mode, so the kept text can be posted as a new comment. A rate limit keeps
            // it.
            LOG.debug("Comment refused", e);
            NotificationUtil.showError(e, "Failed to post comment.");
            if (this.currentParentPublicId != null
                    && e.getResponse().getStatus() == Response.Status.BAD_REQUEST.getStatusCode()) {
                this.exitReplyMode();
                this.refresh();
            }
        } catch (final Exception e) {
            LOG.error("Failed to create comment", e);
            NotificationUtil.showError("Failed to post comment. Please try again.");
        }
    }

    private void onReplyClicked(final String commentPublicId) {
        this.currentParentPublicId = commentPublicId;
        this.commentTextArea.focus();
        this.commentTextArea.setPlaceholder("Reply to comment...");
        this.submitButton.setText("Post Reply");
        this.cancelReplyButton.setVisible(true);
    }

    /** Clears the reply target and restores the form for a new top-level comment. */
    private void exitReplyMode() {
        this.currentParentPublicId = null;
        this.commentTextArea.setPlaceholder("Write a comment...");
        this.submitButton.setText("Post Comment");
        this.cancelReplyButton.setVisible(false);
    }

    private void onEditClicked(final String commentPublicId, final String currentContent) {
        final Dialog dialog = new Dialog();
        dialog.setHeaderTitle("Edit Comment");

        final TextArea editArea = new TextArea();
        editArea.setValue(currentContent);
        editArea.setWidthFull();

        final Button saveButton = new Button("Save", e -> {
            try {
                final CommentDto dto = new CommentDto();
                dto.content = editArea.getValue();
                if (!ServiceRejectionUtil
                        .runOrShowRejection(() -> this.getCommentService().editComment(commentPublicId, dto))) {
                    return;
                }
                dialog.close();
                this.refresh();
                NotificationUtil.showSuccess("Comment updated!");
            } catch (final PermissionDeniedException ex) {
                NotificationUtil.showError(ex, "Permission denied");
            } catch (final Exception ex) {
                LOG.error("Failed to edit comment", ex);
                NotificationUtil.showError("Failed to edit comment. Please try again.");
            }
        });

        final Button cancelButton = new Button("Cancel", e -> dialog.close());

        dialog.add(editArea);
        dialog.getFooter().add(saveButton, cancelButton);
        dialog.open();
    }

    private void onDeleteClicked(final String commentPublicId) {
        try {
            // soft delete
            if (!ServiceRejectionUtil
                    .runOrShowRejection(() -> this.getCommentService().deleteComment(commentPublicId, true))) {
                return;
            }
            // The panel offers no reply to a deleted comment
            if (commentPublicId.equals(this.currentParentPublicId)) {
                this.exitReplyMode();
            }
            this.refresh();
            NotificationUtil.showSuccess("Comment deleted!");
        } catch (final PermissionDeniedException ex) {
            NotificationUtil.showError(ex, "Permission denied");
        } catch (final Exception ex) {
            LOG.error("Failed to delete comment", ex);
            NotificationUtil.showError("Failed to delete comment. Please try again.");
        }
    }

    private void onReportClicked(final String commentPublicId) {
        try {
            if (!ServiceRejectionUtil.runOrShowRejection(
                    () -> this.getCommentService().flagComment(commentPublicId, "Comment reported"))) {
                return;
            }
            NotificationUtil.showSuccess("Comment flagged for review");
        } catch (final Exception ex) {
            LOG.error("Failed to flag comment", ex);
            NotificationUtil.showError("Failed to flag comment. Please try again.");
        }
    }

    private String formatRelativeDate(final LocalDateTime dateTime) {
        final LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        final long minutesAgo = ChronoUnit.MINUTES.between(dateTime, now);

        if (minutesAgo < 1) {
            return "just now";
        } else if (minutesAgo < 60) {
            return minutesAgo + " minute" + (minutesAgo == 1 ? "" : "s") + " ago";
        }

        final long hoursAgo = ChronoUnit.HOURS.between(dateTime, now);
        if (hoursAgo < 24) {
            return hoursAgo + " hour" + (hoursAgo == 1 ? "" : "s") + " ago";
        }

        final long daysAgo = ChronoUnit.DAYS.between(dateTime, now);
        if (daysAgo < 30) {
            return daysAgo + " day" + (daysAgo == 1 ? "" : "s") + " ago";
        }

        return dateTime.toString();
    }

    @Override
    protected void onAttach(final AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        final var bridge = CDI.current().select(CommentCreatedEventBridge.class).get();
        final Consumer<CommentCreatedEvent> listener = event -> {
            if (this.exerciseId.equals(event.getExerciseId())) {
                this.getUI().ifPresent(ui -> {
                    final var _ = ui.access(this::refresh);
                });
            }
        };
        this.commentCreatedListener = listener;
        bridge.addListener(listener);

        // The loader delivers through the attached UI, so the first load waits for attach
        this.loadFirstPage();
    }

    /** Replaces the list with a loading note and loads the first page; a failure then shows the retry. */
    private void loadFirstPage() {
        this.clearContainer();
        final Span placeholder = new Span("Loading comments...");
        this.loadingPlaceholder = placeholder;
        this.addToContainer(placeholder);
        this.loadPage(0);
    }

    @Override
    protected void onDetach(final DetachEvent detachEvent) {
        final var listener = this.commentCreatedListener;
        if (listener != null) {
            try {
                final var bridge = CDI.current().select(CommentCreatedEventBridge.class).get();
                bridge.removeListener(listener);
            } catch (final Exception e) {
                LOG.debug("Failed to remove comment created listener", e);
            }
        }
        super.onDetach(detachEvent);
        this.loadRequestId++;
        this.loading = false;
        this.reloadQueued = false;
    }

    /**
     * Refresh the comments list by reloading the first page from the service, which drops the pages Load More added, so
     * every loaded comment is shown once and current. A reply being written stays in reply mode. The reload is
     * asynchronous; call this on the UI thread with the session locked.
     */
    public void refresh() {
        this.loadPage(0);
    }

}
