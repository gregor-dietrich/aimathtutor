package de.vptr.aimathtutor.view.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

import jakarta.validation.ValidationException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.MockitoAnnotations;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentEventListener;
import com.vaadin.flow.component.HasLabel;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.confirmdialog.ConfirmDialog.ConfirmEvent;
import com.vaadin.flow.component.datepicker.DatePicker;
import com.vaadin.flow.component.grid.Grid;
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
import de.vptr.aimathtutor.component.button.EditButton;
import de.vptr.aimathtutor.component.button.RefreshButton;
import de.vptr.aimathtutor.component.dialog.ConfirmationDialog;
import de.vptr.aimathtutor.component.dialog.FormDialog;
import de.vptr.aimathtutor.component.layout.ComponentTrees;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.service.UserRankService;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.util.AsyncDataLoader;
import de.vptr.aimathtutor.util.NotificationUtil;

/**
 * Shared set-up of the admin view tests: a signed-in administrator, loads that run at once and mocked notifications. A
 * subclass declares its view with {@code @InjectMocks} and the mocks of its services.
 */
abstract class AdminListViewTestSupport {

    static final SessionCredentials CREDENTIALS = new SessionCredentials("admin-public-id", "stamp", "session-key");
    static final String INVALID_FIELD_WARNING = "Please check the filter fields for errors";
    static final String REVERSED_DATES_WARNING = "Start date must not be after end date";

    @Mock
    AuthService authService;

    @Mock
    UserRankService userRankService;

    MockedStatic<NotificationUtil> notifications;

    /** While set, the result of a load is kept in {@link #held} instead of being applied. */
    boolean holdResults;
    final List<Runnable> held = new ArrayList<>();
    /** When set, the next load times out: only its failure callback runs, and its work is kept in {@link #held}. */
    boolean timeOutNext;

    private AutoCloseable mocks;
    private MockedStatic<AsyncDataLoader> loader;

    /** The view under test. */
    abstract AbstractAdminView view();

    @BeforeEach
    void setUpAdmin() {
        this.mocks = MockitoAnnotations.openMocks(this);
        AbstractAdminViewTest.signInAdmin(this.authService, this.userRankService);
        when(this.authService.currentSessionCredentials()).thenReturn(CREDENTIALS);
        // Every load runs at once, on the test thread
        this.loader = mockStatic(AsyncDataLoader.class, invocation -> {
            final Supplier<Object> supplier = invocation.getArgument(0);
            final Consumer<Object> onSuccess = invocation.getArgument(2);
            if (this.timeOutNext) {
                this.timeOutNext = false;
                this.held.add(() -> {
                    final var _ = supplier.get();
                });
                invocation.<Runnable>getArgument(3).run();
                return null;
            }
            final Object result;
            try {
                result = supplier.get();
            } catch (final ValidationException refusal) {
                // A refusal by ValidationException runs the failure callback; anything else fails the test
                if (invocation.getArguments()[3] instanceof final Runnable onError) {
                    onError.run();
                    return null;
                }
                throw refusal;
            }
            if (this.holdResults) {
                this.held.add(() -> onSuccess.accept(result));
            } else {
                onSuccess.accept(result);
            }
            return null;
        });
        this.notifications = mockStatic(NotificationUtil.class);
    }

    @AfterEach
    void tearDownAdmin() throws Exception {
        this.notifications.close();
        this.loader.close();
        this.mocks.close();
    }

    void navigate() {
        this.navigate(Map.of());
    }

    void navigate(final Map<String, String> parameters) {
        final var event = mock(BeforeEnterEvent.class);
        when(event.getLocation()).thenReturn(new Location("admin", QueryParameters.simple(parameters)));
        this.view().beforeEnter(event);
        this.view().afterNavigation(mock(AfterNavigationEvent.class));
    }

    <T extends Component> T find(final Class<T> type, final String label) {
        return ComponentTrees.descendants(this.view(), type)
                .filter(c -> c instanceof final HasLabel field && label.equals(field.getLabel())).findFirst()
                .orElseThrow();
    }

    <T extends Component> T findFirst(final Class<T> type) {
        return ComponentTrees.descendants(this.view(), type).findFirst().orElseThrow();
    }

    /** The icon button with this accessible name. */
    Button buttonByName(final String name) {
        return ComponentTrees.descendants(this.view(), Button.class)
                .filter(b -> name.equals(b.getElement().getAttribute("aria-label"))).findFirst().orElseThrow();
    }

    void clickByName(final String name) {
        this.buttonByName(name).click();
    }

    /** Clicks the button with this text. */
    void clickByText(final String text) {
        clickByText(this.view(), text);
    }

    /** Clicks the button with this text in a component, such as the content of a dialog. */
    static void clickByText(final Component root, final String text) {
        ComponentTrees.descendants(root, Button.class).filter(b -> text.equals(b.getText())).findFirst().orElseThrow()
                .click();
    }

    void clickRefresh() {
        this.findFirst(RefreshButton.class).click();
    }

    @SuppressWarnings("unchecked")
    <T> Grid<T> grid() {
        return this.findFirst(Grid.class);
    }

    <T> List<T> rows() {
        return this.<T>grid().getListDataView().getItems().toList();
    }

    /** The button of this type in a row's action column, the last one. */
    @SuppressWarnings("unchecked")
    <T, B extends Button> B rowButton(final T row, final Class<B> type) {
        final var actions =
                ((ComponentRenderer<?, T>) this.<T>grid().getColumns().getLast().getRenderer()).createComponent(row);
        return ComponentTrees.descendants(actions, type).findFirst().orElseThrow();
    }

    /** Confirms the deletion of a row through its delete button. */
    <T> void delete(final T row) {
        confirm(this.rowButton(row, DeleteButton.class));
    }

    /** Clicks a button that asks for a confirmation, and confirms it. */
    @SuppressWarnings("unchecked")
    static void confirm(final Button button) {
        final var confirmed = new ArrayList<ComponentEventListener<ConfirmEvent>>();

        // The confirmation dialog needs a UI to open; take its action instead
        try (var _ = mockConstruction(ConfirmationDialog.class,
                (_, context) -> confirmed.add((ComponentEventListener<ConfirmEvent>) context.arguments().getFirst()))) {
            button.click();
        }
        confirmed.getFirst().onComponentEvent(mock(ConfirmEvent.class));
    }

    /**
     * Navigates to the view and opens the edit dialog of a row.
     *
     * @param row
     *            gives the row once the view shows its list
     * @return the content of the dialog, which itself needs a UI to open
     */
    Component editDialog(final Supplier<?> row) {
        final var content = ArgumentCaptor.forClass(Component.class);
        try (var dialogs = mockConstruction(FormDialog.class)) {
            this.navigate();
            this.rowButton(row.get(), EditButton.class).click();
            verify(dialogs.constructed().getFirst()).add(content.capture());
        }
        return content.getValue();
    }

    /** Types the search text and sets both dates to the day. */
    void fillSearchAndDates(final String text, final LocalDate day) {
        this.find(TextField.class, "Search").setValue(text);
        this.find(DatePicker.class, "Start Date").setValue(day);
        this.find(DatePicker.class, "End Date").setValue(day);
    }

    /**
     * Refreshes with an unreadable start date, then filters with reversed dates: both warn and load nothing.
     *
     * @param asked
     *            the filters of the loads, empty before the call
     */
    void assertDatesRefused(final List<?> asked) {
        final var start = this.find(DatePicker.class, "Start Date");
        final var day = LocalDate.of(2026, 3, 10);

        typeUnreadable(start);
        this.clickRefresh();
        this.notifications.verify(() -> NotificationUtil.showWarning(INVALID_FIELD_WARNING));

        start.setValue(day.plusDays(1));
        this.find(DatePicker.class, "End Date").setValue(day);
        this.clickByName("Filter by Date");
        this.notifications.verify(() -> NotificationUtil.showWarning(REVERSED_DATES_WARNING));

        assertEquals(List.of(), asked);
    }

    /** Leaves the picker as the browser does when its text cannot be read: without a value, and invalid. */
    static void typeUnreadable(final DatePicker picker) {
        final var element = picker.getElement();
        element.setProperty("_inputElementValue", "soon");
        element.getNode().getFeature(ElementListenerMap.class)
                .fireEvent(new DomEvent(element, "unparsable-change", JacksonUtils.createObjectNode()));
    }
}
