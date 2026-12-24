package de.vptr.aimathtutor.view.admin;

import java.util.Collection;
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
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.component.treegrid.TreeGrid;
import com.vaadin.flow.data.binder.Binder;
import com.vaadin.flow.data.provider.hierarchy.HierarchicalDataProvider.HierarchyFormat;
import com.vaadin.flow.data.provider.hierarchy.TreeData;
import com.vaadin.flow.data.provider.hierarchy.TreeDataProvider;
import com.vaadin.flow.function.ValueProvider;
import com.vaadin.flow.router.Route;

import de.vptr.aimathtutor.component.button.CreateButton;
import de.vptr.aimathtutor.component.button.DeleteButton;
import de.vptr.aimathtutor.component.button.EditButton;
import de.vptr.aimathtutor.component.button.RefreshButton;
import de.vptr.aimathtutor.component.dialog.FormDialog;
import de.vptr.aimathtutor.component.layout.SearchLayout;
import de.vptr.aimathtutor.dto.LessonDto;
import de.vptr.aimathtutor.dto.LessonViewDto;
import de.vptr.aimathtutor.entity.LessonEntity;
import de.vptr.aimathtutor.service.LessonService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.AsyncDataLoader;
import de.vptr.aimathtutor.util.NotificationUtil;
import de.vptr.aimathtutor.util.SearchPatternUtil;
import de.vptr.aimathtutor.util.ServiceRejectionUtil;

/**
 * Admin view for managing lessons and their hierarchy.
 */
@Route(value = "admin/lessons", layout = AdminMainLayout.class)
@SuppressWarnings("NullAway")
public class AdminLessonsView extends AbstractAdminView {
    private static final Logger LOG = Logger.getLogger(AdminLessonsView.class);
    private static final String LOAD_ERROR = "Failed to load lessons. Please try again.";

    @Inject
    private transient LessonService lessonService;
    private transient TreeGrid<LessonViewDto> treeGrid;
    private transient TextField searchField;
    private transient Button searchButton;
    private transient List<LessonViewDto> allLessons;

    private transient Dialog lessonDialog;
    private transient Binder<LessonDto> binder;
    private transient LessonDto currentLesson;

    /** The last applied search, loaded again after a write so the tree keeps it; null shows every lesson. */
    @Nullable
    private String appliedSearch;

    /**
     * Constructs the AdminLessonsView with full size and padding.
     */
    public AdminLessonsView() {
        this.setSizeFull();
        this.setPadding(true);
        this.setSpacing(true);
    }

    @Override
    protected void loadData() {
        this.applySearch();
    }

    private void applySearch() {
        this.appliedSearch = SearchPatternUtil.trimToNull(this.searchField.getValue());
        this.reloadLessons();
    }

    /** Every lesson, for the tree, the sub-lesson check and the parent picker, and the matches of a search. */
    private record Lessons(List<LessonViewDto> all, @Nullable List<LessonViewDto> matches) {
    }

    private Supplier<Lessons> appliedQuery() {
        final var search = this.appliedSearch;
        return () -> {
            if (search == null) {
                return new Lessons(this.lessonService.getAllLessons(), null);
            }
            // The two reads can see different lessons. The full list is read last, so a match taken from it has the
            // parent it was moved to in between, and that parent is in the list. The dialog saves the parent it shows
            // and the version it was given, so a missing parent would be removed, and an older match refused as stale.
            final var found = this.lessonService.searchLessonIds(search);
            final var all = this.lessonService.getAllLessons();
            return new Lessons(all, all.stream().filter(lesson -> found.contains(lesson.publicId)).toList());
        };
    }

    private void showLessons(final Lessons lessons) {
        this.allLessons = lessons.all();
        final var matches = lessons.matches();
        if (matches == null) {
            this.updateTreeGrid();
        } else {
            this.updateSearchTreeGrid(matches);
        }
    }

    /** Loads the lessons again with the applied search, without reading the field. */
    private void reloadLessons() {
        LOG.info("Loading lessons");
        AsyncDataLoader.load(this.appliedQuery(), this, this.ifLatest(this::showLessons), LOAD_ERROR);
    }

    /**
     * Update the tree grid to show the current lesson hierarchy.
     */
    private void updateTreeGrid() {
        // Find root lessons (lessons without parent)
        final var rootLessons = this.allLessons.stream().filter(LessonViewDto::isRootLesson).toList();

        this.setTreeItems(rootLessons, this::getChildrenOfLesson);
        this.treeGrid.expandRecursively(rootLessons, 2); // Expand up to 2 levels
    }

    /**
     * Update the tree grid to show only the lessons returned by a search.
     *
     * @param searchResults
     *            list of lessons matching the search
     */
    private void updateSearchTreeGrid(final List<LessonViewDto> searchResults) {
        // For search results, we want to show all matching lessons
        // If a matching lesson has a parent that's not in the search results,
        // we show it as a top-level item for better visibility

        // Get all lesson publicIds that exist in the search results
        final var lessonPublicIdsInResults =
                searchResults.stream().map(cat -> cat.publicId).collect(Collectors.toSet());

        // Find lessons to show at the top level:
        // 1. Root lessons (no parent)
        // 2. Lessons whose parent is not in the search results (orphaned in this
        // context)
        final var topLevelLessons = searchResults.stream()
                .filter(cat -> cat.parentPublicId == null || !lessonPublicIdsInResults.contains(cat.parentPublicId))
                .toList();

        this.setTreeItems(topLevelLessons, lesson -> searchResults.stream()
                .filter(cat -> cat.parentPublicId != null && cat.parentPublicId.equals(lesson.publicId)).toList());

        // Expand all search results for better visibility
        this.treeGrid.expandRecursively(topLevelLessons, 10);
    }

    /**
     * Populate the tree grid from the given root lessons, recursively resolving children.
     * {@link HierarchyFormat#NESTED} is passed explicitly because the shorthand
     * {@code TreeGrid.setItems(Collection, ValueProvider)} is deprecated and switches to
     * {@link HierarchyFormat#FLATTENED} in Vaadin 26.
     *
     * @param rootLessons
     *            the lessons to show at the top level
     * @param childProvider
     *            provides the children of a lesson
     */
    private void setTreeItems(final List<LessonViewDto> rootLessons,
            final ValueProvider<LessonViewDto, Collection<LessonViewDto>> childProvider) {
        this.treeGrid.setDataProvider(new TreeDataProvider<>(
                new TreeData<LessonViewDto>().addItems(rootLessons, childProvider), HierarchyFormat.NESTED));
    }

    /**
     * Return the children of the provided parent lesson.
     *
     * @param parent
     *            the parent lesson view dto
     * @return list of child lessons
     */
    private List<LessonViewDto> getChildrenOfLesson(final LessonViewDto parent) {
        return this.allLessons.stream()
                .filter(lesson -> lesson.parentPublicId != null && lesson.parentPublicId.equals(parent.publicId))
                .toList();
    }

    /**
     * Build the UI for the lessons administration view.
     */
    @Override
    protected void buildUi() {
        this.removeAll();

        final var header = new H2("Lessons");
        final var searchLayout = this.createSearchLayout();
        final var buttonLayout = this.createButtonLayout();
        this.createTreeGrid();
        this.lessonDialog = new FormDialog();

        this.add(header, searchLayout, buttonLayout, this.treeGrid);
    }

    /**
     * Create the search layout for lessons.
     *
     * @return the search layout
     */
    private HorizontalLayout createSearchLayout() {
        final var searchLayout = new SearchLayout(this::applySearch, ignored -> this.searchLessons(),
                "Search by name...", "Search Lessons");

        this.searchButton = searchLayout.getButton();
        this.searchField = searchLayout.getTextfield();

        return searchLayout;
    }

    private HorizontalLayout createButtonLayout() {
        final var layout = new HorizontalLayout();
        layout.setSpacing(true);

        final var createButton = new CreateButton(ignored -> this.openLessonDialog(null));
        final var refreshButton = new RefreshButton(ignored -> this.applySearch());

        layout.add(createButton, refreshButton);
        return layout;
    }

    private void createTreeGrid() {
        this.treeGrid = new TreeGrid<>(LessonViewDto.class);
        this.treeGrid.addThemeVariants(GridVariant.ROW_STRIPES);
        this.treeGrid.setSizeFull();
        this.treeGrid.removeAllColumns();

        // Configure columns
        this.treeGrid.addHierarchyColumn(lesson -> lesson.name).setHeader("Lesson Name").setFlexGrow(3);

        this.treeGrid.addColumn(lesson -> lesson.parentName != null ? lesson.parentName : "N/A").setHeader("Parent")
                .setFlexGrow(2);

        this.treeGrid.addColumn(lesson -> lesson.childrenCount).setHeader("Children").setFlexGrow(0);

        this.treeGrid.addColumn(lesson -> lesson.exercisesCount).setHeader("Exercises").setFlexGrow(0);

        // Add action column
        this.treeGrid.addComponentColumn(this::createActionButtons).setHeader("Actions")
                .setWidth(AppConstants.GRID_ACTION_WIDTH).setFlexGrow(0);
    }

    private HorizontalLayout createActionButtons(final LessonViewDto lesson) {
        final var layout = new HorizontalLayout();
        layout.setSpacing(true);

        // Convert view DTO to a fresh LessonDto and pass that to the dialog
        final var editButton = new EditButton(ignored -> this.openLessonDialog(lesson.toLessonDto()));
        final var deleteButton = new DeleteButton(ignored -> this.deleteLesson(lesson.toLessonDto()));

        layout.add(editButton, deleteButton);
        return layout;
    }

    private void openLessonDialog(@Nullable final LessonDto lesson) {
        this.lessonDialog.removeAll();
        // Use provided LessonDto or start fresh for create
        this.currentLesson = lesson != null ? lesson : new LessonDto();

        this.binder = new Binder<>(LessonDto.class);

        final var title = new H3(lesson != null ? "Edit Lesson" : "Create Lesson");

        final var form = new FormLayout();
        form.setResponsiveSteps(new FormLayout.ResponsiveStep("0", 1));

        // Form fields
        final var nameField = createNameField(this.binder, cat -> cat.name, (cat, value) -> cat.name = value);

        final var parentField = new ComboBox<LessonDto>("Parent Lesson");
        parentField.setItemLabelGenerator(cat -> cat != null ? cat.name : "N/A");
        parentField.setPlaceholder("(none)");
        parentField.setInvalid(false); // Clear any previous validation state
        this.setAvailableParents(parentField, lesson);
        // Allow clearing the selection to make it a root lesson
        parentField.setClearButtonVisible(true);

        // Bind fields
        this.binder.forField(parentField).bind(this::parentOf, AdminLessonsView::applyParent);

        form.add(nameField, parentField);

        // Button layout
        final var buttonLayout = new HorizontalLayout();
        buttonLayout.setSpacing(true);

        final var saveButton = new Button("Save", ignored -> this.saveLesson());
        saveButton.addThemeVariants(ButtonVariant.PRIMARY);

        final var cancelButton = new Button("Cancel", ignored -> this.lessonDialog.close());
        cancelButton.addThemeVariants(ButtonVariant.TERTIARY);

        buttonLayout.add(saveButton, cancelButton);

        final var dialogLayout = new VerticalLayout(title, form, buttonLayout);
        dialogLayout.setSpacing(true);
        dialogLayout.setPadding(false);
        dialogLayout.setSizeFull();

        this.lessonDialog.add(dialogLayout);

        // Load current lesson data
        this.binder.readBean(this.currentLesson);

        this.lessonDialog.open();
    }

    private void setAvailableParents(final ComboBox<LessonDto> parentField, @Nullable final LessonDto lesson) {
        if (this.allLessons != null) {
            // Only show lessons that are not descendants of the current lesson
            final var availableParents = this.allLessons.stream().map(LessonViewDto::toLessonDto)
                    .filter(cat -> lesson == null || !this.isDescendantOf(cat, lesson))
                    .filter(cat -> lesson == null || !Objects.equals(cat.publicId, lesson.publicId)).toList();
            parentField.setItems(availableParents);
        }
    }

    /** Converts from the DTO's parent field to the matching lesson. */
    @Nullable
    private LessonDto parentOf(final LessonDto cat) {
        final var catParent = cat.parent;
        if (catParent != null && catParent.publicId != null && this.allLessons != null) {
            return this.allLessons.stream().map(LessonViewDto::toLessonDto)
                    .filter(c -> Objects.equals(c.publicId, catParent.publicId)).findFirst().orElse(null);
        }
        return null;
    }

    /** Converts back to the DTO's parent field. */
    private static void applyParent(final LessonDto cat, @Nullable final LessonDto value) {
        if (value != null && value.publicId != null) {
            cat.parentPublicId = value.publicId;
            if (cat.parent == null) {
                cat.parent = new LessonDto.ParentField();
            }
            cat.parent.publicId = value.publicId;
        } else {
            cat.parentPublicId = null;
            cat.parent = null;
        }
    }

    private boolean isDescendantOf(final LessonDto potential, final LessonDto ancestor) {
        final var parentRef = potential.parent;
        if (parentRef == null) {
            return false;
        }
        final var parentPublicId = parentRef.publicId;
        if (Objects.equals(parentPublicId, ancestor.publicId)) {
            return true;
        }

        // Find the parent in the list and check recursively
        final var parent = this.allLessons.stream().filter(cat -> Objects.equals(cat.publicId, parentPublicId))
                .map(LessonViewDto::toLessonDto).findFirst().orElse(null);

        return parent != null && this.isDescendantOf(parent, ancestor);
    }

    private void saveLesson() {
        if (!writeForm(this.binder, this.currentLesson)) {
            return;
        }
        ServiceRejectionUtil.runWrite(() -> {
            // Sync parent field
            this.currentLesson.syncParent();

            // Convert DTO to Entity for service call
            final var lessonEntity = new LessonEntity();
            lessonEntity.publicId = this.currentLesson.publicId;
            lessonEntity.name = this.currentLesson.name;
            lessonEntity.version = this.currentLesson.version;

            // Set parent if specified
            if (this.currentLesson.parentPublicId != null) {
                final var parentEntity = new LessonEntity();
                parentEntity.publicId = this.currentLesson.parentPublicId;
                lessonEntity.parent = parentEntity;
            }

            if (this.currentLesson.publicId == null) {
                this.lessonService.createLesson(lessonEntity);
                NotificationUtil.showSuccess("Lesson created successfully");
            } else {
                this.lessonService.updateLesson(lessonEntity);
                NotificationUtil.showSuccess("Lesson updated successfully");
            }
            this.lessonDialog.close();
            this.reloadLessons();
        }, "Failed to save lesson.");
    }

    private void deleteLesson(final LessonDto lesson) {
        // Check if lesson has children
        final boolean hasChildren = this.allLessons.stream()
                .anyMatch(cat -> cat.parentPublicId != null && cat.parentPublicId.equals(lesson.publicId));

        if (hasChildren) {
            NotificationUtil
                    .showError("Cannot delete lesson with sub-lessons. Please delete or move sub-lessons first.");
            return;
        }

        ServiceRejectionUtil.runWrite(() -> {
            if (this.lessonService.deleteLesson(lesson.publicId)) {
                NotificationUtil.showSuccess("Lesson deleted successfully");
                this.reloadLessons();
            } else {
                NotificationUtil.showError("Failed to delete lesson");
            }
        }, "Failed to delete lesson.");
    }

    private void searchLessons() {
        this.appliedSearch = SearchPatternUtil.trimToNull(this.searchField.getValue());
        this.loadSearch(this.searchButton, this.appliedQuery(), this::showLessons, LOAD_ERROR);
    }
}
