package de.vptr.aimathtutor.view;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

import jakarta.annotation.Nullable;

import org.junit.jupiter.api.DisplayName;
import org.mockito.InjectMocks;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.router.BeforeEnterEvent;

import de.vptr.aimathtutor.dto.GraspableEventDto;
import de.vptr.aimathtutor.dto.GraspableProblemDto;

@DisplayName("MathWorkspaceView")
class MathWorkspaceViewTest extends WorkspaceViewTestSupport {

    @InjectMocks
    private MathWorkspaceView view;

    @Nullable
    private MathWorkspaceView attached;

    @Override
    void open() {
        final var problem = new GraspableProblemDto();
        problem.initialExpression = "2x=4";
        problem.targetExpression = TARGET;
        when(this.authService.isAuthenticated()).thenReturn(true);
        when(this.aiTutorService.generateProblemAsync(any(), any()))
                .thenReturn(CompletableFuture.completedFuture(problem));

        final var opened = this.attached(this.view);
        this.attached = opened;
        opened.beforeEnter(mock(BeforeEnterEvent.class));
        opened.onAttach(mock(AttachEvent.class));
    }

    @Override
    void step(final boolean canComplete) {
        Objects.requireNonNull(this.attached).onMathAction("simplify", "2x=4", TARGET, canComplete);
    }

    @Override
    void verifySteps(final List<GraspableEventDto> events, final int completions) {
        // Nothing is stored for this page
    }
}
