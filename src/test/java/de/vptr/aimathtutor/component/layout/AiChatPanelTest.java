package de.vptr.aimathtutor.component.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.server.Command;

@DisplayName("AiChatPanel typing indicator")
class AiChatPanelTest {

    /** Held in a field: {@code UI.setCurrent} keeps only a weak reference. */
    private final UI ui = mock(UI.class);
    private final AiChatPanel panel = new AiChatPanel(message -> {
    });

    @BeforeEach
    void setUp() {
        when(this.ui.getPage()).thenReturn(mock(Page.class));
        when(this.ui.access(any(Command.class))).thenAnswer(invocation -> {
            invocation.<Command>getArgument(0).execute();
            return null;
        });
        UI.setCurrent(this.ui);
    }

    @AfterEach
    void tearDown() {
        UI.setCurrent(null);
    }

    private long indicators() {
        return ComponentTrees.descendants(this.panel, Span.class).filter(span -> "typing...".equals(span.getText()))
                .count();
    }

    @Test
    @DisplayName("clearMessages resets the indicator, so the next question shows one again")
    void clearMessagesResetsIndicator() {
        this.panel.showTypingIndicator();
        assertEquals(1, this.indicators());

        this.panel.clearMessages();
        assertEquals(0, this.indicators());

        this.panel.showTypingIndicator();
        assertEquals(1, this.indicators());

        this.panel.hideTypingIndicator();
        assertEquals(0, this.indicators());
    }
}
