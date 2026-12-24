package de.vptr.aimathtutor.component.layout;

import java.io.Serializable;
import java.util.List;
import java.util.Objects;

import jakarta.annotation.Nullable;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;

import de.vptr.aimathtutor.component.button.DeleteButton;
import de.vptr.aimathtutor.component.button.EditButton;
import de.vptr.aimathtutor.component.button.ReplyButton;
import de.vptr.aimathtutor.component.button.ReportButton;
import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.dto.CommentThreadDto;
import de.vptr.aimathtutor.dto.CommentViewDto;
import de.vptr.aimathtutor.util.RelativeTimeUtil;

/**
 * One top-level comment of {@link CommentsPanel} with its replies. Built with {@code new}; it looks nothing up: every
 * action goes to the {@link Actions} the panel hands it.
 */
final class CommentThreadView extends Div {

    /** What the thread's buttons do; the panel runs each of them. */
    interface Actions extends Serializable {
        void reply(String commentPublicId);

        void report(String commentPublicId);

        void edit(String commentPublicId, String currentContent);

        void delete(String commentPublicId);

        /**
         * Loads every reply of the thread; the panel reports back through {@code showAllReplies}, or reloads the
         * discussion on failure.
         */
        void showEarlierReplies(String headPublicId, CommentThreadView thread);
    }

    private final Long currentUserId;
    private final String datePattern;
    private final Actions actions;
    @Nullable
    private Div repliesContainer;

    /**
     * Shows a comment with its replies.
     *
     * @param thread
     *            the comment and its newest replies
     * @param currentUserId
     *            the viewer's id, for display only (edit and delete on their own comments)
     * @param datePattern
     *            the configured date pattern, for comments 30 days or older
     * @param actions
     *            what the buttons do
     */
    CommentThreadView(final CommentThreadDto thread, final Long currentUserId, final String datePattern,
            final Actions actions) {
        this.currentUserId = currentUserId;
        this.datePattern = datePattern;
        this.actions = actions;
        this.add(this.createCommentElement(thread.comment()));
        final String headPublicId = thread.comment().publicId;
        this.setReplies(thread.replies(), thread.hasEarlierReplies() && headPublicId != null ? headPublicId : null);
    }

    /** Replaces the replies shown with the given ones and drops the Show earlier replies button. */
    void showAllReplies(final List<CommentViewDto> replies) {
        this.setReplies(replies, null);
    }

    private void setReplies(final List<CommentViewDto> replies, @Nullable final String showEarlierForHeadId) {
        final Div old = this.repliesContainer;
        if (old != null) {
            this.remove(old);
        }
        this.repliesContainer = null;
        if (replies.isEmpty()) {
            return;
        }
        final Div container = new Div();
        container.addClassName("comment-replies");
        container.getStyle().set("margin-left", "var(--vaadin-gap-xl)").set("margin-top", "var(--vaadin-gap-s)")
                .set("padding-left", "var(--vaadin-padding-l)")
                .set("border-left", "2px solid var(--vaadin-border-color)");
        if (showEarlierForHeadId != null) {
            final Button button = new Button("Show earlier replies");
            button.addThemeVariants(ButtonVariant.TERTIARY);
            button.setDisableOnClick(true);
            button.addClickListener(e -> this.actions.showEarlierReplies(showEarlierForHeadId, this));
            container.add(button);
        }
        for (final CommentViewDto reply : replies) {
            container.add(this.createCommentElement(reply));
        }
        this.repliesContainer = container;
        this.add(container);
    }

    private Div createCommentElement(final CommentViewDto comment) {
        final Div commentDiv = new Div();
        commentDiv.addClassName("comment-item");
        commentDiv.getStyle().set("padding", "var(--vaadin-padding-l)").set("margin-bottom", "var(--vaadin-gap-m)")
                .set("background-color", "var(--vaadin-background-color)")
                .set("border", "1px solid var(--vaadin-border-color)").set("border-radius", "var(--vaadin-radius-m)");

        commentDiv.add(this.createHeader(comment));

        if (comment.lastEdit != null) {
            final Span editedNote = new Span("(edited)");
            editedNote.addClassName("comment-edited");
            editedNote.getStyle().set("font-size", "0.75rem").set("color", "var(--vaadin-text-color-secondary)");
            commentDiv.add(editedNote);
        }

        commentDiv.add(createContent(comment));
        final Div commentActions = this.createActions(comment);
        if (commentActions.getComponentCount() > 0) {
            commentDiv.add(commentActions);
        }

        return commentDiv;
    }

    /** Header with author and date - styled differently from content. */
    private Span createHeader(final CommentViewDto comment) {
        final String relativeDate = RelativeTimeUtil.format(comment.created, this.datePattern);
        final Span header = new Span((comment.username != null ? comment.username : "Unknown") + " · " + relativeDate);
        header.addClassName("comment-header");
        header.getStyle().set("display", "block").set("font-weight", "600").set("font-size", "0.875rem").set("color",
                "var(--vaadin-text-color-secondary)");
        return header;
    }

    /** Content, on its own line below the header and the edited note. */
    private static Span createContent(final CommentViewDto comment) {
        final Span content = new Span(comment.status == CommentStatus.DELETED ? "[deleted]"
                : Objects.requireNonNullElse(comment.content, ""));
        content.addClassName("comment-content");
        content.getStyle().set("display", "block").set("word-wrap", "break-word").set("white-space", "pre-wrap");
        return content;
    }

    private Div createActions(final CommentViewDto comment) {
        final Div commentActions = new Div();
        commentActions.addClassName("comment-actions");
        commentActions.getStyle().set("display", "flex").set("gap", "var(--vaadin-gap-s)").set("margin-top",
                "var(--vaadin-gap-m)");

        final String publicId = comment.publicId;
        // A deleted comment is only listed as the placeholder above its replies, so it offers no action
        if (publicId == null || comment.status == CommentStatus.DELETED) {
            return commentActions;
        }
        commentActions.add(new ReplyButton(e -> this.actions.reply(publicId)));
        if (!this.currentUserId.equals(comment.authorId)) {
            commentActions.add(new ReportButton(e -> this.actions.report(publicId)));
            return commentActions;
        }
        final String commentText = comment.content;
        if (commentText != null) {
            commentActions.add(new EditButton(e -> this.actions.edit(publicId, commentText)));
        }
        commentActions.add(new DeleteButton(e -> this.actions.delete(publicId)));
        return commentActions;
    }
}
