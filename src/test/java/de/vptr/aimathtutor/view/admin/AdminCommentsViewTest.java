package de.vptr.aimathtutor.view.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.MockitoAnnotations;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentEventListener;
import com.vaadin.flow.component.HasLabel;
import com.vaadin.flow.component.HasValidation;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.confirmdialog.ConfirmDialog.ConfirmEvent;
import com.vaadin.flow.component.datepicker.DatePicker;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.select.Select;
import com.vaadin.flow.component.textfield.IntegerField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.renderer.ComponentRenderer;
import com.vaadin.flow.dom.DomEvent;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.nodefeature.ElementListenerMap;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.Location;
import com.vaadin.flow.router.QueryParameters;

import de.vptr.aimathtutor.component.button.DeleteButton;
import de.vptr.aimathtutor.component.button.RefreshButton;
import de.vptr.aimathtutor.component.dialog.ConfirmationDialog;
import de.vptr.aimathtutor.component.layout.ComponentTrees;
import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.dto.CommentFilter;
import de.vptr.aimathtutor.dto.CommentViewDto;
import de.vptr.aimathtutor.dto.ExerciseViewDto;
import de.vptr.aimathtutor.dto.LimitedList;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.entity.CommentEntity;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.service.ExerciseService;
import de.vptr.aimathtutor.service.UserRankService;
import de.vptr.aimathtutor.service.comment.CommentService;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.util.AsyncDataLoader;
import de.vptr.aimathtutor.util.NotificationUtil;

@DisplayName("AdminCommentsView")
class AdminCommentsViewTest {

    private static final CommentFilter NO_CONDITION = new CommentFilter(null, null, null, null, null, null, 0);
    private static final SessionCredentials CREDENTIALS =
            new SessionCredentials("admin-public-id", "stamp", "session-key");
    private static final String INVALID_FIELD_WARNING = "Please check the filter fields for errors";

    @Mock
    private AuthService authService;

    @Mock
    private UserRankService userRankService;

    @Mock
    private CommentService commentService;

    @Mock
    private ExerciseService exerciseService;

    @InjectMocks
    private AdminCommentsView view;

    /** The filter of every load, in order. */
    private final List<CommentFilter> asked = new ArrayList<>();

    private AutoCloseable mocks;
    private MockedStatic<AsyncDataLoader> loader;
    private MockedStatic<NotificationUtil> notifications;

    @SuppressWarnings("NullAway")
    @BeforeEach
    void setUp() {
        this.mocks = MockitoAnnotations.openMocks(this);
        AbstractAdminViewTest.signInAdmin(this.authService, this.userRankService);
        when(this.authService.currentSessionCredentials()).thenReturn(CREDENTIALS);
        when(this.commentService.findComments(eq(CREDENTIALS), any())).thenAnswer(invocation -> {
            this.asked.add(invocation.getArgument(1));
            return new LimitedList<>(List.of(), false);
        });
        // Every load runs at once, on the test thread
        this.loader = mockStatic(AsyncDataLoader.class, invocation -> {
            final Supplier<Object> supplier = invocation.getArgument(0);
            final Consumer<Object> onSuccess = invocation.getArgument(2);
            onSuccess.accept(supplier.get());
            return null;
        });
        this.notifications = mockStatic(NotificationUtil.class);
    }

    @AfterEach
    void tearDown() throws Exception {
        this.notifications.close();
        this.loader.close();
        this.mocks.close();
    }

    private void navigate(final Map<String, String> parameters) {
        final var event = mock(BeforeEnterEvent.class);
        when(event.getLocation()).thenReturn(new Location("admin/comments", QueryParameters.simple(parameters)));
        this.view.beforeEnter(event);
        this.view.afterNavigation(mock(AfterNavigationEvent.class));
    }

    private <T extends Component> T find(final Class<T> type, final String label) {
        return ComponentTrees.descendants(this.view, type)
                .filter(c -> c instanceof final HasLabel field && label.equals(field.getLabel())).findFirst()
                .orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private Select<CommentStatus> statusSelect() {
        return this.find(Select.class, "Filter by Status");
    }

    private void clickByName(final String name) {
        ComponentTrees.descendants(this.view, Button.class)
                .filter(b -> name.equals(b.getElement().getAttribute("aria-label"))).findFirst().orElseThrow().click();
    }

    private void clickRefresh() {
        ComponentTrees.descendants(this.view, RefreshButton.class).findFirst().orElseThrow().click();
    }

    @Test
    @DisplayName("the first load asks for no condition, and the status filter starts empty")
    void testLoadData_noCondition() {
        this.navigate(Map.of());

        assertNull(this.statusSelect().getValue());
        assertEquals(List.of(NO_CONDITION), this.asked);
    }

    @Test
    @DisplayName("a chosen status and a search text apply together, and clearing the status keeps the text")
    void testFilters_applyTogether() {
        this.navigate(Map.of());

        this.find(TextField.class, "Search").setValue("needle");
        this.statusSelect().setValue(CommentStatus.HIDDEN);
        assertEquals(new CommentFilter("needle", null, null, null, null, CommentStatus.HIDDEN, 0),
                this.asked.getLast());

        this.statusSelect().clear();
        assertEquals(new CommentFilter("needle", null, null, null, null, null, 0), this.asked.getLast());
    }

    @Test
    @DisplayName("every field reaches the filter, and a date works alone")
    void testFilters_everyField() {
        this.navigate(Map.of());
        final var day = LocalDate.of(2026, 3, 10);

        this.find(IntegerField.class, "Filter by User").setValue(3);
        this.clickByName("Enter User ID...");
        assertEquals(new CommentFilter(null, null, null, 3L, null, null, 0), this.asked.getLast());

        this.find(IntegerField.class, "Filter by Exercise").setValue(4);
        this.clickByName("Enter Exercise ID...");
        assertEquals(new CommentFilter(null, null, null, 3L, 4L, null, 0), this.asked.getLast());

        this.find(DatePicker.class, "End Date").setValue(day);
        this.find(IntegerField.class, "Min Flags (0+)").setValue(2);
        assertEquals(new CommentFilter(null, null, day, 3L, 4L, null, 2), this.asked.getLast());

        this.find(IntegerField.class, "Min Flags (0+)").clear();
        this.find(DatePicker.class, "End Date").clear();
        this.find(DatePicker.class, "Start Date").setValue(day);
        this.clickByName("Filter by Date");
        assertEquals(new CommentFilter(null, day, null, 3L, 4L, null, 0), this.asked.getLast());
    }

    @Test
    @DisplayName("the search button and clearing the search text apply the fields")
    void testSearch_buttonAndClear() {
        this.navigate(Map.of());
        this.statusSelect().setValue(CommentStatus.DELETED);
        final var search = this.find(TextField.class, "Search");

        search.setValue("needle");
        this.clickByName("Search Comments");
        assertEquals(new CommentFilter("needle", null, null, null, null, CommentStatus.DELETED, 0),
                this.asked.getLast());

        search.clear();
        assertEquals(new CommentFilter(null, null, null, null, null, CommentStatus.DELETED, 0), this.asked.getLast());
    }

    @Test
    @DisplayName("Refresh keeps the filters")
    void testRefresh_keepsFilters() {
        this.navigate(Map.of());
        this.statusSelect().setValue(CommentStatus.HIDDEN);
        this.asked.clear();

        this.clickRefresh();

        assertEquals(List.of(new CommentFilter(null, null, null, null, null, CommentStatus.HIDDEN, 0)), this.asked);
    }

    @Test
    @DisplayName("Refresh applies the fields as they are, also a value typed since the last filter")
    void testRefresh_appliesTypedValue() {
        this.navigate(Map.of());
        this.statusSelect().setValue(CommentStatus.HIDDEN);
        this.find(IntegerField.class, "Filter by User").setValue(3);
        this.asked.clear();

        this.clickRefresh();

        assertEquals(List.of(new CommentFilter(null, null, null, 3L, null, CommentStatus.HIDDEN, 0)), this.asked);
    }

    @Test
    @DisplayName("a negative flag count loads nothing and warns")
    void testFilters_negativeFlagsRefused() {
        this.navigate(Map.of());
        this.asked.clear();

        this.find(IntegerField.class, "Min Flags (0+)").setValue(-1);

        assertEquals(List.of(), this.asked);
        this.notifications.verify(() -> NotificationUtil.showWarning(INVALID_FIELD_WARNING));
    }

    @ParameterizedTest
    @ValueSource(strings = { "Start Date", "End Date", "Filter by User", "Filter by Exercise", "Min Flags (0+)" })
    @DisplayName("a field whose text cannot be read loads nothing and warns")
    void testFilters_unreadableFieldRefused(final String label) {
        this.navigate(Map.of());
        this.asked.clear();
        // What the server sees of such a text: no value, and the field marked invalid
        ((HasValidation) this.find(Component.class, label)).setInvalid(true);

        this.clickRefresh();

        assertEquals(List.of(), this.asked);
        this.notifications.verify(() -> NotificationUtil.showWarning(INVALID_FIELD_WARNING));
    }

    @Test
    @DisplayName("emptying an unreadable flag count, which changes no value, drops the flag condition")
    void testFilters_unreadableFlagsEmptied() {
        this.navigate(Map.of());
        final var flags = this.find(IntegerField.class, "Min Flags (0+)");
        flags.setValue(2);
        // The text became unreadable: the value goes, and the field is marked invalid first
        flags.setInvalid(true);
        flags.setManualValidation(true);
        flags.setValue(null);
        flags.setManualValidation(false);
        this.asked.clear();

        // What the browser sends when the unreadable text is deleted
        flags.getElement().getNode().getFeature(ElementListenerMap.class)
                .fireEvent(new DomEvent(flags.getElement(), "unparsable-change", JacksonUtils.createObjectNode()));

        assertEquals(List.of(NO_CONDITION), this.asked);
    }

    @Test
    @DisplayName("a start date after the end date loads nothing and warns")
    void testFilters_reversedDatesRefused() {
        this.navigate(Map.of());
        this.asked.clear();
        this.find(DatePicker.class, "Start Date").setValue(LocalDate.of(2026, 3, 11));
        this.find(DatePicker.class, "End Date").setValue(LocalDate.of(2026, 3, 10));

        this.clickByName("Filter by Date");

        assertEquals(List.of(), this.asked);
        this.notifications.verify(() -> NotificationUtil.showWarning("Start date must not be after end date"));
    }

    @SuppressWarnings({ "unchecked", "NullAway" })
    @Test
    @DisplayName("a write reloads with the last applied filter, not with a value typed since")
    void testDelete_reloadsWithAppliedFilter() {
        this.navigate(Map.of());
        this.statusSelect().setValue(CommentStatus.HIDDEN);
        this.find(IntegerField.class, "Filter by User").setValue(3);
        this.asked.clear();
        final var comment = new CommentViewDto(new CommentEntity());
        comment.publicId = "comment";
        final Grid<CommentViewDto> grid = ComponentTrees.descendants(this.view, Grid.class).findFirst().orElseThrow();
        final var actions = ((ComponentRenderer<?, CommentViewDto>) grid.getColumns().getLast().getRenderer())
                .createComponent(comment);
        final var delete = ComponentTrees.descendants(actions, DeleteButton.class).findFirst().orElseThrow();
        final var confirmed = new ArrayList<ComponentEventListener<ConfirmEvent>>();

        // The confirmation dialog needs a UI to open; take its action instead
        try (var _ = mockConstruction(ConfirmationDialog.class,
                (_, context) -> confirmed.add((ComponentEventListener<ConfirmEvent>) context.arguments().getFirst()))) {
            delete.click();
        }
        confirmed.getFirst().onComponentEvent(mock(ConfirmEvent.class));

        // The user ID was typed but never applied
        assertEquals(List.of(new CommentFilter(null, null, null, null, null, CommentStatus.HIDDEN, 0)), this.asked);
    }

    private static Optional<ExerciseViewDto> exercise42() {
        final var exercise = new ExerciseViewDto(new ExerciseEntity());
        exercise.id = 42L;
        return Optional.of(exercise);
    }

    @Test
    @DisplayName("an exercise found only after a later navigation does not filter that page")
    void testExerciseParameter_lateLookupIgnored() {
        when(this.exerciseService.findByPublicId("abc")).thenAnswer(_ -> {
            this.navigate(Map.of());
            return exercise42();
        });

        this.navigate(Map.of("exerciseId", "abc"));

        assertNull(this.find(IntegerField.class, "Filter by Exercise").getValue());
        assertEquals(List.of(NO_CONDITION), this.asked);
    }

    @Test
    @DisplayName("an exercise ID entered while the lookup runs is kept")
    void testExerciseParameter_idEnteredMeanwhileKept() {
        when(this.exerciseService.findByPublicId("abc")).thenAnswer(_ -> {
            this.find(IntegerField.class, "Filter by Exercise").setValue(7);
            this.clickByName("Enter Exercise ID...");
            return exercise42();
        });

        this.navigate(Map.of("exerciseId", "abc"));

        assertEquals(7, this.find(IntegerField.class, "Filter by Exercise").getValue());
        assertEquals(new CommentFilter(null, null, null, null, 7L, null, 0), this.asked.getLast());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("the exerciseId parameter fills the field and filters by it, until a navigation without it")
    void testExerciseParameter_filtersUntilGone() {
        when(this.exerciseService.findByPublicId("abc")).thenReturn(exercise42());

        this.navigate(Map.of("exerciseId", "abc"));

        assertEquals(42, this.find(IntegerField.class, "Filter by Exercise").getValue());
        assertEquals(List.of(new CommentFilter(null, null, null, null, 42L, null, 0)), this.asked);

        this.navigate(Map.of());

        assertNull(this.find(IntegerField.class, "Filter by Exercise").getValue());
        assertEquals(NO_CONDITION, this.asked.getLast());
    }

    @Test
    @DisplayName("an unknown exerciseId parameter warns and lists every comment")
    void testExerciseParameter_unknownListsEverything() {
        when(this.exerciseService.findByPublicId("gone")).thenReturn(Optional.empty());

        this.navigate(Map.of("exerciseId", "gone"));

        assertEquals(List.of(NO_CONDITION), this.asked);
        assertNull(this.find(IntegerField.class, "Filter by Exercise").getValue());
        this.notifications.verify(() -> NotificationUtil.showWarning("This exercise no longer exists."));
    }
}
