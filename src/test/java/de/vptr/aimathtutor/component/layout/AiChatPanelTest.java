package de.vptr.aimathtutor.component.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.server.Command;

import de.vptr.aimathtutor.util.AppConstants;

@DisplayName("AiChatPanel typing indicator")
class AiChatPanelTest {

    /** Held in a field: {@code UI.setCurrent} keeps only a weak reference. */
    private final UI ui = mock(UI.class);
    /** Commands {@code ui.access} queued: Vaadin runs them when the session lock is released. */
    private final List<Command> queued = new ArrayList<>();
    private final AiChatPanel panel = new AiChatPanel(message -> {
    });

    @BeforeEach
    void setUp() {
        when(this.ui.getPage()).thenReturn(mock(Page.class));
        when(this.ui.access(any(Command.class))).thenAnswer(invocation -> {
            this.queued.add(invocation.getArgument(0));
            return null;
        });
        UI.setCurrent(this.ui);
    }

    @AfterEach
    void tearDown() {
        UI.setCurrent(null);
    }

    /** Runs the queued commands until none are left; a command may queue another. */
    private void flush() {
        while (!this.queued.isEmpty()) {
            this.queued.removeFirst().execute();
        }
    }

    private long indicators() {
        return ComponentTrees.descendants(this.panel, Span.class).filter(span -> "typing...".equals(span.getText()))
                .count();
    }

    /** The next question shows exactly one indicator, and its answer removes it: the count starts from zero. */
    private void assertNextQuestionShowsOneIndicator() {
        this.panel.showTypingIndicator();
        this.flush();
        assertEquals(1, this.indicators());

        this.panel.hideTypingIndicator();
        this.flush();
        assertEquals(0, this.indicators());
    }

    @Test
    @DisplayName("clearMessages resets the indicator, so the next question shows one again")
    void clearMessagesResetsIndicator() {
        this.panel.showTypingIndicator();
        this.flush();
        assertEquals(1, this.indicators());

        this.panel.clearMessages();
        this.flush();
        assertEquals(0, this.indicators());

        this.assertNextQuestionShowsOneIndicator();
    }

    @Test
    @DisplayName("a show and a clear in one request leave no indicator")
    void showAndClearInOneRequestLeaveNoIndicator() {
        this.panel.showTypingIndicator();
        this.panel.clearMessages();
        this.flush();
        assertEquals(0, this.indicators());

        this.assertNextQuestionShowsOneIndicator();
    }

    @Test
    @DisplayName("a show and a hide in one request leave no indicator")
    void showAndHideInOneRequestLeaveNoIndicator() {
        this.panel.showTypingIndicator();
        this.panel.hideTypingIndicator();
        this.flush();
        assertEquals(0, this.indicators());

        this.assertNextQuestionShowsOneIndicator();
    }

    @Test
    @DisplayName("the chat field is bounded to the AI input length")
    void chatFieldIsBounded() {
        assertEquals(AppConstants.AI_INPUT_MAX_LENGTH, this.chatField().getMaxLength());
    }

    @Test
    @DisplayName("a message over the bound reaches the listener cut, with the marker")
    void sentMessageIsCut() {
        final var received = new ArrayList<String>();
        final var sending = new AiChatPanel(received::add);
        final var field = ComponentTrees.descendants(sending, TextField.class).findFirst().orElseThrow();
        final var button = ComponentTrees.descendants(sending, Button.class).findFirst().orElseThrow();

        field.setValue("a".repeat(AppConstants.AI_INPUT_MAX_LENGTH + 1));
        ComponentUtil.fireEvent(button, new ClickEvent<>(button));

        assertEquals(List.of("a".repeat(AppConstants.AI_INPUT_MAX_LENGTH) + "...[truncated]"), received);
    }

    private TextField chatField() {
        return ComponentTrees.descendants(this.panel, TextField.class).findFirst().orElseThrow();
    }
}
