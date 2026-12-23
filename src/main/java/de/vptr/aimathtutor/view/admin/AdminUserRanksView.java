package de.vptr.aimathtutor.view.admin;

import java.util.List;
import java.util.function.Supplier;

import jakarta.annotation.Nullable;

import org.jboss.logging.Logger;
import org.vaadin.lineawesome.LineAwesomeIcon;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.SvgIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.binder.Binder;
import com.vaadin.flow.router.Route;

import de.vptr.aimathtutor.component.button.CreateButton;
import de.vptr.aimathtutor.component.button.DeleteButton;
import de.vptr.aimathtutor.component.button.EditButton;
import de.vptr.aimathtutor.component.button.RefreshButton;
import de.vptr.aimathtutor.component.dialog.FormDialog;
import de.vptr.aimathtutor.component.layout.SearchLayout;
import de.vptr.aimathtutor.dto.Permission;
import de.vptr.aimathtutor.dto.UserRankDto;
import de.vptr.aimathtutor.dto.UserRankViewDto;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.AppStyles;
import de.vptr.aimathtutor.util.AsyncDataLoader;
import de.vptr.aimathtutor.util.NotificationUtil;
import de.vptr.aimathtutor.util.ServiceRejectionUtil;

/**
 * Admin view for creating, editing and deleting user ranks (permission sets).
 */
@Route(value = "admin/user-ranks", layout = AdminMainLayout.class)
@SuppressWarnings("NullAway")
public class AdminUserRanksView extends AbstractAdminView {

    private static final Logger LOG = Logger.getLogger(AdminUserRanksView.class);

    private Grid<UserRankViewDto> grid;
    private TextField searchField;
    private Button searchButton;

    private Dialog rankDialog;
    private Binder<UserRankDto> binder;
    private transient UserRankDto currentRank;

    /** The last applied search, loaded again after a write so the list keeps it. */
    private String appliedSearch = "";

    /**
     * Constructs the AdminUserRanksView with full size and padding.
     */
    public AdminUserRanksView() {
        this.setSizeFull();
        this.setPadding(true);
        this.setSpacing(true);
    }

    @Override
    protected void loadData() {
        this.applySearch();
    }

    private void applySearch() {
        this.appliedSearch = this.searchField.getValue();
        this.reloadRanks();
    }

    /** The query of the applied search. Call it on the UI thread: it captures the session's credentials. */
    private Supplier<List<UserRankViewDto>> appliedQuery() {
        final var search = this.appliedSearch;
        final var credentials = this.authService.currentSessionCredentials();
        return () -> this.userRankService.searchRanks(credentials, search);
    }

    private void showRanks(final List<UserRankViewDto> ranks) {
        this.grid.setItems(ranks);
    }

    /** Loads the ranks of the applied search again, without reading the field. */
    private void reloadRanks() {
        LOG.info("Starting async rank loading");
        AsyncDataLoader.load(this.appliedQuery(), this, this.ifLatest(this::showRanks),
                "Failed to load ranks. Please try again.");
    }

    /**
     * Construct UI elements for the user ranks admin view.
     */
    @Override
    protected void buildUi() {
        this.removeAll();

        final var header = new H2("User Ranks");
        final var searchLayout = this.createSearchLayout();
        final var buttonLayout = this.createButtonLayout();
        this.createGrid();
        this.rankDialog = new FormDialog();

        this.add(header, searchLayout, buttonLayout, this.grid);
    }

    /**
     * Create the search layout for searching ranks.
     *
     * @return the created search layout
     */
    private HorizontalLayout createSearchLayout() {
        final var searchLayout =
                new SearchLayout(this::applySearch, e -> this.searchRanks(), "Search by name...", "Search Ranks");

        this.searchButton = searchLayout.getButton();
        this.searchField = searchLayout.getTextfield();

        return searchLayout;
    }

    /**
     * Create the button layout containing create/refresh actions.
     *
     * @return the horizontal layout with action buttons
     */
    private HorizontalLayout createButtonLayout() {
        final var layout = new HorizontalLayout();
        layout.setSpacing(true);

        final var createButton = new CreateButton(e -> this.openRankDialog(null));
        final var refreshButton = new RefreshButton(e -> this.applySearch());

        layout.add(createButton, refreshButton);
        return layout;
    }

    private void createGrid() {
        this.grid = new Grid<>(UserRankViewDto.class, false);
        this.grid.addThemeVariants(GridVariant.ROW_STRIPES);
        this.grid.setSizeFull();

        // Make the name column clickable, except on ranks beyond the caller's
        this.grid.addComponentColumn(rank -> {
            final var nameSpan = new Span(rank.name);
            if (this.beyondCaller(rank)) {
                return nameSpan;
            }
            nameSpan.addClassName(AppStyles.GRID_LINK);
            nameSpan.addClickListener(e -> this.openRankDialog(rank));
            return nameSpan;
        }).setHeader("Name").setFlexGrow(2);

        // One column per permission group, showing an icon for each granted permission
        for (final var group : Permission.Group.values()) {
            this.addPermissionColumn(group);
        }

        this.grid.addComponentColumn(this::createActionButtons).setHeader("Actions")
                .setWidth(AppConstants.GRID_ACTION_WIDTH).setFlexGrow(0);
    }

    /**
     * Append a column showing one icon per permission of the group that the rank holds.
     *
     * @param group
     *            the permission group the column shows
     */
    private void addPermissionColumn(final Permission.Group group) {
        final var permissions = group.permissions();
        this.grid.addComponentColumn(rank -> {
            final var layout = new HorizontalLayout();
            layout.setSpacing(true);
            layout.setPadding(false);
            permissions.stream().filter(rank::has).forEach(permission -> layout.add(this.permissionIcon(permission)));
            return layout;
        }).setHeader(group.columnHeader()).setWidth(permissions.size() == 1 ? "110px" : AppConstants.GRID_ACTION_WIDTH)
                .setFlexGrow(0);
    }

    private SvgIcon permissionIcon(final Permission permission) {
        final var icon = switch (permission.operation()) {
            case VIEW -> LineAwesomeIcon.CHECK_SOLID;
            case ADD -> LineAwesomeIcon.PLUS_SOLID;
            case EDIT -> LineAwesomeIcon.EDIT_SOLID;
            case DELETE -> LineAwesomeIcon.TRASH_ALT_SOLID;
        };
        final var svg = icon.create();
        svg.getElement().getStyle().set("width", "16px").set("height", "16px").set("flex-shrink", "0");
        svg.setTooltipText(permission.label());
        svg.getElement().setAttribute("aria-label", permission.label());
        return svg;
    }

    /**
     * Create action buttons for a rank row (edit/delete).
     *
     * @param rank
     *            the rank dto
     * @return a horizontal layout with action buttons
     */
    private HorizontalLayout createActionButtons(final UserRankViewDto rank) {
        final var layout = new HorizontalLayout();
        layout.setSpacing(true);

        final var editButton = new EditButton(e -> this.openRankDialog(rank));
        final var deleteButton = new DeleteButton(e -> this.deleteRank(rank));

        // A rank granting beyond the caller's own permissions is read-only here; the service refuses it anyway
        final var editable = !this.beyondCaller(rank);
        editButton.setEnabled(editable);
        deleteButton.setEnabled(editable);

        layout.add(editButton, deleteButton);
        return layout;
    }

    private boolean beyondCaller(final UserRankViewDto rank) {
        return rank.grantsBeyond(this.callerPermissions());
    }

    /**
     * Open a dialog to edit or create a user rank.
     *
     * @param rank
     *            the rank to edit or null to create a new one
     */
    private void openRankDialog(@Nullable final UserRankViewDto rank) {
        this.rankDialog.removeAll();
        this.currentRank = rank != null ? rank.toUserRankDto() : new UserRankDto();

        this.binder = new Binder<>(UserRankDto.class);

        final var title = new H3(rank != null ? "Edit Rank" : "Create Rank");

        final var form = new FormLayout();
        form.setResponsiveSteps(new FormLayout.ResponsiveStep("0", 1));

        form.add(createNameField(this.binder, rank1 -> rank1.name, (rank1, value) -> rank1.name = value));

        // One section per permission group; a permission the caller lacks can't be changed
        final var callerPermissions = this.callerPermissions();
        for (final var group : Permission.Group.values()) {
            form.add(new H3(group.sectionTitle()));
            for (final var permission : group.permissions()) {
                final var checkbox = new Checkbox(permission.label());
                this.binder.bind(checkbox, rank1 -> rank1.get(permission),
                        (rank1, value) -> rank1.set(permission, value));
                checkbox.setEnabled(callerPermissions.contains(permission));
                form.add(checkbox);
            }
        }

        // Button layout
        final var buttonLayout = new HorizontalLayout();
        buttonLayout.setSpacing(true);

        final var saveButton = new Button("Save", e -> this.saveRank());
        saveButton.addThemeVariants(ButtonVariant.PRIMARY);

        final var cancelButton = new Button("Cancel", e -> this.rankDialog.close());
        cancelButton.addThemeVariants(ButtonVariant.TERTIARY);

        buttonLayout.add(saveButton, cancelButton);

        final var dialogLayout = new VerticalLayout(title, form, buttonLayout);
        dialogLayout.setSpacing(true);
        dialogLayout.setPadding(false);
        dialogLayout.setSizeFull();

        // Make the form scrollable
        form.getStyle().set("overflow-y", "auto");
        form.setMaxHeight("400px");

        this.rankDialog.add(dialogLayout);

        // Load current rank data
        this.binder.readBean(this.currentRank);

        this.rankDialog.open();
    }

    private void saveRank() {
        if (!writeForm(this.binder, this.currentRank)) {
            return;
        }
        ServiceRejectionUtil.runWrite(() -> {
            if (this.currentRank.publicId == null) {
                this.userRankService.createRank(this.currentRank);
                NotificationUtil.showSuccess("Rank created successfully");
            } else {
                this.userRankService.updateRank(this.currentRank.publicId, this.currentRank);
                NotificationUtil.showSuccess("Rank updated successfully");
            }
            this.rankDialog.close();
            // The saved rank may be the caller's own, so the ceiling may have changed
            this.refreshCallerRank();
            this.reloadRanks();
        }, "Failed to save rank.");
    }

    private void deleteRank(final UserRankViewDto rank) {
        ServiceRejectionUtil.runWrite(() -> {
            if (rank.publicId != null && this.userRankService.deleteRank(rank.publicId)) {
                NotificationUtil.showSuccess("Rank deleted successfully");
                this.reloadRanks();
            } else {
                NotificationUtil.showError("Failed to delete rank");
            }
        }, "Failed to delete rank.");
    }

    private void searchRanks() {
        this.appliedSearch = this.searchField.getValue();
        this.loadSearch(this.searchButton, this.appliedQuery(), this.ifLatest(this::showRanks),
                "Failed to search ranks. Please try again.");
    }
}
