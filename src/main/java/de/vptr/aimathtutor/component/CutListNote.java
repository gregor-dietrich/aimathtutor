package de.vptr.aimathtutor.component;

import com.vaadin.flow.component.html.Span;

import de.vptr.aimathtutor.dto.LimitedList;

/**
 * Says that a list shows only the first of its matches. Hidden unless the list was cut.
 */
public class CutListNote extends Span {

    private final String noun;

    /**
     * Creates the note, hidden.
     *
     * @param noun
     *            the plural name of what is listed
     */
    public CutListNote(final String noun) {
        this.noun = noun;
        this.getElement().setAttribute("role", "status");
        this.getStyle().set("color", "var(--vaadin-text-color-secondary)");
        this.setVisible(false);
    }

    /**
     * Shows the note if the list was cut, and hides it otherwise.
     *
     * @param list
     *            the list now on the page
     */
    public void update(final LimitedList<?> list) {
        this.setText(
                "Showing the first " + list.items().size() + " " + this.noun + ". Narrow the filters to see others.");
        this.setVisible(list.cut());
    }
}
