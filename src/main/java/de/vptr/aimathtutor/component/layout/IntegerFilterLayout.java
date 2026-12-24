package de.vptr.aimathtutor.component.layout;

import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.ComponentEventListener;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.textfield.IntegerField;

import de.vptr.aimathtutor.component.button.FilterButton;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

/**
 * Composite layout containing an integer input field and a filter button. Parent views can read the entered integer.
 * Designed for compact numeric filters in list views.
 */
public class IntegerFilterLayout extends HorizontalLayout {

    private final IntegerField integerField;

    /**
     * Constructs an IntegerFilterLayout.
     *
     * @param filterAction
     *            the action to perform when the filter button is clicked
     * @param fieldLabel
     *            the label of the field
     * @param tooltipText
     *            the tooltip of the button
     */
    public IntegerFilterLayout(final ComponentEventListener<ClickEvent<Button>> filterAction, final String fieldLabel,
            final String tooltipText) {
        this.setAlignItems(Alignment.END);
        this.setSpacing(true);

        this.integerField = new IntegerField(fieldLabel);
        this.integerField.setWidth("150px");

        this.add(this.integerField, new FilterButton(filterAction, tooltipText));
    }

    /**
     * Return the integer field used to enter the filter value. Parent views can read or set the value and attach
     * listeners as needed.
     *
     * @return the integer input field
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP",
            justification = "Expose IntegerField intentionally for parent views to read/set values")
    public IntegerField getIntegerField() {
        return this.integerField;
    }
}
