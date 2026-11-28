package de.vptr.aimathtutor.view.admin;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;
import org.vaadin.lineawesome.LineAwesomeIcon;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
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
import com.vaadin.flow.component.textfield.EmailField;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.binder.Binder;
import com.vaadin.flow.data.binder.ValidationException;
import com.vaadin.flow.router.Route;

import de.vptr.aimathtutor.component.button.CreateButton;
import de.vptr.aimathtutor.component.button.DeleteButton;
import de.vptr.aimathtutor.component.button.EditButton;
import de.vptr.aimathtutor.component.button.RefreshButton;
import de.vptr.aimathtutor.component.dialog.FormDialog;
import de.vptr.aimathtutor.component.layout.SearchLayout;
import de.vptr.aimathtutor.dto.Permission;
import de.vptr.aimathtutor.dto.UserDto;
import de.vptr.aimathtutor.dto.UserRankViewDto;
import de.vptr.aimathtutor.dto.UserViewDto;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.service.UserService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.AppStyles;
import de.vptr.aimathtutor.util.AsyncDataLoader;
import de.vptr.aimathtutor.util.DateTimeFormatterUtil;
import de.vptr.aimathtutor.util.LogUtil;
import de.vptr.aimathtutor.util.NotificationUtil;
import de.vptr.aimathtutor.util.ServiceRejectionUtil;
import de.vptr.aimathtutor.view.UserSettingsView;

/**
 * Admin view for managing users: list, edit, create and remove user accounts.
 */
@Route(value = "admin/users", layout = AdminMainLayout.class)
@SuppressWarnings("NullAway")
public class AdminUsersView extends AbstractAdminView {
    private static final Logger LOG = Logger.getLogger(AdminUsersView.class);

    @Inject
    private transient UserService userService;

    @Inject
    private transient DateTimeFormatterUtil dateTimeFormatter;

    private transient Grid<UserViewDto> grid;
    private transient TextField searchField;
    private transient Button searchButton;

    private transient Dialog userDialog;
    private transient Dialog passwordDialog;
    private transient Binder<UserDto> binder;
    private transient UserDto currentUser;
    /** The ranks the caller may assign: those not granting beyond the caller's permissions. */
    private transient List<UserRankViewDto> availableRanks;
    /** Every rank by public ID; a user whose rank is missing here counts as above the caller. */
    private transient Map<String, UserRankViewDto> ranksById = Map.of();

    /**
     * Construct the admin users view and initialize default layout settings.
     */
    public AdminUsersView() {
        this.setSizeFull();
        this.setPadding(true);
        this.setSpacing(true);
    }

    @Override
    protected void onAttach(final AttachEvent event) {
        super.onAttach(event);
        this.loadRanksAsync();
        this.loadUsersAsync();
    }

    private void loadUsersAsync() {
        LOG.info("Starting async user loading");
        // Captured here on the UI thread: the supplier runs off it, and the session may end meanwhile.
        final var credentials = this.authService.currentSessionCredentials();
        AsyncDataLoader.load(() -> this.userService.getAllUsers(credentials), this, users -> {
            LOG.infof("Successfully loaded %s users", users.size());
            this.grid.setItems(users);
        }, "Failed to load users. Please try again.");
    }

    private void loadRanksAsync() {
        LOG.info("Starting async rank loading");
        AsyncDataLoader.load(() -> this.userRankService.getAllRanks(), this, ranks -> {
            LOG.infof("Successfully loaded %s ranks", ranks.size());
            final var callerPermissions = this.callerPermissions();
            this.availableRanks = ranks.stream().filter(rank -> !rank.grantsBeyond(callerPermissions)).toList();
            this.ranksById = ranks.stream().filter(rank -> rank.publicId != null)
                    .collect(Collectors.toMap(rank -> rank.publicId, Function.identity()));
            // The users may have loaded first, and their rows depend on the ranks
            if (this.grid != null) {
                this.grid.getDataProvider().refreshAll();
            }
        }, "Failed to load ranks. Please try again.");
    }

    /**
     * Construct the UI for the admin users view.
     */
    @Override
    protected void buildUi() {
        this.removeAll();

        final var header = new H2("Users");
        final var searchLayout = this.createSearchLayout();
        final var buttonLayout = this.createButtonLayout();
        this.createGrid();
        this.userDialog = new FormDialog();
        this.passwordDialog = new FormDialog();

        this.add(header, searchLayout, buttonLayout, this.grid);
    }

    private HorizontalLayout createSearchLayout() {
        final var searchLayout = new SearchLayout(e -> {
            if (e.getValue() == null || e.getValue().isBlank()) {
                this.loadUsersAsync();
            }
        }, e -> this.searchUsers(), "Search by username or email...", "Search Users");

        this.searchButton = searchLayout.getButton();
        this.searchField = searchLayout.getTextfield();

        return searchLayout;
    }

    private HorizontalLayout createButtonLayout() {
        final var layout = new HorizontalLayout();
        layout.setSpacing(true);

        final var createButton = new CreateButton(e -> this.openUserDialog(null));
        final var refreshButton = new RefreshButton(e -> {
            this.loadRanksAsync();
            this.loadUsersAsync();
        });

        layout.add(createButton, refreshButton);
        return layout;
    }

    private void createGrid() {
        this.grid = new Grid<>(UserViewDto.class, false);
        this.grid.addThemeVariants(GridVariant.ROW_STRIPES);
        this.grid.setSizeFull();

        // Make the username column clickable, except on users above the caller
        this.grid.addComponentColumn(user -> {
            final var usernameSpan = new Span(user.username);
            if (this.aboveCaller(user)) {
                return usernameSpan;
            }
            usernameSpan.addClassName(AppStyles.GRID_LINK);
            usernameSpan.addClickListener(e -> this.openUserDialog(user));
            return usernameSpan;
        }).setHeader("Username").setFlexGrow(1);

        this.grid.addColumn(user -> user.email).setHeader("Email").setFlexGrow(1);

        this.grid.addColumn(user -> user.rankName != null ? user.rankName : "").setHeader("Rank").setWidth("120px")
                .setFlexGrow(0);

        this.grid.addComponentColumn(user -> {
            final var checkbox = new Checkbox();
            checkbox.setValue(user.activated);
            checkbox.setReadOnly(true);
            return checkbox;
        }).setHeader("Activated").setAutoWidth(true).setFlexGrow(0);

        this.grid.addComponentColumn(user -> {
            final var checkbox = new Checkbox();
            checkbox.setValue(user.banned);
            checkbox.setReadOnly(true);
            return checkbox;
        }).setHeader("Banned").setAutoWidth(true).setFlexGrow(0);

        this.grid.addColumn(user -> user.created != null ? this.dateTimeFormatter.formatDateTime(user.created) : "")
                .setHeader("Created").setAutoWidth(true).setFlexGrow(0);

        // Add action column
        this.grid.addComponentColumn(this::createActionButtons).setHeader("Actions").setWidth("180px").setFlexGrow(0);
    }

    private HorizontalLayout createActionButtons(final UserViewDto user) {
        final var layout = new HorizontalLayout();
        layout.setSpacing(true);

        final var editButton = new EditButton(e -> this.openUserDialog(user));
        final var deleteButton = new DeleteButton(e -> this.deleteUser(user));

        // Fail closed: a user whose rank is unknown or not yet loaded is above the caller
        final var editable = !this.aboveCaller(user);
        editButton.setEnabled(editable);
        deleteButton.setEnabled(editable);

        layout.add(editButton, deleteButton);
        return layout;
    }

    /** A user with no rank is within the caller's ceiling; one whose rank is unknown or grants beyond it is above. */
    private boolean aboveCaller(final UserViewDto user) {
        if (user.rankPublicId == null) {
            return false;
        }
        final var rank = this.ranksById.get(user.rankPublicId);
        return rank == null || rank.grantsBeyond(this.callerPermissions());
    }

    private void openUserDialog(@Nullable final UserViewDto user) {
        this.userDialog.removeAll();
        this.currentUser = user != null ? user.toUserDto() : new UserDto();

        this.binder = new Binder<>(UserDto.class);

        final var title = new H3(user != null ? "Edit User" : "Create User");

        // Add password note for new users
        final VerticalLayout titleLayout = new VerticalLayout();
        titleLayout.setPadding(false);
        titleLayout.setSpacing(false);
        titleLayout.add(title);

        final var form = new FormLayout();
        form.setResponsiveSteps(new FormLayout.ResponsiveStep("0", 1));

        // Form fields
        final var usernameField = new TextField("Username");
        usernameField.setRequired(true);
        usernameField.setInvalid(false); // Clear any previous validation state

        final var emailField = new EmailField("Email");

        form.add(usernameField, emailField);

        this.addPasswordSection(form, user);

        // Rank dropdown
        final var rankField = new ComboBox<UserRankViewDto>("Rank");
        rankField.setItems(this.availableRanks != null ? this.availableRanks : List.of());
        rankField.setItemLabelGenerator(rank -> rank.name);
        rankField.setRequired(true);
        rankField.setPlaceholder("Select a rank");
        rankField.setClearButtonVisible(false);
        rankField.setInvalid(false); // Clear any previous validation state
        // The service keeps an existing user's rank unless the caller may edit ranks
        final var rankEditable = user == null || this.callerPermissions().contains(Permission.USER_RANK_EDIT);
        if (!rankEditable) {
            rankField.setReadOnly(true);
            rankField.setHelperText("Changing the rank needs the permission to edit ranks");
        }

        final var activatedField = new Checkbox("Activated");
        final var bannedField = new Checkbox("Banned");

        form.add(rankField, activatedField, bannedField);

        // Bind fields with proper validation
        this.binder.forField(usernameField).asRequired("Username is required").bind(user1 -> user1.username,
                (user1, value) -> user1.username = value);

        this.binder.forField(emailField).bind(user1 -> user1.email,
                (user1, value) -> user1.email = (value == null || value.isBlank()) ? null : value.trim());

        this.binder.bind(activatedField, user1 -> user1.activated, (user1, value) -> user1.activated = value);
        this.binder.bind(bannedField, user1 -> user1.banned, (user1, value) -> user1.banned = value);

        // Rank binding - convert between UserRankViewDto and rankPublicId
        // A read-only rank is not required and never written back: the item may be missing from the loaded ranks
        final var rankBinding =
                this.binder.forField(rankField).asRequired("Rank is required").bind(this::rankOf, (user1, value) -> {
                    if (rankEditable) {
                        user1.rankPublicId = value != null ? value.publicId : null;
                    }
                });
        rankBinding.setAsRequiredEnabled(rankEditable);

        // Button layout
        final var buttonLayout = new HorizontalLayout();
        buttonLayout.setSpacing(true);

        final var saveButton = new Button("Save", e -> this.saveUser());
        saveButton.addThemeVariants(ButtonVariant.PRIMARY);

        final var cancelButton = new Button("Cancel", e -> this.userDialog.close());
        cancelButton.addThemeVariants(ButtonVariant.TERTIARY);

        buttonLayout.add(saveButton, cancelButton);

        final var dialogLayout = new VerticalLayout(titleLayout, form, buttonLayout);
        dialogLayout.setSpacing(true);
        dialogLayout.setPadding(false);

        this.userDialog.add(dialogLayout);

        // Load current user data
        this.binder.readBean(this.currentUser);

        this.userDialog.open();
    }

    /** Adds the password field for a new user, or the change-password section for an existing one. */
    private void addPasswordSection(final FormLayout form, @Nullable final UserViewDto user) {
        if (user == null) {
            final var passwordField = new PasswordField("Password");
            passwordField.setRequired(true);
            passwordField.setInvalid(false);
            form.add(passwordField);
            this.binder.forField(passwordField).asRequired("Password is required").bind(user1 -> user1.password,
                    (user1, value) -> user1.password = value);
        } else {
            form.add(this.createPasswordChangeSection(user));
        }
    }

    private VerticalLayout createPasswordChangeSection(final UserViewDto user) {
        // Create a vertical layout to match the text field styling
        final var passwordLayout = new VerticalLayout();
        passwordLayout.setPadding(false);
        passwordLayout.setMargin(false);
        passwordLayout.setSpacing(false);

        // Add label that matches FormLayout styling
        final var passwordLabel = new Span("Password");
        passwordLabel.getStyle().set("font-size", "0.875em");
        passwordLabel.getStyle().set("font-weight", "500");
        passwordLabel.getStyle().set("color", "var(--vaadin-text-color-secondary)");
        passwordLabel.getStyle().set("margin-bottom", "var(--vaadin-gap-xs)");

        final var credentials = this.authService.currentSessionCredentials();
        final boolean ownAccount = credentials != null && credentials.userPublicId().equals(user.publicId);
        final var passwordButton = new Button(ownAccount ? AppConstants.OWN_PASSWORD_MESSAGE : "Change Password");
        passwordButton.setPrefixComponent(LineAwesomeIcon.LOCK_SOLID.create());
        passwordButton.addClickListener(e -> {
            if (ownAccount) {
                // Close it first: the modal dialog is attached to the UI, not to this view
                this.userDialog.close();
                this.getUI().ifPresent(ui -> ui.navigate(UserSettingsView.class));
            } else {
                this.openPasswordDialog(user);
            }
        });

        passwordLayout.add(passwordLabel, passwordButton);
        return passwordLayout;
    }

    @Nullable
    private UserRankViewDto rankOf(final UserDto user) {
        if (user.rankPublicId != null && this.availableRanks != null) {
            return this.availableRanks.stream().filter(rank -> Objects.equals(rank.publicId, user.rankPublicId))
                    .findFirst().orElse(null);
        }
        return null;
    }

    private void openPasswordDialog(final UserViewDto user) {
        this.passwordDialog.removeAll();

        final var title = new H3("Change Password for " + user.username);

        final var form = new FormLayout();
        form.setResponsiveSteps(new FormLayout.ResponsiveStep("0", 1));

        final var newPasswordField = new PasswordField("New Password");
        newPasswordField.setRequired(true);
        newPasswordField.setInvalid(false);

        final var confirmPasswordField = new PasswordField("Confirm Password");
        confirmPasswordField.setRequired(true);
        confirmPasswordField.setInvalid(false);

        form.add(newPasswordField, confirmPasswordField);

        // Button layout
        final var buttonLayout = new HorizontalLayout();
        buttonLayout.setSpacing(true);

        final var saveButton = new Button("Change Password", e -> {
            final String newPassword = newPasswordField.getValue();
            final String confirmPassword = confirmPasswordField.getValue();

            if (newPassword == null || newPassword.isBlank()) {
                NotificationUtil.showError("Password is required");
                return;
            }

            if (!newPassword.equals(confirmPassword)) {
                NotificationUtil.showError("Passwords do not match");
                return;
            }

            if (user.publicId == null) {
                NotificationUtil.showError("User ID is missing");
                return;
            }
            this.changeUserPassword(user, user.publicId, newPassword);
        });
        saveButton.addThemeVariants(ButtonVariant.PRIMARY);

        final var cancelButton = new Button("Cancel", e -> this.passwordDialog.close());
        cancelButton.addThemeVariants(ButtonVariant.TERTIARY);

        buttonLayout.add(saveButton, cancelButton);

        final var dialogLayout = new VerticalLayout(title, form, buttonLayout);
        dialogLayout.setSpacing(true);
        dialogLayout.setPadding(false);

        this.passwordDialog.add(dialogLayout);
        this.passwordDialog.open();
    }

    private void changeUserPassword(final UserViewDto user, final String userPublicId, final String newPassword) {
        try {
            // Only the password, checked against the version the open user dialog loaded
            final var passwordUpdateDto = new UserDto();
            passwordUpdateDto.publicId = userPublicId;
            passwordUpdateDto.password = newPassword;
            passwordUpdateDto.version = this.currentUser.version;

            final var changed = ServiceRejectionUtil
                    .callOrShowRejection(() -> this.userService.patchUser(userPublicId, passwordUpdateDto));
            if (changed != null) {
                // The version check passed, so nothing else changed: the dialog and its grid row take the new version
                this.currentUser.version = changed.version;
                user.version = changed.version;
                NotificationUtil.showSuccess("Password changed successfully");
                this.passwordDialog.close();
            }
        } catch (final PermissionDeniedException e) {
            LOG.warnf("Permission denied changing password: %s",
                    LogUtil.safe(e.getMessage() != null ? e.getMessage() : ""));
            NotificationUtil.showError(e.getMessage() != null ? e.getMessage() : "Permission denied");
        } catch (final Exception e) {
            LOG.error("Unexpected error changing password", e);
            NotificationUtil.showError("Unexpected error occurred");
        }
    }

    private void saveUser() {
        try {
            this.binder.writeBean(this.currentUser);

            if (this.currentUser.publicId == null
                    && (this.currentUser.password == null || this.currentUser.password.isBlank())) {
                NotificationUtil.showError("Password is required for new users");
                return;
            }

            final var saved = ServiceRejectionUtil.runOrShowRejection(() -> {
                if (this.currentUser.publicId == null) {
                    this.userService.createUser(this.currentUser);
                    NotificationUtil.showSuccess("User created successfully.");
                } else {
                    this.userService.updateUser(this.currentUser.publicId, this.currentUser);
                    NotificationUtil.showSuccess("User updated successfully");
                }
            });
            if (saved) {
                this.userDialog.close();
                // The saved user may be the caller's own, so the ceiling may have changed
                this.refreshCallerRank();
                this.loadRanksAsync();
                this.loadUsersAsync();
            }

        } catch (final ValidationException e) {
            NotificationUtil.showError("Please check the form for errors");
        } catch (final PermissionDeniedException e) {
            LOG.warn("Permission denied saving user", e);
            NotificationUtil.showError(e.getMessage() != null ? e.getMessage() : "Permission denied");
        } catch (final Exception e) {
            LOG.error("Unexpected error saving user", e);
            NotificationUtil.showError("Unexpected error occurred");
        }
    }

    private void deleteUser(final UserViewDto user) {
        try {
            ServiceRejectionUtil.runOrShowRejection(() -> {
                if (user.publicId != null && this.userService.deleteUser(user.publicId)) {
                    NotificationUtil.showSuccess("User deleted successfully");
                    this.loadUsersAsync();
                } else {
                    NotificationUtil.showError("Failed to delete user");
                }
            });
        } catch (final PermissionDeniedException e) {
            LOG.warn("Permission denied deleting user", e);
            NotificationUtil.showError(e.getMessage() != null ? e.getMessage() : "Permission denied");
        } catch (final Exception e) {
            LOG.error("Unexpected error deleting user", e);
            NotificationUtil.showError("Unexpected error occurred");
        }
    }

    private void searchUsers() {
        final String query = this.searchField.getValue();
        if (query == null || query.isBlank()) {
            NotificationUtil.showWarning("Please enter a search query");
            return;
        }
        final var credentials = this.authService.currentSessionCredentials();
        this.loadSearch(this.searchButton, () -> this.userService.searchUsers(credentials, query.trim()),
                users -> this.grid.setItems(users), "An error occurred while searching users. Please try again.");
    }
}
