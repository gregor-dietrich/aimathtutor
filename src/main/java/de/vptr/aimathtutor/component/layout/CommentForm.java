package de.vptr.aimathtutor.component.layout;

import java.io.Serializable;

import jakarta.annotation.Nullable;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.jboss.logging.Logger;

import com.vaadin.flow.component.Key;
import com.vaadin.flow.component.KeyModifier;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.function.SerializableRunnable;

import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.AppStyles;
import de.vptr.aimathtutor.util.NotificationUtil;
import de.vptr.aimathtutor.util.ServiceRejectionUtil;

/**
 * The form of {@link CommentsPanel} for writing a comment or a reply. Built with {@code new}; it looks nothing up: the
 * panel hands it the call that posts and the callback that refreshes the discussion.
 */
final class CommentForm extends Div {

    private static final Logger LOG = Logger.getLogger(CommentForm.class);

    /** Posts a comment on the UI thread; throws the service's refusal. */
    @FunctionalInterface
    interface CommentPoster extends Serializable {
        void post(String content, @Nullable String parentPublicId);
    }

    private final CommentPoster poster;
    private final SerializableRunnable onDiscussionChanged;
    private final TextArea commentTextArea = new TextArea();
    private final Button submitButton = new Button("Post Comment");
    private final Button cancelReplyButton = new Button("Cancel");
    @Nullable
    private String currentParentPublicId;

    CommentForm(final CommentPoster poster, final SerializableRunnable onDiscussionChanged) {
        this.poster = poster;
        this.onDiscussionChanged = onDiscussionChanged;

        this.addClassNames("comment-form", AppStyles.INSET_PANEL);
        this.getStyle().set("box-sizing", "border-box").set("width", "100%").set("display", "flex")
                .set("flex-direction", "column").set("align-items", "flex-start").set("gap", "var(--vaadin-gap-m)");

        this.commentTextArea.setLabel("Your comment");
        this.commentTextArea.setPlaceholder("Write a comment...");
        this.commentTextArea.setMaxLength(AppConstants.COMMENT_CONTENT_MAX_LENGTH);
        this.commentTextArea.setWidthFull();

        this.submitButton.addThemeVariants(ButtonVariant.PRIMARY);
        this.submitButton.addClickListener(e -> this.onCommentSubmitted());
        this.submitButton.addClickShortcut(Key.ENTER, KeyModifier.CONTROL);

        // Shown only in reply mode, to go back to writing a new comment
        this.cancelReplyButton.setVisible(false);
        this.cancelReplyButton.addClickListener(e -> this.exitReplyMode());

        final Div buttons = new Div(this.submitButton, this.cancelReplyButton);
        buttons.getStyle().set("display", "flex").set("gap", "var(--vaadin-gap-s)");

        this.add(this.commentTextArea, buttons);
    }

    /** Switches the form to writing a reply to the given comment. */
    void replyTo(final String commentPublicId) {
        this.currentParentPublicId = commentPublicId;
        this.commentTextArea.focus();
        this.commentTextArea.setPlaceholder("Reply to comment...");
        this.submitButton.setText("Post Reply");
        this.cancelReplyButton.setVisible(true);
    }

    /** Leaves reply mode, but only when the form is replying to the given comment. */
    void cancelReplyTo(final String commentPublicId) {
        if (commentPublicId.equals(this.currentParentPublicId)) {
            this.exitReplyMode();
        }
    }

    /** Clears the reply target and restores the form for a new top-level comment. */
    private void exitReplyMode() {
        this.currentParentPublicId = null;
        this.commentTextArea.setPlaceholder("Write a comment...");
        this.submitButton.setText("Post Comment");
        this.cancelReplyButton.setVisible(false);
    }

    private void onCommentSubmitted() {
        final String text = this.commentTextArea.getValue().trim();
        if (text.isEmpty()) {
            NotificationUtil.showError("Comment cannot be empty");
            return;
        }

        final String parentPublicId = this.currentParentPublicId;
        try {
            if (!ServiceRejectionUtil.runOrShowRejection(() -> this.poster.post(text, parentPublicId))) {
                return;
            }

            this.commentTextArea.clear();
            this.exitReplyMode();
            this.onDiscussionChanged.run();

            NotificationUtil.showSuccess("Comment posted!");
        } catch (final PermissionDeniedException e) {
            NotificationUtil.showError(e, "Permission denied");
        } catch (final WebApplicationException e) {
            // A refusal with a reason. A bad request in reply mode means the comment being replied to was deleted or
            // hidden meanwhile: leave reply mode, so the kept text can be posted as a new comment. A rate limit keeps
            // it.
            LOG.debug("Comment refused", e);
            NotificationUtil.showError(e, "Failed to post comment.");
            if (parentPublicId != null && e.getResponse().getStatus() == Response.Status.BAD_REQUEST.getStatusCode()) {
                this.exitReplyMode();
                this.onDiscussionChanged.run();
            }
        } catch (final Exception e) {
            LOG.error("Failed to create comment", e);
            NotificationUtil.showError("Failed to post comment. Please try again.");
        }
    }
}
