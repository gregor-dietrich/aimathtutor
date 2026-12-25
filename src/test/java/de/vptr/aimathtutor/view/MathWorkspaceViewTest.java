package de.vptr.aimathtutor.view;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.DisplayName;
import org.mockito.InjectMocks;
import org.mockito.Spy;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.router.BeforeEnterEvent;

import de.vptr.aimathtutor.dto.GraspableEventDto;
import de.vptr.aimathtutor.dto.GraspableProblemDto;

@DisplayName("MathWorkspaceView")
class MathWorkspaceViewTest extends AbstractWorkspaceViewTest {

    @Spy
    @InjectMocks
    private MathWorkspaceView view;

    @Override
    HorizontalLayout view() {
        return this.view;
    }

    @Override
    void open() {
        final var problem = new GraspableProblemDto();
        problem.initialExpression = "2x=4";
        problem.targetExpression = TARGET;
        when(this.authService.isAuthenticated()).thenReturn(true);
        when(this.aiTutorService.generateProblemAsync(any(), any()))
                .thenReturn(CompletableFuture.completedFuture(problem));

        this.attach(this.view);
        this.view.beforeEnter(mock(BeforeEnterEvent.class));
        this.view.onAttach(mock(AttachEvent.class));
    }

    @Override
    void step(final boolean canComplete) {
        this.view.onMathAction("simplify", "2x=4", TARGET, canComplete);
    }

    @Override
    void verifySteps(final List<GraspableEventDto> events, final int completions) {
        // This page has no session that counts steps
    }
}
