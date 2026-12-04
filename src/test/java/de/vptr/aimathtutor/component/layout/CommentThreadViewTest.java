package de.vptr.aimathtutor.component.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import jakarta.annotation.Nullable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Div;

import de.vptr.aimathtutor.component.button.DeleteButton;
import de.vptr.aimathtutor.component.button.EditButton;
import de.vptr.aimathtutor.component.button.ReplyButton;
import de.vptr.aimathtutor.component.button.ReportButton;
import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.dto.CommentThreadDto;
import de.vptr.aimathtutor.dto.CommentViewDto;
import de.vptr.aimathtutor.entity.CommentEntity;
import de.vptr.aimathtutor.entity.UserEntity;

@DisplayName("CommentThreadView - items, actions and Show earlier replies")
class CommentThreadViewTest {

    private static final Long ME = 1L;
    private static final Long OTHER = 2L;
    // Differs from the shipped app.date.format and from the bean default, so a hard-coded pattern fails
    private static final String DATE_PATTERN = "yyyy/MM/dd";

    private final List<String> calls = new ArrayList<>();
    private final List<CommentThreadView> threads = new ArrayList<>();
    private final CommentThreadView.Actions actions = new CommentThreadView.Actions() {
        @Override
        public void reply(final String id) {
            CommentThreadViewTest.this.calls.add("reply " + id);
        }

        @Override
        public void report(final String id) {
            CommentThreadViewTest.this.calls.add("report " + id);
        }

        @Override
        public void edit(final String id, final String content) {
            CommentThreadViewTest.this.calls.add("edit " + id);
        }

        @Override
        public void delete(final String id) {
            CommentThreadViewTest.this.calls.add("delete " + id);
        }

        @Override
        public void showEarlierReplies(final String headId, final CommentThreadView thread) {
            CommentThreadViewTest.this.calls.add("earlier " + headId);
            CommentThreadViewTest.this.threads.add(thread);
        }
    };

    private static CommentViewDto comment(final String id, final Long authorId, final CommentStatus status,
            final String content) {
        final var author = new UserEntity();
        author.id = authorId;
        author.username = "user" + authorId;
        final var entity = new CommentEntity();
        entity.publicId = id;
        entity.user = author;
        entity.status = status;
        entity.content = content;
        return new CommentViewDto(entity);
    }

    private static <T extends Component> List<T> all(final Component root, final Class<T> type) {
        return ComponentTrees.descendants(root, type).toList();
    }

    @Nullable
    private static Button earlierButton(final Component root) {
        return all(root, Button.class).stream().filter(b -> "Show earlier replies".equals(b.getText())).findFirst()
                .orElse(null);
    }

    private static String texts(final Component root, final String className) {
        return ComponentTrees.descendants(root, Component.class)
                .filter(c -> c.getElement().getClassList().contains(className)).map(c -> c.getElement().getText())
                .reduce("", (a, b) -> a + "[" + b + "]");
    }

    private CommentThreadView view(final CommentThreadDto thread) {
        return new CommentThreadView(thread, ME, DATE_PATTERN, this.actions);
    }

    @Test
    @DisplayName("The button shows only with hasEarlierReplies and passes the head id and the view")
    void testShowEarlierButton() {
        final var reply = comment("r1", OTHER, CommentStatus.VISIBLE, "reply");
        final var head = comment("h1", OTHER, CommentStatus.VISIBLE, "head");
        assertNull(earlierButton(this.view(new CommentThreadDto(head, List.of(reply), false))));

        final var view = this.view(new CommentThreadDto(head, List.of(reply), true));
        final var button = earlierButton(view);
        assertNotNull(button);
        button.click();
        assertEquals(List.of("earlier h1"), this.calls);
        assertEquals(List.of(view), this.threads);
    }

    @Test
    @DisplayName("showAllReplies replaces the replies and removes the button")
    void testShowAllReplies() {
        final var head = comment("h1", OTHER, CommentStatus.VISIBLE, "head");
        final var view = this
                .view(new CommentThreadDto(head, List.of(comment("r3", OTHER, CommentStatus.VISIBLE, "three")), true));
        view.showAllReplies(List.of(comment("r1", OTHER, CommentStatus.VISIBLE, "one"),
                comment("r2", OTHER, CommentStatus.VISIBLE, "two"),
                comment("r3", OTHER, CommentStatus.VISIBLE, "three")));
        assertNull(earlierButton(view));
        assertEquals("[head][one][two][three]", texts(view, "comment-content"));
    }

    @Test
    @DisplayName("showAllReplies with no replies removes the replies and the button")
    void testShowAllReplies_empty() {
        final var head = comment("h1", OTHER, CommentStatus.VISIBLE, "head");
        final var view =
                this.view(new CommentThreadDto(head, List.of(comment("r1", OTHER, CommentStatus.VISIBLE, "x")), true));
        view.showAllReplies(List.of());
        assertNull(earlierButton(view));
        assertTrue(all(view, Div.class).stream().noneMatch(d -> d.hasClassName("comment-replies")));
        assertEquals("[head]", texts(view, "comment-content"));
    }

    @Test
    @DisplayName("A deleted head with earlier replies still offers the button, which passes its id and disables itself")
    void testDeletedHeadEarlierButton() {
        final var head = comment("h1", OTHER, CommentStatus.DELETED, "secret");
        final var view =
                this.view(new CommentThreadDto(head, List.of(comment("r1", OTHER, CommentStatus.VISIBLE, "x")), true));
        final var button = earlierButton(view);
        assertNotNull(button);
        button.click();
        assertEquals(List.of("earlier h1"), this.calls);
        assertFalse(button.isEnabled(), "a second click must not start a second load");
    }

    @Test
    @DisplayName("A deleted head shows [deleted] and no actions")
    void testDeletedHead() {
        final var head = comment("h1", OTHER, CommentStatus.DELETED, "secret");
        final var view = this.view(new CommentThreadDto(head, List.of(), false));
        assertEquals("[[deleted]]", texts(view, "comment-content"));
        assertTrue(all(view, Button.class).isEmpty());
    }

    @Test
    @DisplayName("Own comments offer Reply, Edit and Delete; another user's Reply and Report")
    void testActionsByAuthor() {
        final var own = comment("own", ME, CommentStatus.VISIBLE, "mine");
        final var theirs = comment("theirs", OTHER, CommentStatus.VISIBLE, "theirs");
        final var view = this.view(new CommentThreadDto(own, List.of(theirs), false));
        assertEquals(2, all(view, ReplyButton.class).size());
        assertEquals(1, all(view, EditButton.class).size());
        assertEquals(1, all(view, DeleteButton.class).size());
        assertEquals(1, all(view, ReportButton.class).size());
        // Report and Delete first open a confirmation dialog, which needs a UI
        all(view, EditButton.class).getFirst().click();
        all(view, ReplyButton.class).getLast().click();
        assertEquals(List.of("edit own", "reply theirs"), this.calls);
    }

    @Test
    @DisplayName("The header shows a short relative time, and the date in the given pattern from 30 days on")
    void testHeaderTime() {
        final var recent = comment("recent", OTHER, CommentStatus.VISIBLE, "x");
        recent.created = LocalDateTime.now(ZoneId.systemDefault()).minusMinutes(5);
        assertEquals("[user2 · 5m ago]",
                texts(this.view(new CommentThreadDto(recent, List.of(), false)), "comment-header"));
        final var old = comment("old", OTHER, CommentStatus.VISIBLE, "x");
        old.created = LocalDateTime.now(ZoneId.systemDefault()).minusDays(40);
        assertEquals("[user2 · " + old.created.format(DateTimeFormatter.ofPattern(DATE_PATTERN, Locale.ENGLISH)) + "]",
                texts(this.view(new CommentThreadDto(old, List.of(), false)), "comment-header"));
    }
}
