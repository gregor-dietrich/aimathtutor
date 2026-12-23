package de.vptr.aimathtutor.view.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import com.vaadin.flow.component.textfield.TextField;

import de.vptr.aimathtutor.component.layout.ComponentTrees;
import de.vptr.aimathtutor.dto.UserGroupFilter;
import de.vptr.aimathtutor.dto.UserGroupViewDto;
import de.vptr.aimathtutor.entity.UserGroupEntity;
import de.vptr.aimathtutor.service.UserGroupService;
import de.vptr.aimathtutor.util.NotificationUtil;

@DisplayName("AdminUserGroupsView")
class AdminUserGroupsViewTest extends AbstractAdminListViewTest {

    private static final String USER_ID = "01ARZ3NDEKTSV4RRFFQ69G5FAV";

    @Mock
    private UserGroupService groupService;

    @InjectMocks
    private AdminUserGroupsView view;

    /** The filter of every load, in order. */
    private final List<UserGroupFilter> asked = new ArrayList<>();

    @Override
    AbstractAdminView view() {
        return this.view;
    }

    @SuppressWarnings("NullAway")
    @BeforeEach
    void setUp() {
        when(this.groupService.findGroups(eq(CREDENTIALS), any())).thenAnswer(invocation -> {
            this.asked.add(invocation.getArgument(1));
            return List.of();
        });
    }

    private TextField userField() {
        return ComponentTrees.descendants(this.view, TextField.class)
                .filter(f -> "Enter User Public ID...".equals(f.getPlaceholder())).findFirst().orElseThrow();
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("name and user apply together, survive a write, and clearing the text keeps the user")
    void testFilters_together() {
        this.navigate();
        final var search = this.find(TextField.class, "Search");
        search.setValue("needle");
        this.userField().setValue(USER_ID);
        this.clickByName("Search Groups");
        this.clickByText("Filter by User");
        this.clickRefresh();

        search.setValue("typed since");
        when(this.groupService.deleteGroup("gone")).thenReturn(true);
        final var group = new UserGroupViewDto(new UserGroupEntity());
        group.publicId = "gone";
        this.delete(group);
        search.clear();

        final var both = new UserGroupFilter("needle", USER_ID);
        assertEquals(
                List.of(new UserGroupFilter(null, null), both, both, both, both, new UserGroupFilter(null, USER_ID)),
                this.asked);
    }

    @Test
    @DisplayName("an invalid user ID loads nothing and warns, until it is corrected")
    void testFilters_invalidUserId() {
        this.navigate();
        this.asked.clear();
        final var userField = this.userField();
        userField.setValue("nobody");

        this.clickByName("Search Groups");
        this.clickByText("Filter by User");
        this.clickRefresh();

        assertEquals(List.of(), this.asked);
        assertEquals("Invalid ULID format", userField.getErrorMessage());
        this.notifications.verify(() -> NotificationUtil.showWarning(INVALID_FIELD_WARNING), times(3));

        userField.setValue(USER_ID);
        this.clickRefresh();
        assertFalse(userField.isInvalid());
        assertEquals(List.of(new UserGroupFilter(null, USER_ID)), this.asked);
    }
}
