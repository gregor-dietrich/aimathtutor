package de.vptr.aimathtutor.util;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import jakarta.annotation.Nullable;

import org.jboss.logging.Logger;

import com.vaadin.flow.component.Component;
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
    private static void displayAiAnswer(final ChatMessageDto answer, final AiChatPanel chatPanel,
            final ConversationContextDto conversationContext) {
        chatPanel.hideTypingIndicator();
        conversationContext.addAiMessage(answer);
        chatPanel.addMessage(answer);
    }

    /**
     * Logs an AI error and, while the result is current, shows an error message in the chat panel.
     *
     * @param ex
     *            the error
     * @param chatPanel
     *            the chat panel
     * @param log
     *            the logger
     * @param stillCurrent
     *            the check {@link PendingFutures#stillCurrent()} returned when the call started
     */
    private static void displayAiError(final Throwable ex, final AiChatPanel chatPanel, final Logger log,
            final BooleanSupplier stillCurrent) {
        log.error("Error getting AI answer", ex);
        if (!stillCurrent.getAsBoolean()) {
            return;
        }
        final Throwable cause = unwrapCompletion(ex);
        chatPanel.hideTypingIndicator();
        // A permanent failure (missing key, rejected request) fails again on retry, so don't suggest one.
        chatPanel.addMessage(ChatMessageDto.aiAnswer(cause instanceof NonRetryableProviderException
                ? "Sorry, the AI tutor is not available right now. Please let your teacher know."
                : "Sorry, I encountered an error. Please try again."));
    }

    /**
     * Records a student's question in the conversation, shows it in the chat with the typing indicator, and, once the
     * view has a UI, starts the AI answer and shows it as {@link #handleAsyncAnswer} does. With no UI the indicator is
     * hidden again and the answer is never started.
     *
     * @param view
     *            the view the question came from, which supplies the UI
     * @param question
     *            the question text
     * @param pendingFutures
     *            keeps the answer future; its {@code cancelAll()} cancels it
     * @param answer
     *            starts the AI answer; called only when the view has a UI
     * @param chatPanel
     *            the chat panel
     * @param conversationContext
     *            the conversation context
     * @param log
     *            the logger
     */
    public static void askQuestion(final Component view, final String question, final PendingFutures pendingFutures,
            final Supplier<CompletableFuture<ChatMessageDto>> answer, final AiChatPanel chatPanel,
            final ConversationContextDto conversationContext, final Logger log) {
        final var userMessage = ChatMessageDto.userQuestion(question);
        conversationContext.addQuestion(userMessage);
        chatPanel.addMessage(userMessage);
        chatPanel.showTypingIndicator();

        final var ui = view.getUI().orElse(null);
        if (ui == null) {
            chatPanel.hideTypingIndicator();
            return;
        }
        final var _ = handleAsyncAnswer(ui, pendingFutures, answer.get(), chatPanel, conversationContext, log);
    }

    /**
     * Shows the result of an async AI answer on the Vaadin UI thread: the answer, or the error. Nothing is shown or
     * logged for a cancelled answer, or once the UI has detached. A result whose UI command runs after a later
     * {@link PendingFutures#cancelAll()} is not shown and does not reach the context; an error is still logged.
     *
     * @param ui
     *            the UI
     * @param pendingFutures
     *            keeps the future; its {@code cancelAll()} cancels it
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
    public static CompletableFuture<Void> handleAsyncAnswer(final UI ui, final PendingFutures pendingFutures,
            final CompletableFuture<ChatMessageDto> answerFuture, final AiChatPanel chatPanel,
            final ConversationContextDto conversationContext, final Logger log) {
        final var stillCurrent = pendingFutures.stillCurrent();
        return pendingFutures.track(answerFuture).thenAccept(answer -> {
            if (ui.isAttached()) {
                final var _ = ui.access(() -> {
                    if (stillCurrent.getAsBoolean()) {
                        displayAiAnswer(answer, chatPanel, conversationContext);
                    }
                });
            }
        }).exceptionally(ex -> {
            if (!(unwrapCompletion(ex) instanceof CancellationException) && ui.isAttached()) {
                final var _ = ui.access(() -> displayAiError(ex, chatPanel, log, stillCurrent));
            }
            return null;
        });
    }

    /**
     * Shows the result of an async AI feedback request on the Vaadin UI thread. A null feedback (an insignificant
     * action) is not shown; an error is logged, unless the request was cancelled. Unlike {@link #handleAsyncAnswer}, it
     * does not check that the UI is still attached: a detached UI makes {@code access} throw, so nothing is shown or
     * logged and the returned future completes exceptionally. A feedback whose command runs after a later
     * {@link PendingFutures#cancelAll()} is not shown.
     *
     * @param ui
     *            the UI
     * @param pendingFutures
     *            keeps the future; its {@code cancelAll()} cancels it
     * @param feedbackFuture
     *            the pending feedback
     * @param display
     *            shows a non-null feedback, called on the UI thread
     * @param log
     *            the logger
     * @return the future that completes after the feedback was handed to the UI or the error was handled
     */
    public static CompletableFuture<Void> handleAsyncFeedback(final UI ui, final PendingFutures pendingFutures,
            final CompletableFuture<AiFeedbackDto> feedbackFuture, final Consumer<AiFeedbackDto> display,
            final Logger log) {
        final var stillCurrent = pendingFutures.stillCurrent();
        return pendingFutures.track(feedbackFuture).thenAccept(feedback -> {
            final var _ = ui.access(() -> {
                // Only display a feedback that no later cancelAll() has outdated
                if (feedback != null && stillCurrent.getAsBoolean()) {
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
