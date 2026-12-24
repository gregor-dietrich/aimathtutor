package de.vptr.aimathtutor.view.admin;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.binder.Binder;
import com.vaadin.flow.data.provider.Query;
import com.vaadin.flow.router.Route;

import de.vptr.aimathtutor.component.button.CreateButton;
import de.vptr.aimathtutor.component.button.DeleteButton;
import de.vptr.aimathtutor.component.button.EditButton;
import de.vptr.aimathtutor.component.button.ManageUsersButton;
import de.vptr.aimathtutor.component.button.RefreshButton;
import de.vptr.aimathtutor.component.button.RemoveUserButton;
import de.vptr.aimathtutor.component.dialog.FormDialog;
import de.vptr.aimathtutor.component.layout.SearchLayout;
import de.vptr.aimathtutor.dto.UserGroupDto;
import de.vptr.aimathtutor.dto.UserGroupFilter;
import de.vptr.aimathtutor.dto.UserGroupViewDto;
import de.vptr.aimathtutor.dto.UserViewDto;
import de.vptr.aimathtutor.service.UserGroupService;
import de.vptr.aimathtutor.service.UserService;
import de.vptr.aimathtutor.util.AdminFilterUtil;
import de.vptr.aimathtutor.util.AppStyles;
import de.vptr.aimathtutor.util.AsyncDataLoader;
import de.vptr.aimathtutor.util.NotificationUtil;
import de.vptr.aimathtutor.util.ServiceRejectionUtil;
import de.vptr.aimathtutor.util.UlidUtil;

/**
 * Admin view for managing user groups and their memberships.
 */
@Route(value = "admin/user-groups", layout = AdminMainLayout.class)
@SuppressWarnings("NullAway")
public class AdminUserGroupsView extends AbstractAdminView {
    private static final Logger LOG = Logger.getLogger(AdminUserGroupsView.class);

    private static final String LOAD_ERROR = "Failed to load groups. Please try again.";

    @Inject
    private transient UserGroupService groupService;
    @Inject
    private transient UserService userService;

    private transient Grid<UserGroupViewDto> grid;
    private transient TextField searchField;
    private transient Button searchButton;
    private transient TextField userPublicIdField;

    private transient Dialog groupDialog;
    private transient Binder<UserGroupDto> binder;
    private transient UserGroupDto currentGroup;

    // User management components
    private transient Dialog userManagementDialog;
    private transient Grid<UserViewDto> userGrid;
    private transient ComboBox<UserViewDto> availableUsersCombo;
    private transient UserGroupViewDto selectedGroup;

    /** The last applied filter, loaded again after a write so the list keeps it. */
    @Nullable
    private UserGroupFilter appliedFilter;

    /**
     * Construct the admin view for managing user groups.
     */
    public AdminUserGroupsView() {
        this.setSizeFull();
        this.setPadding(true);
        this.setSpacing(true);
    }

    @Override
    protected void loadData() {
        this.applyFilters();
    }

    /** Loads the groups that meet the conditions of all filled filter fields. */
    private void applyFilters() {
        if (this.readFilters()) {
            this.reloadGroups();
        }
    }

    /**
     * Takes the filter fields into the applied filter.
     *
     * @return false if they are refused (warning shown); the applied filter then stays as it was
     */
    private boolean readFilters() {
        final var userPublicId = this.userPublicIdField.getValue();
        final var byUser = !userPublicId.isBlank();
        this.userPublicIdField.setInvalid(byUser && !UlidUtil.isValid(userPublicId));
        if (!AdminFilterUtil.checkReadable(this.userPublicIdField)) {
            return false;
        }
        this.appliedFilter = new UserGroupFilter(this.searchField.getValue(), byUser ? userPublicId : null);
        return true;
    }

    /** The query of the last applied filter. Call it on the UI thread: it captures the session's credentials. */
    private Supplier<List<UserGroupViewDto>> appliedQuery() {
        final var filter = this.appliedFilter;
        final var credentials = this.authService.currentSessionCredentials();
        return () -> this.groupService.findGroups(credentials, filter);
    }

    /** Loads the last applied filter again, without reading the fields. */
    private void reloadGroups() {
        LOG.info("Starting async group loading");
        AsyncDataLoader.load(this.appliedQuery(), this, this.ifLatest(this.grid::setItems), LOAD_ERROR);
    }

    /**
     * Construct the UI for managing user groups.
     */
    @Override
    protected void buildUi() {
        this.removeAll();

        final var header = new H2("User Groups");
        final var searchLayout = this.createSearchLayout();
        final var buttonLayout = this.createButtonLayout();
        this.createGrid();
        this.groupDialog = new FormDialog();
        this.userManagementDialog = new FormDialog();

        this.add(header, searchLayout, buttonLayout, this.grid);
    }

    private HorizontalLayout createSearchLayout() {
        final var searchLayout = new SearchLayout(this::applyFilters, ignored -> this.searchGroups(),
                "Search by name...", "Search Groups");

        this.searchButton = searchLayout.getButton();
        this.searchField = searchLayout.getTextfield();

        // User public ID filter
        final var userFilterLayout = new HorizontalLayout();
        userFilterLayout.setAlignItems(Alignment.END);
        userFilterLayout.setSpacing(true);
        final var userPublicIdInput = new TextField();
        userPublicIdInput.setPlaceholder("Enter User Public ID...");
        userPublicIdInput.setAriaLabel("User Public ID");
        userPublicIdInput.setWidth("200px");
        userPublicIdInput.setPattern("^[0-7][0-9A-HJKMNP-TV-Z]{25}$");
        userPublicIdInput.setErrorMessage("Invalid ULID format");
        userPublicIdInput.addValueChangeListener(e -> userPublicIdInput.setInvalid(false));
        final var userFilterButton = new Button("Filter by User", ignored -> this.applyFilters());
        userFilterLayout.add(userPublicIdInput, userFilterButton);
        this.userPublicIdField = userPublicIdInput;

        searchLayout.add(userFilterLayout);
        return searchLayout;
    }

    private HorizontalLayout createButtonLayout() {
        final var layout = new HorizontalLayout();
        layout.setSpacing(true);

        final var createButton = new CreateButton(ignored -> this.openGroupDialog(null));
        final var refreshButton = new RefreshButton(ignored -> this.applyFilters());

        layout.add(createButton, refreshButton);
        return layout;
    }

    private void createGrid() {
        this.grid = new Grid<>(UserGroupViewDto.class, false);
        this.grid.addThemeVariants(GridVariant.ROW_STRIPES);
        this.grid.setSizeFull();

        // Make the name column clickable
        this.grid.addComponentColumn(group -> {
            final var nameSpan = new Span(group.name);
            nameSpan.addClassName(AppStyles.GRID_LINK);
            nameSpan.addClickListener(ignored -> this.openGroupDialog(group));
            return nameSpan;
        }).setHeader("Name").setFlexGrow(2);

        this.grid.addColumn(group -> group.userCount).setHeader("User Count").setWidth("120px").setFlexGrow(0);

        // Add action column
        this.grid.addComponentColumn(this::createActionButtons).setHeader("Actions").setWidth("180px").setFlexGrow(0);
    }

    private HorizontalLayout createActionButtons(final UserGroupViewDto group) {
        final var layout = new HorizontalLayout();
        layout.setSpacing(true);

        final var editButton = new EditButton(ignored -> this.openGroupDialog(group));
        final var deleteButton = new DeleteButton(ignored -> this.deleteGroup(group));
        final var manageUsersButton = new ManageUsersButton(ignored -> this.openUserManagementDialog(group));

        layout.add(editButton, deleteButton, manageUsersButton);
        return layout;
    }

    private void openGroupDialog(final UserGroupViewDto group) {
        this.groupDialog.removeAll();
        this.currentGroup = group != null ? group.toUserGroupDto() : new UserGroupDto();

        this.binder = new Binder<>(UserGroupDto.class);

        final var title = new H3(group != null ? "Edit Group" : "Create Group");

        final var form = new FormLayout();
        form.setResponsiveSteps(new FormLayout.ResponsiveStep("0", 1));

        form.add(createNameField(this.binder, group1 -> group1.name, (group1, value) -> group1.name = value));

        // Button layout
        final var buttonLayout = new HorizontalLayout();
        buttonLayout.setSpacing(true);

        final var saveButton = new Button("Save", ignored -> this.saveGroup());
        saveButton.addThemeVariants(ButtonVariant.PRIMARY);

        final var cancelButton = new Button("Cancel", ignored -> this.groupDialog.close());
        cancelButton.addThemeVariants(ButtonVariant.TERTIARY);

        buttonLayout.add(saveButton, cancelButton);

        final var dialogLayout = new VerticalLayout(title, form, buttonLayout);
        dialogLayout.setSpacing(true);
        dialogLayout.setPadding(false);
        dialogLayout.setSizeFull();

        this.groupDialog.add(dialogLayout);

        // Load current group data
        this.binder.readBean(this.currentGroup);

        this.groupDialog.open();
    }

    private void saveGroup() {
        if (!writeForm(this.binder, this.currentGroup)) {
            return;
        }
        ServiceRejectionUtil.runWrite(() -> {
            if (this.currentGroup.publicId == null) {
                this.groupService.createGroup(this.currentGroup);
                NotificationUtil.showSuccess("Group created successfully");
            } else {
                this.groupService.updateGroup(this.currentGroup.publicId, this.currentGroup);
                NotificationUtil.showSuccess("Group updated successfully");
            }
            this.groupDialog.close();
            this.reloadGroups();
        }, "Failed to save group.");
    }

    private void deleteGroup(final UserGroupViewDto group) {
        ServiceRejectionUtil.runWrite(() -> {
            if (this.groupService.deleteGroup(group.publicId)) {
                NotificationUtil.showSuccess("Group deleted successfully");
                this.reloadGroups();
            } else {
                NotificationUtil.showError("Failed to delete group");
            }
        }, "Failed to delete group.");
    }

    private void searchGroups() {
        if (this.readFilters()) {
            this.loadSearch(this.searchButton, this.appliedQuery(), this.grid::setItems, LOAD_ERROR);
        }
    }

    private void openUserManagementDialog(final UserGroupViewDto group) {
        this.selectedGroup = group;
        this.userManagementDialog.removeAll();

        final var title = new H3("Manage Users for Group: " + group.name);

        // Create user grid
        this.userGrid = new Grid<>(UserViewDto.class, false);
        this.userGrid.addThemeVariants(GridVariant.ROW_STRIPES);
        this.userGrid.setHeight("300px");

        this.userGrid.addColumn(user -> user.publicId).setHeader("ID").setWidth("140px").setFlexGrow(0);
        this.userGrid.addColumn(user -> user.username).setHeader("Username").setFlexGrow(1);
        this.userGrid.addColumn(user -> user.email != null ? user.email : "no email").setHeader("Email").setFlexGrow(1);

        // Add remove button column
        this.userGrid.addComponentColumn(user -> new RemoveUserButton(ignored -> this.removeUserFromGroup(user)))
                .setHeader("Actions").setWidth("120px").setFlexGrow(0);

        // Create add user section
        final var addUserLayout = new HorizontalLayout();
        addUserLayout.setAlignItems(Alignment.END);
        addUserLayout.setSpacing(true);

        this.availableUsersCombo = new ComboBox<>("Add User");
        this.availableUsersCombo.setItemLabelGenerator(
                user -> user.username + " (" + (user.email != null ? user.email : "no email") + ")");
        this.availableUsersCombo.setWidth("300px");
        this.availableUsersCombo.setPlaceholder("Select a user to add...");

        final var addButton = new Button("Add User", ignored -> this.addUserToGroup());
        addButton.addThemeVariants(ButtonVariant.PRIMARY);

        addUserLayout.add(this.availableUsersCombo, addButton);

        // Button layout
        final var buttonLayout = new HorizontalLayout();
        buttonLayout.setSpacing(true);

        final var refreshButton = new RefreshButton(ignored -> this.loadGroupUsers());
        final var closeButton = new Button("Close", ignored -> this.userManagementDialog.close());
        closeButton.addThemeVariants(ButtonVariant.TERTIARY);

        buttonLayout.add(refreshButton, closeButton);

        final var dialogLayout = new VerticalLayout(title, this.userGrid, addUserLayout, buttonLayout);
        dialogLayout.setSpacing(true);
        dialogLayout.setPadding(false);
        dialogLayout.setSizeFull();

        this.userManagementDialog.add(dialogLayout);

        // Load current users and available users
        this.loadGroupUsers();

        this.userManagementDialog.open();
    }

    /** The dialog's data: the group's members, and every other user for the combo. */
    private record GroupMembers(List<UserViewDto> members, List<UserViewDto> available) {
    }

    private void loadGroupUsers() {
        this.loadGroupUsers(() -> {
        });
    }

    /** Loads the dialog's lists, then runs {@code afterLoad}, which a refused or failed load never reaches. */
    private void loadGroupUsers(final Runnable afterLoad) {
        final var credentials = this.authService.currentSessionCredentials();
        final var groupPublicId = this.selectedGroup.publicId;
        AsyncDataLoader.load(() -> {
            final var members = this.groupService.getUsersInGroup(credentials, groupPublicId);
            final var memberPublicIds = members.stream().map(user -> user.publicId).collect(Collectors.toSet());
            final var available = this.userService.getAllUsers(credentials).stream()
                    .filter(user -> !memberPublicIds.contains(user.publicId)).toList();
            return new GroupMembers(members, available);
        }, this, result -> {
            // The dialog may show another group by now
            if (Objects.equals(groupPublicId, this.selectedGroup.publicId)) {
                this.userGrid.setItems(result.members());
                this.availableUsersCombo.setItems(result.available());
            }
            afterLoad.run();
        }, "Failed to load group members. Please try again.");
    }

    private void addUserToGroup() {
        final var selectedUser = this.availableUsersCombo.getValue();
        if (selectedUser == null) {
            NotificationUtil.showWarning("Please select a user to add");
            return;
        }

        // Check if user is already in the group
        final var currentUsers = this.userGrid.getDataProvider().fetch(new Query<>()).collect(Collectors.toList());
        final boolean alreadyInGroup =
                currentUsers.stream().anyMatch(user -> Objects.equals(user.publicId, selectedUser.publicId));

        if (alreadyInGroup) {
            NotificationUtil.showWarning("User is already a member of this group");
            this.availableUsersCombo.clear();
            return;
        }

        ServiceRejectionUtil.runWrite(() -> {
            this.groupService.addUserToGroup(selectedUser.publicId, this.selectedGroup.publicId);
            NotificationUtil.showSuccess("User added to group successfully");
            // The dialog's lists, then the groups grid's user counts: one after the other, so a refusal shows once
            this.loadGroupUsers(this::reloadGroups);
            this.availableUsersCombo.clear();
        }, "Failed to add user to group.");
    }

    private void removeUserFromGroup(final UserViewDto user) {
        ServiceRejectionUtil.runWrite(() -> {
            if (this.groupService.removeUserFromGroup(user.publicId, this.selectedGroup.publicId)) {
                NotificationUtil.showSuccess("User removed from group successfully");
                // The dialog's lists, then the groups grid's user counts: one after the other, so a refusal shows once
                this.loadGroupUsers(this::reloadGroups);
            } else {
                NotificationUtil.showError("Failed to remove user from group");
            }
        }, "Failed to remove user from group.");
    }
}
