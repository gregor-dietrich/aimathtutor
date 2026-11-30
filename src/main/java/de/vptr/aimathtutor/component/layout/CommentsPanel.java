package de.vptr.aimathtutor.component.layout;

import java.util.List;
import java.util.function.Consumer;

import jakarta.annotation.Nullable;
import jakarta.enterprise.inject.spi.CDI;
import jakarta.validation.ValidationException;

import org.jboss.logging.Logger;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextArea;

import de.vptr.aimathtutor.dto.CommentDto;
import de.vptr.aimathtutor.dto.CommentThreadDto;
import de.vptr.aimathtutor.event.CommentCreatedEvent;
import de.vptr.aimathtutor.event.CommentCreatedEventBridge;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.service.comment.CommentService;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.AsyncDataLoader;
import de.vptr.aimathtutor.util.LogUtil;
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
    private final CommentForm form;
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
    private transient Consumer<CommentCreatedEvent> commentCreatedListener;

    private final CommentThreadView.Actions threadActions = new ThreadActions(this);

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
        this.form = new CommentForm((content, parentPublicId) -> {
            final CommentDto dto = new CommentDto();
            dto.content = content;
            dto.exercisePublicId = this.exercisePublicId;
            dto.parentCommentPublicId = parentPublicId;
            dto.sessionId = this.sessionId;
            this.getCommentService().createComment(dto);
        }, this::refresh);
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

        // Add all components
        this.add(this.commentsContainer, this.form);
    }

    /**
     * Loads one page of top-level comments with their newest replies off the UI thread. Must run on the UI thread: the
     * session credentials are captured here, since the worker thread has no session. While a load is in flight the
     * request only queues a reload of the first page.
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
        this.addToContainer(new CommentThreadView(thread, this.currentUserId, this.threadActions));
    }

    private void onEditClicked(final String commentPublicId, final String currentContent) {
        final Dialog dialog = new Dialog();
        // Only Save or Cancel closes it, so a stray click does not lose the typed text
        dialog.setCloseOnOutsideClick(false);
        dialog.setHeaderTitle("Edit Comment");

        final TextArea editArea = new TextArea();
        editArea.setValue(currentContent);
        editArea.setWidthFull();
        editArea.setMaxLength(AppConstants.COMMENT_CONTENT_MAX_LENGTH);

        final Button saveButton = new Button("Save", e -> {
            final CommentDto dto = new CommentDto();
            dto.content = editArea.getValue();
            final WriteResult result = this.runWrite(() -> this.getCommentService().editComment(commentPublicId, dto),
                    "Failed to edit comment.");
            // A refusal never closes the dialog, so the typed text is not lost
            if (result == WriteResult.DONE) {
                dialog.close();
                this.refresh();
                NotificationUtil.showSuccess("Comment updated!");
            } else if (result == WriteResult.UNAVAILABLE) {
                // The comment is gone: the text stays to copy, saving is pointless, the discussion behind reloads
                e.getSource().setEnabled(false);
                this.refresh();
            }
        });

        final Button cancelButton = new Button("Cancel", e -> dialog.close());

        dialog.add(editArea);
        dialog.getFooter().add(saveButton, cancelButton);
        dialog.open();
    }

    private void onDeleteClicked(final String commentPublicId) {
        // soft delete
        final WriteResult result = this.runWrite(() -> this.getCommentService().deleteComment(commentPublicId, true),
                "Failed to delete comment.");
        if (result == WriteResult.DONE) {
            // The panel offers no reply to a deleted comment
            this.form.cancelReplyTo(commentPublicId);
            this.refresh();
            NotificationUtil.showSuccess("Comment deleted!");
        } else if (result == WriteResult.UNAVAILABLE) {
            this.refresh();
        }
    }

    private void onReportClicked(final String commentPublicId) {
        final WriteResult result =
                this.runWrite(() -> this.getCommentService().flagComment(commentPublicId, "Comment reported"),
                        "Failed to flag comment.");
        if (result == WriteResult.DONE) {
            NotificationUtil.showSuccess("Comment flagged for review");
        } else if (result == WriteResult.UNAVAILABLE) {
            this.refresh();
        }
    }

    /** How a write ended; every failure has been shown, and logged when unexpected, by then. */
    private enum WriteResult {
        DONE,
        /** Refused because the comment is no longer available: the list on screen is stale. */
        UNAVAILABLE,
        /** Refused or failed for any other reason; the list is still right. */
        REFUSED
    }

    /**
     * Runs a write whose refusal is shown through {@link ServiceRejectionUtil}. The write is wrapped so that a refusal
     * with exactly {@link AppConstants#COMMENT_UNAVAILABLE_MESSAGE} is noted before it propagates to be shown.
     */
    private WriteResult runWrite(final Runnable write, final String failureMessage) {
        final boolean[] unavailable = new boolean[1];
        try {
            return ServiceRejectionUtil.runOrShowRejection(() -> {
                try {
                    write.run();
                } catch (final ValidationException e) {
                    unavailable[0] = e.getClass() == ValidationException.class
                            && AppConstants.COMMENT_UNAVAILABLE_MESSAGE.equals(e.getMessage());
                    throw e;
                }
            }) ? WriteResult.DONE : unavailable[0] ? WriteResult.UNAVAILABLE : WriteResult.REFUSED;
        } catch (final PermissionDeniedException e) {
            NotificationUtil.showError(e, "Permission denied");
        } catch (final Exception e) {
            LOG.errorf(e, "%s", LogUtil.safe(failureMessage));
            NotificationUtil.showError(failureMessage + " Please try again.");
        }
        return WriteResult.REFUSED;
    }

    /** Loads every reply of a thread whose earlier ones were left out; a reload that removed it drops the result. */
    private void loadEarlierReplies(final String headPublicId, final CommentThreadView thread) {
        final var credentials = this.getAuthService().currentSessionCredentials();
        final var commentService = this.getCommentService();
        AsyncDataLoader.load(() -> commentService.listReplies(credentials, headPublicId), thread,
                thread::showAllReplies, this::refresh, "Failed to load replies");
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
     * Refresh the comments list by reloading the first page from the service, which drops the pages Load More added and
     * the replies Show earlier replies loaded, so every loaded comment is shown once and current. A reply being written
     * stays in reply mode. The reload is asynchronous; call this on the UI thread with the session locked.
     */
    public void refresh() {
        this.loadPage(0);
    }

    /**
     * The buttons of a thread, each handled by the panel; a static nested class, because SpotBugs refuses a
     * serializable anonymous class here (SE_INNER_CLASS).
     */
    private static final class ThreadActions implements CommentThreadView.Actions {
        private final CommentsPanel panel;

        ThreadActions(final CommentsPanel panel) {
            this.panel = panel;
        }

        @Override
        public void reply(final String commentPublicId) {
            this.panel.form.replyTo(commentPublicId);
        }

        @Override
        public void report(final String commentPublicId) {
            this.panel.onReportClicked(commentPublicId);
        }

        @Override
        public void edit(final String commentPublicId, final String currentContent) {
            this.panel.onEditClicked(commentPublicId, currentContent);
        }

        @Override
        public void delete(final String commentPublicId) {
            this.panel.onDeleteClicked(commentPublicId);
        }

        @Override
        public void showEarlierReplies(final String headPublicId, final CommentThreadView thread) {
            this.panel.loadEarlierReplies(headPublicId, thread);
        }
    }
}
