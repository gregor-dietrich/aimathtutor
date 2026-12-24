package de.vptr.aimathtutor.component.layout;

import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.ComponentEventListener;
import com.vaadin.flow.component.Key;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.textfield.TextField;

import de.vptr.aimathtutor.component.button.SearchButton;
import de.vptr.aimathtutor.util.SearchPatternUtil;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

/**
 * Composite layout containing a search text field and a search button. The component wires default Enter key handling
 * and exposes internal components for parent views to reuse.
 */
public class SearchLayout extends HorizontalLayout {

    private final Button button;
    private final TextField textField;

    /**
     * Creates the search row of a filtered list.
     *
     * @param onCleared
     *            run when the search text is cleared
     * @param searchAction
     *            click listener for the search button, also run by Enter
     * @param placeholderText
     *            placeholder text shown in the text field
     * @param tooltipText
     *            tooltip text for the button
     */
    public SearchLayout(final Runnable onCleared, final ComponentEventListener<ClickEvent<Button>> searchAction,
            final String placeholderText, final String tooltipText) {
        this.setAlignItems(Alignment.END);
        this.setSpacing(true);

        this.textField = new TextField("Search");
        this.textField.setClearButtonVisible(true);
        this.textField.setPlaceholder(placeholderText);
        this.textField.setWidth("300px");
        this.textField.addValueChangeListener(event -> {
            if (SearchPatternUtil.trimToNull(event.getValue()) == null) {
                onCleared.run();
            }
        });

        this.button = new SearchButton(searchAction, tooltipText);

        this.textField.addKeyPressListener(Key.ENTER, event -> {
            if (this.button.isEnabled()) {
                searchAction.onComponentEvent(new ClickEvent<>(this.button));
            }
        });

        this.add(this.textField, this.button);
    }

    /**
     * Return the internal search button. Useful to trigger a search from the parent view or to attach additional
     * listeners.
     *
     * @return the search button
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP",
            justification = "Expose button intentionally so parent views can trigger searches or reuse it")
    public Button getButton() {
        return this.button;
    }

    /**
     * Return the text field used for entering the search term. Parent views can read or set the value and attach
     * listeners as needed.
     *
     * @return the search text field
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP",
            justification = "Expose textField intentionally so parent views can read/set value and attach listeners")
    public TextField getTextfield() {
        return this.textField;
    }
}
