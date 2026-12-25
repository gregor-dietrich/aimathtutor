package de.vptr.aimathtutor.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Objects;

import jakarta.inject.Inject;
import jakarta.validation.ValidationException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.Mockito;

import de.vptr.aimathtutor.dto.GraspableEventDto;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.repository.StudentSessionRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.TestExerciseFactory;
import de.vptr.aimathtutor.util.TestLogCapture;
import io.quarkus.test.InjectMock;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class GraspableMathServiceTest {

    @Inject
    private GraspableMathService graspableMathService;

    @Inject
    private ExerciseService exerciseService;

    @Inject
    private UserRepository userRepository;

    @Inject
    private StudentSessionRepository studentSessionRepository;

    @InjectMock
    private PermissionService permissionService;

    @InjectMock
    private AuthService authService;

    @BeforeEach
    void setUp() {
        Mockito.doNothing().when(this.permissionService).requireExerciseAdd();
        Mockito.when(this.authService.requireCurrentUser()).thenReturn(this.student());
    }

    private UserEntity student() {
        final var user = this.userRepository.findByUsername("student1");
        assertNotNull(user, "Seeded student1 user should exist");
        return user;
    }

    @SuppressWarnings("NullAway")
    private Long createExercise() {
        return TestExerciseFactory.createExercise(this.exerciseService).id;
    }

    @Test
    @DisplayName("Should create session with UUID-shaped id and persist it")
    @TestTransaction
    void shouldCreateSession() {
        final String sessionId = this.graspableMathService.createSession(this.createExercise());

        assertNotNull(sessionId);
        assertEquals(36, sessionId.length(), "UUID string should be 36 chars");
        final var session = this.studentSessionRepository.findBySessionId(sessionId);
        assertNotNull(session);
        assertEquals(0, session.actionsCount);
        assertFalse(session.completed);
    }

    @Test
    @DisplayName("Should refuse createSession when the session has ended")
    @TestTransaction
    void shouldRefuseCreateSessionWhenSessionEnded() {
        final Long exerciseId = this.createExercise();
        Mockito.when(this.authService.requireCurrentUser())
                .thenThrow(new ValidationException(AppConstants.SESSION_ENDED_MESSAGE));
        final long before = this.studentSessionRepository.countAll();

        assertEquals(AppConstants.SESSION_ENDED_MESSAGE,
                assertThrows(ValidationException.class, () -> this.graspableMathService.createSession(exerciseId))
                        .getMessage());
        assertEquals(before, this.studentSessionRepository.countAll());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should refuse writes on another user's session and an ended session, leaving counters unchanged")
    @TestTransaction
    void shouldRefuseWritesByNonOwnerOrEndedSession() {
        final String sessionId = this.graspableMathService.createSession(this.createExercise());
        final var event = new GraspableEventDto();
        event.sessionId = sessionId;
        event.eventType = "simplify";
        event.correct = true;

        // another user
        final var teacher = this.userRepository.findByUsername("teacher");
        Mockito.when(this.authService.requireCurrentUser()).thenReturn(teacher);
        this.assertWritesRefused(sessionId, event);

        // ended session
        Mockito.when(this.authService.requireCurrentUser())
                .thenThrow(new ValidationException(AppConstants.SESSION_ENDED_MESSAGE));
        this.assertWritesRefused(sessionId, event);

        final var session = this.studentSessionRepository.findBySessionId(sessionId);
        assertEquals(0, session.actionsCount);
        assertEquals(0, session.correctActions);
        assertEquals(0, session.hintsUsed);
        assertFalse(session.completed);
        assertNull(session.endTime);
    }

    private void assertWritesRefused(final String sessionId, final GraspableEventDto event) {
        for (final Executable write : new Executable[] { () -> this.graspableMathService.processEvent(event, true),
                () -> this.graspableMathService.recordHintUsed(sessionId),
                () -> this.graspableMathService.markSessionComplete(sessionId) }) {
            assertEquals(AppConstants.SESSION_ENDED_MESSAGE,
                    assertThrows(ValidationException.class, write).getMessage());
        }
    }

    @Test
    @DisplayName("Should silently ignore writes on an unknown session")
    @TestTransaction
    void shouldIgnoreWritesOnUnknownSession() {
        final var event = new GraspableEventDto();
        event.sessionId = "not-a-session";
        assertTrue(TestLogCapture
                .infoOrAbove(GraspableMathService.class, () -> this.graspableMathService.processEvent(event, true))
                .isEmpty());
        this.graspableMathService.recordHintUsed("not-a-session");
        this.graspableMathService.markSessionComplete("not-a-session");
        assertNull(this.studentSessionRepository.findBySessionId("not-a-session"));
    }

    @Test
    @DisplayName("Should refuse to create a session when the exercise is missing")
    @TestTransaction
    void shouldRefuseWhenExerciseMissing() {
        assertEquals("Exercise not found",
                assertThrows(ValidationException.class, () -> this.graspableMathService.createSession(999_999L))
                        .getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should increment actions count and track correctness on processEvent")
    @TestTransaction
    void shouldProcessEventAndUpdateStats() {
        final String sessionId = this.graspableMathService.createSession(this.createExercise());
        final var event = new GraspableEventDto();
        event.sessionId = sessionId;
        event.eventType = "simplify";
        event.expressionAfter = "5x";
        event.correct = true;

        this.graspableMathService.processEvent(event, true);

        final var session = this.studentSessionRepository.findBySessionId(sessionId);
        assertEquals(1, session.actionsCount);
        assertEquals(1, session.correctActions);
        assertEquals("5x", session.finalExpression);
    }

    @Test
    @DisplayName("Should count a step that cannot complete the problem, but keep the final expression")
    @TestTransaction
    void shouldKeepFinalExpressionOnStepThatCannotComplete() {
        final String sessionId = this.graspableMathService.createSession(this.createExercise());
        final var event = new GraspableEventDto();
        event.sessionId = sessionId;
        event.eventType = "simplify";
        event.expressionAfter = "5x";
        this.graspableMathService.processEvent(event, true);
        event.expressionAfter = "y=3";

        this.graspableMathService.processEvent(event, false);

        final var session = Objects.requireNonNull(this.studentSessionRepository.findBySessionId(sessionId));
        assertEquals(2, session.actionsCount);
        assertEquals("5x", session.finalExpression);
    }

    @Test
    @DisplayName("Should store a final expression over the limit cut, and leave the event's expression whole")
    @TestTransaction
    void shouldCutFinalExpressionOverLimit() {
        final String sessionId = this.graspableMathService.createSession(this.createExercise());
        final var event = new GraspableEventDto();
        event.sessionId = sessionId;
        event.eventType = "simplify";
        final var whole = "x".repeat(AppConstants.AI_INPUT_MAX_LENGTH + 1);
        event.expressionAfter = whole;

        this.graspableMathService.processEvent(event, true);

        final var session = Objects.requireNonNull(this.studentSessionRepository.findBySessionId(sessionId));
        assertEquals("x".repeat(AppConstants.AI_INPUT_MAX_LENGTH) + "...[truncated]", session.finalExpression);
        assertEquals(whole, event.expressionAfter);
    }

    @Test
    @DisplayName("Should refuse a final expression holding U+0000 and keep the stored one")
    @TestTransaction
    void shouldRefuseNulInExpressionAfter() {
        final String sessionId = this.graspableMathService.createSession(this.createExercise());
        final var event = new GraspableEventDto();
        event.sessionId = sessionId;
        event.eventType = "simplify";
        event.expressionAfter = "a\0b";

        assertEquals(AppConstants.NUL_CHARACTER_MESSAGE,
                assertThrows(ValidationException.class, () -> this.graspableMathService.processEvent(event, true))
                        .getMessage());

        final var session = Objects.requireNonNull(this.studentSessionRepository.findBySessionId(sessionId));
        assertEquals(0, session.actionsCount);
        assertNull(session.finalExpression);
    }

    @Test
    @DisplayName("Should count all and only the correct actions of mixed events")
    @TestTransaction
    void shouldCountCorrectActionsOfMixedEvents() {
        final String sessionId = this.graspableMathService.createSession(this.createExercise());

        for (int i = 0; i < 4; i++) {
            final var event = new GraspableEventDto();
            event.sessionId = sessionId;
            event.eventType = "simplify";
            event.correct = i < 3;
            this.graspableMathService.processEvent(event, true);
        }

        final var session = this.studentSessionRepository.findBySessionId(sessionId);
        assertNotNull(session);
        assertEquals(4, session.actionsCount);
        assertEquals(3, session.correctActions);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should record hint usage")
    @TestTransaction
    void shouldRecordHintUsed() {
        final String sessionId = this.graspableMathService.createSession(this.createExercise());

        this.graspableMathService.recordHintUsed(sessionId);
        this.graspableMathService.recordHintUsed(sessionId);

        final var session = this.studentSessionRepository.findBySessionId(sessionId);
        assertEquals(2, session.hintsUsed);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should mark session as complete")
    @TestTransaction
    void shouldCompleteSession() {
        final String sessionId = this.graspableMathService.createSession(this.createExercise());

        this.graspableMathService.markSessionComplete(sessionId);

        final var session = this.studentSessionRepository.findBySessionId(sessionId);
        assertTrue(session.completed);
        assertNotNull(session.endTime);
    }

    @Test
    @DisplayName("Should detect completion when expressions match (whitespace-insensitive)")
    void shouldDetectCompletionForMatchingExpressions() {
        assertTrue(this.graspableMathService.checkCompletion("x = 5", " x=5 "));
        assertTrue(this.graspableMathService.checkCompletion("X = 5", "x=5"));
    }

    @Test
    @DisplayName("Should treat 5=x as equivalent to x=5 after normalization")
    void shouldNormalizeEquationOrdering() {
        assertTrue(this.graspableMathService.checkCompletion("5 = x", "x = 5"));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should not detect completion when expressions differ")
    void shouldNotDetectCompletionForDifferentExpressions() {
        assertFalse(this.graspableMathService.checkCompletion("x = 5", "x = 6"));
        assertFalse(this.graspableMathService.checkCompletion(null, "x = 5"));
        assertFalse(this.graspableMathService.checkCompletion("x = 5", null));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("checkCompletion returns false for both null inputs")
    void testCheckCompletion_bothNull() {
        assertFalse(this.graspableMathService.checkCompletion(null, null));
    }
}
