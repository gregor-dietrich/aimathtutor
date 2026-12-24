package de.vptr.aimathtutor.view.admin;

import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What every admin list view does alike. */
abstract class AbstractAdminListViewTest extends AdminListViewTestSupport {

    @Test
    @DisplayName("the result of a Refresh that arrives after a later one is dropped")
    void testRefresh_outdatedResultDropped() {
        this.navigate();
        this.holdResults = true;
        this.clickRefresh();
        final var outdated = List.copyOf(this.held);
        this.held.clear();
        this.clickRefresh();
        this.held.forEach(Runnable::run);
        final var shown = this.grid().getDataProvider();

        outdated.forEach(Runnable::run);

        assertSame(shown, this.grid().getDataProvider());
    }
}
