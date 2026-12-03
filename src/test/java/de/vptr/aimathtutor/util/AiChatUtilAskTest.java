package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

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

        AiChatUtil.askQuestion(new Div(), "What is x?", () -> {
            started.set(true);
            return new CompletableFuture<ChatMessageDto>();
        }, new PendingFutures(), chatPanel, context, mock(Logger.class));

        assertFalse(started.get());
        assertEquals(1, context.getRecentQuestions().size());
        final var order = inOrder(chatPanel);
        order.verify(chatPanel).addMessage(any(ChatMessageDto.class));
        order.verify(chatPanel).showTypingIndicator();
        order.verify(chatPanel).hideTypingIndicator();
    }
}
