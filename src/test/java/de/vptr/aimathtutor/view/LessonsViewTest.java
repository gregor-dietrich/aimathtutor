package de.vptr.aimathtutor.view;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.BeforeEnterEvent;

import de.vptr.aimathtutor.service.ExerciseService;
import de.vptr.aimathtutor.service.LessonService;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.util.AsyncDataLoader;

@DisplayName("LessonsView")
class LessonsViewTest {

    private static final long LOAD_TIMEOUT_MS = 5000;
    private static final Long USER_ID = 7L;

    @Mock
    private AuthService authService;

    @Mock
    private LessonService lessonService;

    @Mock
    private ExerciseService exerciseService;

    @InjectMocks
    private LessonsView view;

    private final BeforeEnterEvent beforeEnter = mock(BeforeEnterEvent.class);
    private final AfterNavigationEvent afterNavigation = mock(AfterNavigationEvent.class);

    private AutoCloseable mocks;

    @BeforeEach
    void setUp() {
        this.mocks = MockitoAnnotations.openMocks(this);
        when(this.authService.getUserId()).thenReturn(USER_ID);
    }

    @AfterEach
    void tearDown() throws Exception {
        this.mocks.close();
    }

    @Test
    @DisplayName("a navigation starts the lessons load")
    void testNavigation_startsLoad() {
        this.view.beforeEnter(this.beforeEnter);
        this.view.afterNavigation(this.afterNavigation);

        verify(this.lessonService, timeout(LOAD_TIMEOUT_MS)).getAllLessons();
        verify(this.exerciseService, timeout(LOAD_TIMEOUT_MS)).findPublishedExercisesByLessonMap(USER_ID);
    }

    @Test
    @DisplayName("a further navigation to the same instance starts the load again")
    void testNavigation_reusedInstanceLoadsAgain() {
        this.view.beforeEnter(this.beforeEnter);
        this.view.afterNavigation(this.afterNavigation);
        this.view.beforeEnter(this.beforeEnter);
        this.view.afterNavigation(this.afterNavigation);

        verify(this.lessonService, timeout(LOAD_TIMEOUT_MS).times(2)).getAllLessons();
    }

    @Test
    @DisplayName("beforeEnter alone starts no load")
    void testBeforeEnter_startsNoLoad() {
        // The static mock sees the test thread's calls, which is where a view starts a load.
        try (var loader = mockStatic(AsyncDataLoader.class)) {
            this.view.beforeEnter(this.beforeEnter);

            loader.verifyNoInteractions();
        }
    }
}
