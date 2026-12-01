package de.vptr.aimathtutor.component.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.textfield.TextArea;

import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.NotificationUtil;

@DisplayName("CommentForm - posting, reply mode and refusals")
class CommentFormTest {

    private static final String PARENT = "01ARZ3NDEKTSV4RRFFQ69G5FAV";

    private final List<String> posted = new ArrayList<>();
    private int changed;
    private CommentsPanel.WriteResult result = CommentsPanel.WriteResult.DONE;
    private final CommentForm form = new CommentForm((content, parent) -> {
        this.posted.add(content + "|" + parent);
        return this.result;
    }, () -> this.changed++);

    private <T extends Component> Stream<T> all(final Class<T> type) {
        return ComponentTrees.descendants(this.form, type);
    }

    private String postButtonText() {
        return this.all(Button.class).findFirst().orElseThrow().getText();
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

    /** Submits " hello " (posted trimmed) with the poster returning the given result; the check sees notifications. */
    private void submitWith(final CommentsPanel.WriteResult outcome, final boolean replyMode,
            final Consumer<MockedStatic<NotificationUtil>> check) {
        this.result = outcome;
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            if (replyMode) {
                this.form.replyTo(PARENT);
            }
            this.submit("  hello ");
            check.accept(notifications);
        }
    }

    @Test
    @DisplayName("A posted reply clears the text, leaves reply mode, refreshes once and says so")
    void testSubmit_done() {
        this.submitWith(CommentsPanel.WriteResult.DONE, true,
                notifications -> notifications.verify(() -> NotificationUtil.showSuccess("Comment posted!")));
        assertEquals(List.of("hello|" + PARENT), this.posted);
        assertEquals("", this.text().getValue());
        assertEquals("Post Comment", this.postButtonText());
        assertEquals(1, this.changed);
    }

    @Test
    @DisplayName("An unavailable reply target leaves reply mode, keeps the text and refreshes once, silently")
    void testSubmit_unavailableInReplyMode() {
        this.submitWith(CommentsPanel.WriteResult.UNAVAILABLE, true,
                notifications -> notifications.verifyNoInteractions());
        assertEquals("  hello ", this.text().getValue());
        assertEquals("Post Comment", this.postButtonText());
        assertEquals(1, this.changed);
    }

    @Test
    @DisplayName("A refusal in reply mode keeps the text and reply mode and does not refresh")
    void testSubmit_refusedInReplyMode() {
        this.submitWith(CommentsPanel.WriteResult.REFUSED, true, notifications -> notifications.verifyNoInteractions());
        assertEquals("  hello ", this.text().getValue());
        assertEquals("Post Reply", this.postButtonText());
        assertEquals(0, this.changed);
    }

    @Test
    @DisplayName("A refusal outside reply mode keeps the text and does not refresh")
    void testSubmit_refusedOutsideReplyMode() {
        this.submitWith(CommentsPanel.WriteResult.REFUSED, false,
                notifications -> notifications.verifyNoInteractions());
        assertEquals("  hello ", this.text().getValue());
        assertEquals("Post Comment", this.postButtonText());
        assertEquals(0, this.changed);
    }

    @Test
    @DisplayName("The Cancel button leaves reply mode")
    void testCancelButton() {
        this.form.replyTo(PARENT);
        assertEquals("Post Reply", this.postButtonText());
        this.all(Button.class).filter(b -> "Cancel".equals(b.getText())).findFirst().orElseThrow().click();
        assertEquals("Post Comment", this.postButtonText());
    }

    @Test
    @DisplayName("cancelReplyTo leaves reply mode only for the comment being replied to")
    void testCancelReplyTo() {
        this.form.replyTo(PARENT);
        this.form.cancelReplyTo("other");
        assertEquals("Post Reply", this.postButtonText());
        this.form.cancelReplyTo(PARENT);
        assertEquals("Post Comment", this.postButtonText());
    }

    @Test
    @DisplayName("The text box stops at the length the service accepts")
    void testMaxLength() {
        assertEquals(AppConstants.COMMENT_CONTENT_MAX_LENGTH, this.text().getMaxLength());
    }
}
