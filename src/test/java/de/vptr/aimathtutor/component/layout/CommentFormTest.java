package de.vptr.aimathtutor.component.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import jakarta.annotation.Nullable;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.textfield.TextArea;

import de.vptr.aimathtutor.util.NotificationUtil;

@DisplayName("CommentForm - posting, reply mode and refusals")
class CommentFormTest {

    private static final String PARENT = "01ARZ3NDEKTSV4RRFFQ69G5FAV";

    private final List<String> posted = new ArrayList<>();
    private int changed;
    @Nullable
    private RuntimeException refusal;
    private final CommentForm form = new CommentForm((content, parent) -> {
        if (this.refusal != null) {
            throw this.refusal;
        }
        this.posted.add(content + "|" + parent);
    }, () -> this.changed++);

    private <T extends Component> Stream<T> all(final Class<T> type) {
        return this.form.getChildren().flatMap(CommentFormTest::flatten).filter(type::isInstance).map(type::cast);
    }

    private static Stream<Component> flatten(final Component c) {
        return Stream.concat(Stream.of(c), c.getChildren().flatMap(CommentFormTest::flatten));
    }

    private TextArea text() {
        return this.all(TextArea.class).findFirst().orElseThrow();
    }

    private void submit(final String value) {
        this.text().setValue(value);
        this.all(Button.class).filter(b -> b.getText().startsWith("Post")).findFirst().orElseThrow().click();
    }

    @Test
    @DisplayName("Empty text shows an error and posts nothing")
    void testSubmit_emptyText() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            this.submit("   ");
            notifications.verify(() -> NotificationUtil.showError("Comment cannot be empty"));
        }
        assertTrue(this.posted.isEmpty());
        assertEquals(0, this.changed);
    }

    @Test
    @DisplayName("A posted reply clears the text, leaves reply mode and refreshes once")
    void testSubmit_success() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            this.form.replyTo(PARENT);
            this.submit("  hello ");
            notifications.verify(() -> NotificationUtil.showSuccess("Comment posted!"));
        }
        assertEquals(List.of("hello|" + PARENT), this.posted);
        assertEquals("", this.text().getValue());
        assertEquals("Post Comment", this.all(Button.class).findFirst().orElseThrow().getText());
        assertEquals(1, this.changed);
    }

    /** Submits "hello" in reply mode against a refusal of the given status; checks the reason is shown. */
    private void submitRefused(final Response.Status status) {
        this.refusal = new WebApplicationException("refused", status);
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            this.form.replyTo(PARENT);
            this.submit("hello");
            notifications.verify(() -> NotificationUtil.showError(any(WebApplicationException.class), anyString()));
        }
        assertEquals("hello", this.text().getValue());
    }

    @Test
    @DisplayName("A bad request in reply mode leaves reply mode, keeps the text and refreshes")
    void testSubmit_badRequestInReplyMode() {
        this.submitRefused(Response.Status.BAD_REQUEST);
        assertEquals("Post Comment", this.all(Button.class).findFirst().orElseThrow().getText());
        assertEquals(1, this.changed);
    }

    @Test
    @DisplayName("A rate limit in reply mode keeps reply mode and does not refresh")
    void testSubmit_rateLimitInReplyMode() {
        this.submitRefused(Response.Status.TOO_MANY_REQUESTS);
        assertEquals("Post Reply", this.all(Button.class).findFirst().orElseThrow().getText());
        assertEquals(0, this.changed);
    }

    @Test
    @DisplayName("cancelReplyTo leaves reply mode only for the comment being replied to")
    void testCancelReplyTo() {
        this.form.replyTo(PARENT);
        this.form.cancelReplyTo("other");
        assertEquals("Post Reply", this.all(Button.class).findFirst().orElseThrow().getText());
        this.form.cancelReplyTo(PARENT);
        assertEquals("Post Comment", this.all(Button.class).findFirst().orElseThrow().getText());
    }
}
