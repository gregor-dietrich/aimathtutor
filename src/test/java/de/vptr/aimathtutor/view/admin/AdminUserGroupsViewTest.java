package de.vptr.aimathtutor.view.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.textfield.TextField;

import de.vptr.aimathtutor.component.button.ManageUsersButton;
import de.vptr.aimathtutor.component.dialog.FormDialog;
import de.vptr.aimathtutor.component.layout.ComponentTrees;
import de.vptr.aimathtutor.dto.UserGroupDto;
import de.vptr.aimathtutor.dto.UserGroupFilter;
import de.vptr.aimathtutor.dto.UserGroupViewDto;
import de.vptr.aimathtutor.dto.UserViewDto;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.entity.UserGroupEntity;
import de.vptr.aimathtutor.service.UserGroupService;
import de.vptr.aimathtutor.service.UserService;
import de.vptr.aimathtutor.util.NotificationUtil;

@DisplayName("AdminUserGroupsView")
class AdminUserGroupsViewTest extends AbstractAdminListViewTest {

    private static final String USER_ID = "01ARZ3NDEKTSV4RRFFQ69G5FAV";

    @Mock
    private UserGroupService groupService;

    @Mock
    private UserService userService;

    @InjectMocks
    private AdminUserGroupsView view;

    /** The filter of every load, in order. */
    private final List<UserGroupFilter> asked = new ArrayList<>();

    @Override
    AbstractAdminView view() {
        return this.view;
    }

    @BeforeEach
    void setUp() {
        when(this.groupService.findGroups(eq(CREDENTIALS), any())).thenAnswer(invocation -> {
            this.asked.add(invocation.getArgument(1));
            return List.of();
        });
    }

    private static UserGroupViewDto group(final String publicId) {
        final var group = new UserGroupViewDto(new UserGroupEntity());
        group.publicId = publicId;
        return group;
    }

    private TextField userField() {
        return ComponentTrees.descendants(this.view, TextField.class)
                .filter(f -> "Enter User Public ID...".equals(f.getPlaceholder())).findFirst().orElseThrow();
    }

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
        this.delete(group("gone"));
        search.clear();

        final var both = new UserGroupFilter("needle", USER_ID);
        assertEquals(
                List.of(new UserGroupFilter(null, null), both, both, both, both, new UserGroupFilter(null, USER_ID)),
                this.asked);
    }

    @SuppressWarnings("unchecked")
    @Test
    @DisplayName("members that arrive after another group's dialog has opened are dropped, the groups still reload")
    void testMembers_ofEarlierDialogDropped() {
        final var member = new UserViewDto(new UserEntity());
        member.publicId = "member";
        final var candidate = new UserViewDto(new UserEntity());
        candidate.publicId = "candidate";
        when(this.groupService.getUsersInGroup(CREDENTIALS, "first")).thenReturn(List.of(member));
        when(this.userService.getAllUsers(CREDENTIALS)).thenReturn(List.of(candidate));
        final var content = ArgumentCaptor.forClass(Component.class);
        // The dialog needs a UI to open; take its content instead
        try (var dialogs = mockConstruction(FormDialog.class)) {
            this.navigate();
            this.rowButton(group("first"), ManageUsersButton.class).click();
            final var dialog = dialogs.constructed().getLast();
            verify(dialog).add(content.capture());
            this.holdResults = true;
            ComponentTrees.descendants(content.getValue(), ComboBox.class).findFirst().orElseThrow()
                    .setValue(candidate);
            clickByText(content.getValue(), "Add User");
            this.rowButton(group("second"), ManageUsersButton.class).click();
            verify(dialog, times(2)).add(content.capture());
        }
        this.asked.clear();

        this.held.get(1).run();
        this.held.get(0).run();

        final var members = ComponentTrees.descendants(content.getValue(), Grid.class).findFirst().orElseThrow();
        assertEquals(0, members.getListDataView().getItemCount());
        assertEquals(1, this.asked.size(), "the member counts of the groups");
    }

    @Test
    @DisplayName("a save sends the version that was loaded, so that a stale one is refused")
    void testSave_loadedVersion() {
        final var row = group("edited");
        row.name = "Name";
        row.version = 7L;

        clickByText(this.editDialog(() -> row), "Save");

        final var saved = ArgumentCaptor.forClass(UserGroupDto.class);
        verify(this.groupService).updateGroup(eq("edited"), saved.capture());
        assertEquals(7L, saved.getValue().version);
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
