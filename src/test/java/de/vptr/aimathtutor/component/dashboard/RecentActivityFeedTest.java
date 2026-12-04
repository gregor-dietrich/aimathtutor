package de.vptr.aimathtutor.component.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.dom.Element;

import de.vptr.aimathtutor.dto.StudentSessionViewDto;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.entity.StudentSessionEntity;
import de.vptr.aimathtutor.entity.UserEntity;

@DisplayName("RecentActivityFeed - the activity line: user text as text, and time")
class RecentActivityFeedTest {

    private static final String HOSTILE = "<img src=x onerror=alert(1)>\"&";
    // Differs from the shipped app.date.format and from the bean default, so a hard-coded pattern fails
    private static final String DATE_PATTERN = "yyyy/MM/dd";

    /** The element and every element below it; text nodes have neither children nor properties. */
    private static Stream<Element> descendants(final Element root) {
        return Stream.concat(Stream.of(root),
                root.getChildren().filter(e -> !e.isTextNode()).flatMap(RecentActivityFeedTest::descendants));
    }

    private static Element line(final StudentSessionViewDto session) {
        return line(session, DATE_PATTERN);
    }

    /** The activity line: a strong element with the username, then one text node with the rest. */
    private static Element line(final StudentSessionViewDto session, final String datePattern) {
        final var feed = new RecentActivityFeed(List.of(session), datePattern);
        final var line = descendants(feed.getElement()).filter(
                e -> e.getChildCount() > 0 && !e.getChild(0).isTextNode() && "strong".equals(e.getChild(0).getTag()))
                .findFirst();
        assertTrue(line.isPresent(), "no element starts with a strong element");
        assertEquals(2, line.get().getChildCount());
        assertTrue(line.get().getChild(1).isTextNode());
        assertTrue(
                descendants(feed.getElement()).noneMatch(e -> e.getPropertyNames().anyMatch(p -> p.endsWith("HTML"))),
                "an element sets markup through a property");
        return line.get();
    }

    private static StudentSessionViewDto session(final String username, final String title) {
        final var user = new UserEntity();
        user.username = username;
        final var exercise = new ExerciseEntity();
        exercise.title = title;
        final var session = new StudentSessionEntity();
        session.user = user;
        session.exercise = exercise;
        return new StudentSessionViewDto(session);
    }

    @Test
    @DisplayName("Hostile username and exercise title are shown as text")
    void testConstructor_showsUserTextAsText() {
        final var line = line(session(HOSTILE, HOSTILE));
        assertEquals(HOSTILE, line.getChild(0).getText());
        assertTrue(line.getChild(1).getText().startsWith(" — " + HOSTILE + " — "));
    }

    @Test
    @DisplayName("Null username and exercise title render as Unknown")
    @SuppressWarnings("NullAway")
    void testConstructor_nullTextIsUnknown() {
        final var line = line(session(null, null));
        assertEquals("Unknown", line.getChild(0).getText());
        assertTrue(line.getChild(1).getText().startsWith(" — Unknown — "));
    }

    @Test
    @DisplayName("A session 30 days or older shows its date in the given pattern")
    void testConstructor_oldSessionShowsDate() {
        final var dto = session("alice", "Fractions");
        dto.endTime = LocalDateTime.now(ZoneId.systemDefault()).minusDays(40);
        final var text = line(dto).getChild(1).getText();
        assertTrue(
                text.endsWith(" — " + dto.endTime.format(DateTimeFormatter.ofPattern(DATE_PATTERN, Locale.ENGLISH))));
    }

    @Test
    @DisplayName("Markup in the date pattern is shown as text")
    void testConstructor_showsDateAsText() {
        final var dto = session("alice", "Fractions");
        dto.endTime = LocalDateTime.now(ZoneId.systemDefault()).minusDays(40);
        final var text = line(dto, "'<img src=x onerror=alert(1)>'yyyy").getChild(1).getText();
        assertTrue(text.endsWith(" — <img src=x onerror=alert(1)>" + dto.endTime.getYear()));
    }
}
