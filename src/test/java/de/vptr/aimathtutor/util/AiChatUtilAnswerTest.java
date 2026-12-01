package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.Command;

import de.vptr.aimathtutor.component.layout.AiChatPanel;
import de.vptr.aimathtutor.dto.ChatMessageDto;
import de.vptr.aimathtutor.dto.ConversationContextDto;

@DisplayName("AiChatUtil.handleAsyncAnswer")
class AiChatUtilAnswerTest {

    private final UI ui = mock(UI.class);
    private final AiChatPanel chatPanel = mock(AiChatPanel.class);
    private final Logger log = mock(Logger.class);
    private final PendingFutures pendingFutures = new PendingFutures();
    private final ConversationContextDto context = new ConversationContextDto();

    private void handle(final CompletableFuture<ChatMessageDto> answer) {
        final var result = AiChatUtil.handleAsyncAnswer(this.ui, this.pendingFutures, answer, this.chatPanel,
                this.context, this.log);
        assertDoesNotThrow(() -> result.join());
    }

    private Command capturedCommand() {
        final var command = ArgumentCaptor.forClass(Command.class);
        verify(this.ui).access(command.capture());
        return command.getValue();
    }

    private void runUiCommand() {
        final var command = this.capturedCommand();
        verifyNoInteractions(this.chatPanel);
        command.execute();
    }

    @Test
    @DisplayName("An answer is added to the chat and the context once, and only inside the UI command")
    void answerIsShownInsideUiCommand() {
        when(this.ui.isAttached()).thenReturn(true);
        final var answer = ChatMessageDto.aiAnswer("x = 2");

        this.handle(CompletableFuture.completedFuture(answer));

        assertTrue(this.context.getRecentAiMessages().isEmpty());
        this.runUiCommand();
        verify(this.chatPanel).addMessage(answer);
        assertEquals(List.of(answer), this.context.getRecentAiMessages());
    }

    @Test
    @DisplayName("Any other failure is shown and logged inside the UI command")
    void failureIsShownInsideUiCommand() {
        when(this.ui.isAttached()).thenReturn(true);

        this.handle(CompletableFuture.failedFuture(new IllegalStateException("boom")));

        verifyNoInteractions(this.log);
        this.runUiCommand();
        verify(this.chatPanel).addMessage(any());
        verify(this.log).error(any(), any(Throwable.class));
    }

    @Test
    @DisplayName("A cancelled answer never reaches the UI")
    void cancelledAnswerShowsNothing() {
        when(this.ui.isAttached()).thenReturn(true);
        final var answer = new CompletableFuture<ChatMessageDto>();
        answer.cancel(true);

        this.handle(answer);

        verify(this.ui, never()).access(any());
        verifyNoInteractions(this.chatPanel, this.log);
    }

    @Test
    @DisplayName("Nothing reaches a detached UI")
    void detachedUiGetsNothing() {
        this.handle(CompletableFuture.completedFuture(ChatMessageDto.aiAnswer("x = 2")));
        this.handle(CompletableFuture.failedFuture(new IllegalStateException("boom")));

        verify(this.ui, never()).access(any());
        verifyNoInteractions(this.chatPanel, this.log);
    }

    @Test
    @DisplayName("An answer whose command runs after cancelAll shows nothing and stays out of the context")
    void staleAnswerShowsNothing() {
        when(this.ui.isAttached()).thenReturn(true);

        this.handle(CompletableFuture.completedFuture(ChatMessageDto.aiAnswer("x = 2")));
        final var command = this.capturedCommand();
        this.pendingFutures.cancelAll();
        command.execute();

        verifyNoInteractions(this.chatPanel);
        assertTrue(this.context.getRecentAiMessages().isEmpty());
    }

    @Test
    @DisplayName("A failure whose command runs after cancelAll shows nothing but is still logged")
    void staleFailureIsOnlyLogged() {
        when(this.ui.isAttached()).thenReturn(true);

        this.handle(CompletableFuture.failedFuture(new IllegalStateException("boom")));
        final var command = this.capturedCommand();
        this.pendingFutures.cancelAll();
        command.execute();

        verifyNoInteractions(this.chatPanel);
        verify(this.log).error(any(), any(Throwable.class));
    }

    @Test
    @DisplayName("A pending answer is cancelled by cancelAll and never reaches the UI")
    void pendingAnswerIsTracked() {
        when(this.ui.isAttached()).thenReturn(true);
        final var answer = new CompletableFuture<ChatMessageDto>();

        final var result = AiChatUtil.handleAsyncAnswer(this.ui, this.pendingFutures, answer, this.chatPanel,
                this.context, this.log);
        this.pendingFutures.cancelAll();

        assertTrue(answer.isCancelled());
        assertDoesNotThrow(() -> result.join());
        verify(this.ui, never()).access(any());
    }
}
