package de.vptr.aimathtutor.component.layout;

import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.ComponentEventListener;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.datepicker.DatePicker;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;

import de.vptr.aimathtutor.component.button.FilterButton;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

/**
 * Small composite layout containing two date pickers and a filter button. Parent views can read the selected dates.
 */
public class DateFilterLayout extends HorizontalLayout {

    private static final String FIELD_WIDTH = "150px";

    private final DatePicker startDatePicker;
    private final DatePicker endDatePicker;

    /**
     * Constructs a DateFilterLayout with start and end date pickers and a filter button.
     *
     * @param filterAction
     *            the action to perform when the filter button is clicked
     */
    public DateFilterLayout(final ComponentEventListener<ClickEvent<Button>> filterAction) {
        this.setAlignItems(Alignment.END);
        this.setSpacing(true);

        this.startDatePicker = new DatePicker("Start Date");
        this.startDatePicker.setWidth(FIELD_WIDTH);

        this.endDatePicker = new DatePicker("End Date");
        this.endDatePicker.setWidth(FIELD_WIDTH);

        this.add(this.startDatePicker, this.endDatePicker, new FilterButton(filterAction, "Filter by Date"));
    }

    /**
     * Get the start date picker component. The returned instance is the live component used by the layout.
     *
     * @return start date picker
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP",
            justification = "Expose DatePicker so parent views can wire listeners and read values")
    public DatePicker getStartDatePicker() {
        return this.startDatePicker;
    }

    /**
     * Get the end date picker component. The returned instance is the live component used by the layout.
     *
     * @return end date picker
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP",
            justification = "Expose DatePicker so parent views can wire listeners and read values")
    public DatePicker getEndDatePicker() {
        return this.endDatePicker;
    }
}
