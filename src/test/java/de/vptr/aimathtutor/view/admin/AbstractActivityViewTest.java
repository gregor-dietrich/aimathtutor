package de.vptr.aimathtutor.view.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.datepicker.DatePicker;
import com.vaadin.flow.component.textfield.TextField;

import de.vptr.aimathtutor.dto.ActivityFilter;

/** The behaviour the two activity lists share. */
abstract class AbstractActivityViewTest extends AbstractAdminListViewTest {

    private static final ActivityFilter NO_CONDITION = new ActivityFilter(null, null, null);
    private static final LocalDate DAY = LocalDate.of(2026, 3, 10);

    /** The filter of every load, in order. */
    final List<ActivityFilter> asked = new ArrayList<>();

    /** The tooltip of the view's search button. */
    abstract String searchTooltip();

    @Test
    @DisplayName("all fields reach the filter together, also through the search button")
    void testFilters_everyField() {
        this.navigate();
        assertEquals(List.of(NO_CONDITION), this.asked);

        this.fillSearchAndDates("needle", DAY);
        this.clickByName("Filter by Date");
        this.clickByName(this.searchTooltip());

        final var all = new ActivityFilter("needle", DAY, DAY);
        assertEquals(List.of(NO_CONDITION, all, all), this.asked);
    }

    @Test
    @DisplayName("the search button is disabled while its search runs")
    void testSearch_buttonDisabledMeanwhile() {
        this.navigate();
        this.holdResults = true;
        this.clickByName(this.searchTooltip());
        assertFalse(this.buttonByName(this.searchTooltip()).isEnabled());

        this.held.getFirst().run();
        assertTrue(this.buttonByName(this.searchTooltip()).isEnabled());
    }

    @Test
    @DisplayName("a date works alone, and Refresh keeps the filters")
    void testFilters_dateAloneAndRefresh() {
        this.navigate();
        this.find(DatePicker.class, "Start Date").setValue(DAY);
        this.asked.clear();

        this.clickByName("Filter by Date");
        this.clickRefresh();

        final var filter = new ActivityFilter(null, DAY, null);
        assertEquals(List.of(filter, filter), this.asked);
    }

    @Test
    @DisplayName("an unreadable field and reversed dates load nothing and warn")
    void testFilters_refused() {
        this.navigate();
        this.asked.clear();

        this.assertDatesRefused(this.asked);
    }

    @Test
    @DisplayName("Reset Filters loads once, without a condition, also with an unreadable date")
    void testReset() {
        this.navigate();
        final var search = this.find(TextField.class, "Search");
        final var start = this.find(DatePicker.class, "Start Date");
        final var end = this.find(DatePicker.class, "End Date");

        for (final var text : List.of("needle", "")) {
            search.setValue(text);
            end.setValue(DAY);
            typeUnreadable(start);
            assertTrue(start.isInvalid());
            this.asked.clear();

            this.clickByText("Reset Filters");

            assertEquals(List.of(NO_CONDITION), this.asked);
            assertFalse(start.isInvalid());
            assertTrue(end.isEmpty());
            assertTrue(search.isEmpty());
        }
    }
}
