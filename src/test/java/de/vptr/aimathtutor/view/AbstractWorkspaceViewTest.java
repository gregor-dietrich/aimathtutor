package de.vptr.aimathtutor.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.MockitoAnnotations;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.server.Command;

import de.vptr.aimathtutor.component.layout.AiChatPanel;
import de.vptr.aimathtutor.dto.GraspableEventDto;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.service.GraspableMathService;
import de.vptr.aimathtutor.service.ai.AiTutorService;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.AppStyles;
import de.vptr.aimathtutor.util.NotificationUtil;

/**
 * What the views with a math canvas share. A subclass declares its view with {@code @Spy} and {@code @InjectMocks} and
 * opens it with a problem whose target is {@link #TARGET}.
 */
abstract class AbstractWorkspaceViewTest {

    static final String TARGET = "x=2";
    private static final Long USER_ID = 7L;

    @Mock
    AuthService authService;

    @Mock
    AiTutorService aiTutorService;

    @Mock
    GraspableMathService graspableMathService;

    /** Held in a field: {@code UI.setCurrent} keeps only a weak reference. */
    private final UI ui = mock(UI.class);

    private AutoCloseable mocks;
    private MockedStatic<NotificationUtil> notifications;

    /** The view under test. */
    abstract HorizontalLayout view();

    /** Opens the view with a problem on its canvas. */
    abstract void open();

    /** Calls the view as the canvas does for a step that reaches the target. */
    abstract void step(boolean canComplete);

    /** Verifies what only this view does with the steps it was told about. */
    abstract void verifySteps(List<GraspableEventDto> events, int completions);

    @BeforeEach
    void setUp() {
        this.mocks = MockitoAnnotations.openMocks(this);
        this.notifications = mockStatic(NotificationUtil.class);
        when(this.ui.getPage()).thenReturn(mock(Page.class));
        doAnswer(invocation -> {
            invocation.<Command>getArgument(0).execute();
            return null;
        }).when(this.ui).access(any());
        UI.setCurrent(this.ui);

        final var user = new UserEntity();
        user.id = USER_ID;
        when(this.authService.requireCurrentUser()).thenReturn(user);
        when(this.graspableMathService.checkCompletion(TARGET, TARGET)).thenReturn(true);
        when(this.aiTutorService.analyzeMathActionAndLogAsync(any(), any(), any()))
                .thenReturn(new CompletableFuture<>());
    }

    @AfterEach
    void tearDown() throws Exception {
        UI.setCurrent(null);
        this.notifications.close();
        this.mocks.close();
    }

    /** Makes the view one that is attached to the mocked UI. */
    void attach(final Component spiedView) {
        doReturn(Optional.of(this.ui)).when(spiedView).getUI();
    }

    @Test
    @DisplayName("a step on an inserted equation does not complete the problem, but is handled otherwise")
    void testStep_insertedEquationDoesNotComplete() {
        this.open();

        this.step(false);

        this.assertSteps(false);
    }

    @Test
    @DisplayName("a step on the problem's equation completes it")
    void testStep_problemEquationCompletes() {
        this.open();

        this.step(true);

        this.assertSteps(true);
    }

    @Test
    @DisplayName("the problem can still be completed after a step on an inserted equation")
    void testStep_completesAfterInsertedEquation() {
        this.open();

        this.step(false);
        this.step(true);

        this.assertSteps(false, true);
    }

    @Test
    @DisplayName("a second step that reaches the target does not complete the problem again")
    void testStep_completesOnce() {
        this.open();

        this.step(true);
        this.step(true);

        this.assertSteps(true);
    }

    @Test
    @DisplayName("the chat is the page's second child, where the stylesheet expects it")
    void testLayout_chatIsSecondChild() {
        this.open();

        assertTrue(this.view().hasClassName(AppStyles.CHAT_BELOW));
        final var chat = assertInstanceOf(AiChatPanel.class, this.view().getComponentAt(1));
        assertTrue(chat.hasClassName(AppStyles.CHAT_PANEL));
    }

    /** Asserts which of the steps completed the problem, and that each of them was sent for feedback. */
    private void assertSteps(final Boolean... completed) {
        final var captor = ArgumentCaptor.forClass(GraspableEventDto.class);
        verify(this.aiTutorService, times(completed.length)).analyzeMathActionAndLogAsync(captor.capture(), any(),
                eq(String.valueOf(USER_ID)));
        final var events = captor.getAllValues();
        assertEquals(List.of(completed), events.stream().map(e -> Boolean.TRUE.equals(e.isComplete)).toList());

        final var completions = (int) List.of(completed).stream().filter(Boolean.TRUE::equals).count();
        this.notifications.verify(() -> NotificationUtil.showSuccess(AppConstants.EXERCISE_SOLVED_MESSAGE),
                times(completions));
        this.verifySteps(events, completions);
    }
}
