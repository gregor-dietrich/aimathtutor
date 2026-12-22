package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.Command;

import de.vptr.aimathtutor.dto.AiFeedbackDto;

@DisplayName("AiChatUtil.handleAsyncFeedback")
class AiChatUtilFeedbackTest {

    private final UI ui = mock(UI.class);
    private final Logger log = mock(Logger.class);
    private final PendingFutures pendingFutures = new PendingFutures();
    @SuppressWarnings("unchecked")
    private final Consumer<AiFeedbackDto> display = mock(Consumer.class);

    private Command capturedCommand() {
        final var command = ArgumentCaptor.forClass(Command.class);
        verify(this.ui).access(command.capture());
        return command.getValue();
    }

    private void assertNoUiAccessAndNormalCompletion(final CompletableFuture<AiFeedbackDto> feedback) {
        final var result =
                AiChatUtil.handleAsyncFeedback(this.ui, this.pendingFutures, feedback, this.display, this.log);

        assertTrue(result.isDone());
        assertDoesNotThrow(() -> result.join());
        verify(this.ui, never()).access(any());
        verifyNoInteractions(this.display, this.log);
    }

    @Test
    @DisplayName("A null feedback reaches the UI but is never displayed")
    void nullFeedbackIsNotDisplayed() {
        final var result = AiChatUtil.handleAsyncFeedback(this.ui, this.pendingFutures,
                CompletableFuture.completedFuture(null), this.display, this.log);

        assertDoesNotThrow(() -> result.join());
        this.capturedCommand().execute();
        verifyNoInteractions(this.display);
    }

    @Test
    @DisplayName("A feedback is displayed once, and only inside the UI command")
    void feedbackIsDisplayedInsideUiCommand() {
        final var feedback = new AiFeedbackDto();

        final var result = AiChatUtil.handleAsyncFeedback(this.ui, this.pendingFutures,
                CompletableFuture.completedFuture(feedback), this.display, this.log);

        assertDoesNotThrow(() -> result.join());
        final var command = this.capturedCommand();
        verifyNoInteractions(this.display);
        command.execute();
        verify(this.display).accept(feedback);
    }

    @Test
    @DisplayName("A cancelled feedback future is ignored")
    void cancelledFutureIsIgnored() {
        final var feedback = new CompletableFuture<AiFeedbackDto>();
        feedback.cancel(true);

        this.assertNoUiAccessAndNormalCompletion(feedback);
    }

    @Test
    @DisplayName("Any other failure is logged once, from inside the UI command")
    void otherFailureIsLoggedInsideUiCommand() {
        final var feedback = new CompletableFuture<AiFeedbackDto>();
        final var boom = new RuntimeException("boom");
        feedback.completeExceptionally(boom);

        final var result =
                AiChatUtil.handleAsyncFeedback(this.ui, this.pendingFutures, feedback, this.display, this.log);

        assertDoesNotThrow(() -> result.join());
        final var command = this.capturedCommand();
        verifyNoInteractions(this.log);
        command.execute();
        final var logged = ArgumentCaptor.forClass(Throwable.class);
        verify(this.log).error(eq("Error getting AI feedback"), logged.capture());
        assertInstanceOf(CompletionException.class, logged.getValue(), "the chain's wrapper is logged");
        assertSame(boom, logged.getValue().getCause());
        verifyNoInteractions(this.display);
    }

    @Test
    @DisplayName("A feedback whose command runs after cancelAll is not displayed")
    void staleFeedbackIsNotDisplayed() {
        final var result = AiChatUtil.handleAsyncFeedback(this.ui, this.pendingFutures,
                CompletableFuture.completedFuture(new AiFeedbackDto()), this.display, this.log);

        assertDoesNotThrow(() -> result.join());
        final var command = this.capturedCommand();
        this.pendingFutures.cancelAll();
        command.execute();
        verifyNoInteractions(this.display);
    }

    @Test
    @DisplayName("A pending feedback is cancelled by cancelAll and never reaches the UI")
    void pendingFeedbackIsTracked() {
        final var feedback = new CompletableFuture<AiFeedbackDto>();

        final var result =
                AiChatUtil.handleAsyncFeedback(this.ui, this.pendingFutures, feedback, this.display, this.log);
        this.pendingFutures.cancelAll();

        assertTrue(feedback.isCancelled());
        assertDoesNotThrow(() -> result.join());
        verify(this.ui, never()).access(any());
    }
}
