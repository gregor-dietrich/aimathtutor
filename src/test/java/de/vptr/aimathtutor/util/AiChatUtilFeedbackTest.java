package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.concurrent.CancellationException;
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
    @SuppressWarnings("unchecked")
    private final Consumer<AiFeedbackDto> display = mock(Consumer.class);

    private Command capturedCommand() {
        final var command = ArgumentCaptor.forClass(Command.class);
        verify(this.ui).access(command.capture());
        return command.getValue();
    }

    private void assertNoUiAccessAndNormalCompletion(final CompletableFuture<AiFeedbackDto> feedback) {
        final var result = AiChatUtil.handleAsyncFeedback(this.ui, feedback, this.display, this.log);

        assertTrue(result.isDone());
        assertDoesNotThrow(() -> result.join());
        verify(this.ui, never()).access(any());
        verifyNoInteractions(this.display, this.log);
    }

    @Test
    @DisplayName("A null feedback reaches the UI but is never displayed")
    void nullFeedbackIsNotDisplayed() {
        final var result = AiChatUtil.handleAsyncFeedback(this.ui, CompletableFuture.completedFuture(null),
                this.display, this.log);

        assertDoesNotThrow(() -> result.join());
        this.capturedCommand().execute();
        verifyNoInteractions(this.display);
    }

    @Test
    @DisplayName("A feedback is displayed once, and only inside the UI command")
    void feedbackIsDisplayedInsideUiCommand() throws Exception {
        final var feedback = new AiFeedbackDto();

        final var result = AiChatUtil.handleAsyncFeedback(this.ui, CompletableFuture.completedFuture(feedback),
                this.display, this.log);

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
    @DisplayName("A failure wrapping a cancellation is ignored")
    void wrappedCancellationIsIgnored() {
        final var feedback = new CompletableFuture<AiFeedbackDto>();
        feedback.completeExceptionally(new CompletionException(new CancellationException("cancelled")));

        this.assertNoUiAccessAndNormalCompletion(feedback);
    }

    @Test
    @DisplayName("Any other failure is logged once, from inside the UI command")
    void otherFailureIsLoggedInsideUiCommand() throws Exception {
        final var feedback = new CompletableFuture<AiFeedbackDto>();
        feedback.completeExceptionally(new RuntimeException("boom"));

        final var result = AiChatUtil.handleAsyncFeedback(this.ui, feedback, this.display, this.log);

        assertDoesNotThrow(() -> result.join());
        final var command = this.capturedCommand();
        verifyNoInteractions(this.log);
        command.execute();
        verify(this.log).error(eq("Error getting AI feedback"), any(Throwable.class));
        verifyNoInteractions(this.display);
    }
}
