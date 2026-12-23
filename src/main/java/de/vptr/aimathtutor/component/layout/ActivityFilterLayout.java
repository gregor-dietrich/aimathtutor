package de.vptr.aimathtutor.component.layout;

import jakarta.annotation.Nullable;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.datepicker.DatePicker;

import de.vptr.aimathtutor.dto.ActivityFilter;
import de.vptr.aimathtutor.util.AdminFilterUtil;

/**
 * The filter row of the admin session and progress lists: a search field, a date range and a reset button.
 */
public final class ActivityFilterLayout extends SearchLayout {

    private final DatePicker startDatePicker;
    private final DatePicker endDatePicker;

    /**
     * Creates the filter row.
     *
     * @param placeholder
     *            the placeholder of the search field
     * @param searchTooltip
     *            the tooltip of the search button
     * @param onSearch
     *            run by the search button and Enter
     * @param onApply
     *            run by every other control that applies the filters
     */
    public ActivityFilterLayout(final String placeholder, final String searchTooltip, final Runnable onSearch,
            final Runnable onApply) {
        super(onApply, ignored -> onSearch.run(), placeholder, searchTooltip);

        final var dateFilterLayout = new DateFilterLayout(ignored -> onApply.run());
        this.startDatePicker = dateFilterLayout.getStartDatePicker();
        this.endDatePicker = dateFilterLayout.getEndDatePicker();

        this.add(dateFilterLayout, new Button("Reset Filters", ignored -> this.reset(onApply)));
    }

    /**
     * Reads the fields.
     *
     * @return the filter they describe, or null if they are refused (warning shown)
     */
    @Nullable
    public ActivityFilter readFilter() {
        return AdminFilterUtil.checkReadable(this.startDatePicker, this.endDatePicker)
                && AdminFilterUtil.checkDateOrder(this.startDatePicker, this.endDatePicker)
                        ? new ActivityFilter(this.getTextfield().getValue(), this.startDatePicker.getValue(),
                                this.endDatePicker.getValue())
                        : null;
    }

    private void reset(final Runnable onApply) {
        this.startDatePicker.clear();
        this.endDatePicker.clear();
        // Clearing a search text applies the filters by itself
        if (this.getTextfield().isEmpty()) {
            onApply.run();
        } else {
            this.getTextfield().clear();
        }
    }
}
