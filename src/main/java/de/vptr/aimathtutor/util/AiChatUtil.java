package de.vptr.aimathtutor.util;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import jakarta.annotation.Nullable;

import org.jboss.logging.Logger;

import com.vaadin.flow.component.UI;

import de.vptr.aimathtutor.component.layout.AiChatPanel;
import de.vptr.aimathtutor.dto.AiFeedbackDto;
import de.vptr.aimathtutor.dto.ChatMessageDto;
import de.vptr.aimathtutor.dto.ConversationContextDto;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.exception.NonRetryableProviderException;

/**
 * Utility for common AI chat panel operations.
 */
public final class AiChatUtil {

    private AiChatUtil() {
    }

    /**
     * Pair of user and tutor avatar strings.
     */
    public static record AvatarPair(String userAvatar, String tutorAvatar) {
    }

    /**
     * Gets the avatar pair for the current user entity.
     *
     * @param currentUserEntity
     *            the current user entity
     * @return the avatar pair
     */
    public static AvatarPair getAvatars(@Nullable final UserEntity currentUserEntity) {
        final String userAvatar = currentUserEntity != null && currentUserEntity.userAvatarEmoji != null
                ? currentUserEntity.userAvatarEmoji : AppConstants.AVATAR_DEFAULT_USER;
        final String tutorAvatar = currentUserEntity != null && currentUserEntity.tutorAvatarEmoji != null
                ? currentUserEntity.tutorAvatarEmoji : AppConstants.AVATAR_DEFAULT_TUTOR;
        return new AvatarPair(userAvatar, tutorAvatar);
    }

    /**
     * Displays an AI answer in the chat panel.
     *
     * @param answer
     *            the answer to display
     * @param chatPanel
     *            the chat panel
     * @param conversationContext
     *            the conversation context
     */
    public static void displayAiAnswer(final ChatMessageDto answer, final AiChatPanel chatPanel,
            final ConversationContextDto conversationContext) {
        chatPanel.hideTypingIndicator();
        conversationContext.addAiMessage(answer);
        chatPanel.addMessage(answer);
    }

    /**
     * Displays an error message in the chat panel.
     *
     * @param ex
     *            the error
     * @param chatPanel
     *            the chat panel
     * @param log
     *            the logger
     */
    public static void displayAiError(final Throwable ex, final AiChatPanel chatPanel, final Logger log) {
        final Throwable cause = unwrapCompletion(ex);
        if (cause instanceof CancellationException) {
            return;
        }
        chatPanel.hideTypingIndicator();
        log.error("Error getting AI answer", ex);
        // A permanent failure (missing key, rejected request) fails again on retry, so don't suggest one.
        chatPanel.addMessage(ChatMessageDto.aiAnswer(cause instanceof NonRetryableProviderException
                ? "Sorry, the AI tutor is not available right now. Please let your teacher know."
                : "Sorry, I encountered an error. Please try again."));
    }

    /**
     * Shows the result of an async AI answer on the Vaadin UI thread: the answer, or the error (nothing for a cancelled
     * request). Nothing is shown once the UI has detached.
     *
     * @param ui
     *            the UI
     * @param answerFuture
     *            the pending answer
     * @param chatPanel
     *            the chat panel
     * @param conversationContext
     *            the conversation context
     * @param log
     *            the logger
     * @return the future that completes once the answer or the error was handled
     */
    public static CompletableFuture<Void> handleAsyncAnswer(final UI ui,
            final CompletableFuture<ChatMessageDto> answerFuture, final AiChatPanel chatPanel,
            final ConversationContextDto conversationContext, final Logger log) {
        return answerFuture.thenAccept(answer -> {
            if (ui.isAttached()) {
                final var _ = ui.access(() -> displayAiAnswer(answer, chatPanel, conversationContext));
            }
        }).exceptionally(ex -> {
            if (!(unwrapCompletion(ex) instanceof CancellationException) && ui.isAttached()) {
                final var _ = ui.access(() -> displayAiError(ex, chatPanel, log));
            }
            return null;
        });
    }

    /**
     * Shows the result of an async AI feedback request on the Vaadin UI thread. A null feedback (an insignificant
     * action) is not shown; an error is logged, unless the request was cancelled. Unlike {@link #handleAsyncAnswer}, it
     * does not check that the UI is still attached: a detached UI makes {@code access} throw, so nothing is shown or
     * logged and the returned future completes exceptionally.
     *
     * @param ui
     *            the UI
     * @param feedbackFuture
     *            the pending feedback
     * @param display
     *            shows a non-null feedback, called on the UI thread
     * @param log
     *            the logger
     * @return the future that completes after the feedback was handed to the UI or the error was handled
     */
    public static CompletableFuture<Void> handleAsyncFeedback(final UI ui,
            final CompletableFuture<AiFeedbackDto> feedbackFuture, final Consumer<AiFeedbackDto> display,
            final Logger log) {
        return feedbackFuture.thenAccept(feedback -> {
            final var _ = ui.access(() -> {
                // Only display if we got feedback
                if (feedback != null) {
                    display.accept(feedback);
                }
            });
        }).exceptionally(ex -> {
            if (!(unwrapCompletion(ex) instanceof CancellationException)) {
                final var _ = ui.access(() -> log.error("Error getting AI feedback", ex));
            }
            return null;
        });
    }

    /** The failure a {@link CompletionException} wraps (null if it wraps none), or the failure itself. */
    @Nullable
    private static Throwable unwrapCompletion(final Throwable ex) {
        return ex instanceof CompletionException ? ex.getCause() : ex;
    }
}
