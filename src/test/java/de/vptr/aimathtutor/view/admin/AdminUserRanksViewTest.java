package de.vptr.aimathtutor.view.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;

import com.vaadin.flow.component.textfield.TextField;

import de.vptr.aimathtutor.dto.UserRankViewDto;
import de.vptr.aimathtutor.entity.UserRankEntity;

@DisplayName("AdminUserRanksView")
class AdminUserRanksViewTest extends AbstractAdminListViewTest {

    @InjectMocks
    private AdminUserRanksView view;

    /** The search of every load, in order. */
    private final List<String> asked = new ArrayList<>();

    @Override
    AbstractAdminView view() {
        return this.view;
    }

    @SuppressWarnings("NullAway")
    @BeforeEach
    void setUp() {
        when(this.userRankService.searchRanks(eq(CREDENTIALS), any())).thenAnswer(invocation -> {
            this.asked.add(invocation.getArgument(1));
            return List.of();
        });
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Refresh and a write keep the applied search, and clearing the text lists everything")
    void testSearch_keptUntilCleared() {
        this.navigate();
        final var search = this.find(TextField.class, "Search");
        search.setValue("needle");
        this.clickByName("Search Ranks");
        this.clickRefresh();

        search.setValue("typed since");
        when(this.userRankService.deleteRank("gone")).thenReturn(true);
        final var rank = new UserRankViewDto(new UserRankEntity());
        rank.publicId = "gone";
        this.delete(rank);
        search.clear();

        assertEquals(List.of("", "needle", "needle", "needle", ""), this.asked);
    }
}
