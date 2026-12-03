package de.vptr.aimathtutor.component.dashboard;

import java.util.List;

import jakarta.annotation.Nullable;

import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.ElementFactory;

import de.vptr.aimathtutor.dto.StudentSessionViewDto;
import de.vptr.aimathtutor.util.AppStyles;
import de.vptr.aimathtutor.util.RelativeTimeUtil;

/**
 * Styled list of recent student sessions with relative timestamps.
 */
public class RecentActivityFeed extends VerticalLayout {

    /**
     * Creates an activity feed with the given sessions.
     *
     * @param sessions
     *            the list of recent sessions (may be null or empty)
     * @param datePattern
     *            the configured date pattern, for sessions 30 days or older
     */
    public RecentActivityFeed(@Nullable final List<StudentSessionViewDto> sessions, final String datePattern) {
        setPadding(true);
        setSpacing(false);
        setWidthFull();
        addClassName(AppStyles.LIST_CARD);

        final var title = new Span("Recent Activity (7 days)");
        title.addClassName(AppStyles.LIST_CARD_TITLE);
        add(title);

        if (sessions == null || sessions.isEmpty()) {
            final var empty = new Span("No recent activity");
            empty.addClassName(AppStyles.LIST_CARD_EMPTY);
            add(empty);
            return;
        }

        for (final var session : sessions) {
            final var item = new VerticalLayout();
            item.setPadding(false);
            item.setSpacing(false);
            item.addClassName(AppStyles.LIST_CARD_ROW);

            final var line = new Span();
            final var userName = session.username != null ? session.username : "Unknown";
            final var exTitle = session.exerciseTitle != null ? session.exerciseTitle : "Unknown";
            final var time =
                    RelativeTimeUtil.format(session.endTime != null ? session.endTime : session.startTime, datePattern);
            line.getElement().appendChild(ElementFactory.createStrong(userName),
                    Element.createText(" — " + exTitle + " — " + time));
            line.getStyle().set("font-size", "13px").set("color", "var(--vaadin-text-color)");

            item.add(line);
            add(item);
        }
    }
}
