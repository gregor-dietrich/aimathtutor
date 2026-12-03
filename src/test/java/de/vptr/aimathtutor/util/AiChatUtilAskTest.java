package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Div;

import de.vptr.aimathtutor.component.layout.AiChatPanel;
import de.vptr.aimathtutor.dto.ChatMessageDto;
import de.vptr.aimathtutor.dto.ConversationContextDto;

@DisplayName("AiChatUtil.askQuestion")
class AiChatUtilAskTest {

    @Test
    @DisplayName("A view with no UI shows the question, hides the typing indicator and never starts the answer")
    void noUiNeverStartsTheAnswer() {
        final var chatPanel = mock(AiChatPanel.class);
        final var context = new ConversationContextDto();
        final var started = new AtomicBoolean();

        AiChatUtil.askQuestion(new Div(), "What is x?", new PendingFutures(), () -> {
            started.set(true);
            return new CompletableFuture<ChatMessageDto>();
        }, chatPanel, context, mock(Logger.class));

        assertFalse(started.get());
        assertEquals(1, context.getRecentQuestions().size());
        final var order = inOrder(chatPanel);
        order.verify(chatPanel).addMessage(any(ChatMessageDto.class));
        order.verify(chatPanel).showTypingIndicator();
        order.verify(chatPanel).hideTypingIndicator();
    }

    @Test
    @DisplayName("A view with a UI starts the answer once and keeps it, so cancelAll() cancels it")
    void uiStartsTheAnswerOnceAndKeepsIt() {
        final var view = mock(Div.class);
        when(view.getUI()).thenReturn(Optional.of(mock(UI.class)));
        final var chatPanel = mock(AiChatPanel.class);
        final var pendingFutures = new PendingFutures();
        final var answer = new CompletableFuture<ChatMessageDto>();
        final var starts = new AtomicInteger();

        AiChatUtil.askQuestion(view, "What is x?", pendingFutures, () -> {
            starts.incrementAndGet();
            return answer;
        }, chatPanel, new ConversationContextDto(), mock(Logger.class));

        assertEquals(1, starts.get());
        verify(chatPanel, never()).hideTypingIndicator();
        pendingFutures.cancelAll();
        assertTrue(answer.isCancelled());
    }
}
