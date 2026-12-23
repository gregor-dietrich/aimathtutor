package de.vptr.aimathtutor.view.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.renderer.ComponentRenderer;

import de.vptr.aimathtutor.component.button.DeleteButton;
import de.vptr.aimathtutor.component.layout.ComponentTrees;
import de.vptr.aimathtutor.dto.UserRankViewDto;
import de.vptr.aimathtutor.dto.UserViewDto;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.entity.UserRankEntity;
import de.vptr.aimathtutor.service.UserService;

@DisplayName("AdminUsersView")
class AdminUsersViewTest extends AbstractAdminListViewTest {

    @Mock
    private UserService userService;

    @InjectMocks
    private AdminUsersView view;

    /** The search of every load, in order. */
    private final List<String> asked = new ArrayList<>();

    /** What the next load returns. */
    private List<UserViewDto> found = List.of();

    @Override
    AbstractAdminView view() {
        return this.view;
    }

    @SuppressWarnings("NullAway")
    @BeforeEach
    void setUp() {
        when(this.userService.searchUsers(eq(CREDENTIALS), any())).thenAnswer(invocation -> {
            this.asked.add(invocation.getArgument(1));
            return this.found;
        });
    }

    private static UserViewDto user(final String publicId) {
        final var user = new UserViewDto(new UserEntity());
        user.publicId = publicId;
        return user;
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Refresh and a write keep the applied search, and clearing the text lists everything")
    void testSearch_keptUntilCleared() {
        this.navigate();
        final var search = this.find(TextField.class, "Search");
        search.setValue("needle");
        this.clickByName("Search Users");
        this.clickRefresh();

        search.setValue("typed since");
        when(this.userService.deleteUser("gone")).thenReturn(true);
        this.delete(user("gone"));
        search.clear();

        assertEquals(List.of("", "needle", "needle", "needle", ""), this.asked);
    }

    @SuppressWarnings({ "unchecked", "NullAway" })
    @Test
    @DisplayName("the ranks of a load overtaken by a search still apply to the rows of the search")
    void testRanksOfOutdatedLoadApplied() {
        final var rank = new UserRankViewDto(new UserRankEntity());
        rank.publicId = "rank";
        when(this.userRankService.getAllRanks(CREDENTIALS)).thenReturn(List.of(rank));
        this.holdResults = true;
        this.navigate();

        this.holdResults = false;
        final var match = user("match");
        match.rankPublicId = "rank";
        this.found = List.of(match);
        this.clickByName("Search Users");
        this.found = List.of();
        this.held.getFirst().run();

        assertEquals(List.of(match), this.rows());
        final var actions =
                ((ComponentRenderer<?, UserViewDto>) this.<UserViewDto>grid().getColumns().getLast().getRenderer())
                        .createComponent(match);
        assertTrue(ComponentTrees.descendants(actions, DeleteButton.class).findFirst().orElseThrow().isEnabled());
    }
}
