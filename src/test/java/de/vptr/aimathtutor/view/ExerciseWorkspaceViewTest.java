package de.vptr.aimathtutor.view;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.RouteParameters;

import de.vptr.aimathtutor.component.layout.ComponentTrees;
import de.vptr.aimathtutor.dto.ExerciseViewDto;
import de.vptr.aimathtutor.dto.GraspableEventDto;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.service.ExerciseService;

@DisplayName("ExerciseWorkspaceView")
class ExerciseWorkspaceViewTest extends AbstractWorkspaceViewTest {

    private static final Long EXERCISE_ID = 3L;
    private static final String SESSION_ID = "session-1";

    private int steps;

    @Mock
    private ExerciseService exerciseService;

    @Spy
    @InjectMocks
    private ExerciseWorkspaceView view;

    @Override
    HorizontalLayout view() {
        return this.view;
    }

    @Override
    void open() {
        final var exercise = new ExerciseViewDto(new ExerciseEntity());
        exercise.id = EXERCISE_ID;
        exercise.title = "Solve for x";
        exercise.published = true;
        exercise.graspableEnabled = true;
        exercise.graspableTargetExpression = TARGET;
        when(this.exerciseService.findByPublicId("exercise-1")).thenReturn(Optional.of(exercise));
        when(this.graspableMathService.createSession(EXERCISE_ID)).thenReturn(SESSION_ID);
        final var event = mock(BeforeEnterEvent.class);
        when(event.getRouteParameters()).thenReturn(new RouteParameters("exerciseId", "exercise-1"));

        this.attach(this.view);
        this.view.beforeEnter(event);
    }

    @Test
    @DisplayName("the hints come after the chat, so that a narrow window shows the chat first")
    void testLayout_hintsFollowChat() {
        this.open();

        assertTrue(ComponentTrees.descendants(this.view.getComponentAt(2), Button.class)
                .anyMatch(button -> "Request Hint".equals(button.getText())));
    }

    @Override
    void step(final boolean canComplete) {
        this.view.onMathAction("simplify", "2x=4", TARGET, canComplete);
        verify(this.graspableMathService, times(++this.steps)).processEvent(any(), anyBoolean());
        verify(this.graspableMathService, atLeastOnce()).processEvent(any(), eq(canComplete));
    }

    @Override
    void verifySteps(final List<GraspableEventDto> events, final int completions) {
        events.forEach(e -> verify(this.graspableMathService).processEvent(eq(e), anyBoolean()));
        verify(this.graspableMathService, times(completions)).markSessionComplete(SESSION_ID);
    }
}
