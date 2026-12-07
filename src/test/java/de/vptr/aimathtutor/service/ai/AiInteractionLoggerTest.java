package de.vptr.aimathtutor.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.fasterxml.jackson.databind.ObjectMapper;

import de.vptr.aimathtutor.dto.AiFeedbackDto;
import de.vptr.aimathtutor.dto.GraspableEventDto;
import de.vptr.aimathtutor.repository.AiInteractionRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.service.ExerciseService;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.TestExerciseFactory;
import de.vptr.aimathtutor.util.TestLogCapture;
import de.vptr.aimathtutor.util.VirtualThreads;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.InjectMock;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class AiInteractionLoggerTest {

    @Inject
    AiInteractionLogger aiInteractionLogger;

    @Inject
    AiInteractionRepository aiInteractionRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    ObjectMapper objectMapper;

    @Inject
    ExerciseService exerciseService;

    @InjectMock
    PermissionService permissionService;

    @InjectMock
    AuthService authService;

    @BeforeEach
    void setUp() {
        final var teacher = this.userRepository.findByUsername("teacher");
        Mockito.when(this.authService.requireCurrentUser()).thenReturn(teacher);
    }

    @SuppressWarnings("NullAway")
    private Long teacherId() {
        final var teacher = this.userRepository.findByUsername("teacher");
        assertNotNull(teacher, "Seeded teacher must exist");
        return teacher.id;
    }

    @SuppressWarnings("NullAway")
    private Long createExerciseId() {
        return TestExerciseFactory.createExercise(this.exerciseService).id;
    }

    @Test
    @DisplayName("logInteraction persists one AI interaction record")
    @TestTransaction
    void testLogInteraction_persistsRecord() {
        final var event = new GraspableEventDto();
        event.sessionId = "test-session-" + UUID.randomUUID();
        event.eventType = "simplify";
        event.expressionBefore = "2x+2";
        event.expressionAfter = "2(x+1)";
        event.correct = true;
        event.studentId = this.teacherId();
        event.exerciseId = this.createExerciseId();

        final var feedback = AiFeedbackDto.positive("Correct!");

        this.aiInteractionLogger.logInteraction(event, feedback);

        assertEquals(1, this.aiInteractionRepository.findBySessionId(event.sessionId, 0, 100).size(),
                "One interaction record should be persisted");
    }

    @Test
    @DisplayName("logInteraction works without user or exercise ids")
    @TestTransaction
    void testLogInteraction_noUserOrExercise() {
        final var event = new GraspableEventDto();
        event.sessionId = "anon-session-" + UUID.randomUUID();
        event.eventType = "expand";
        event.correct = false;
        // studentId and exerciseId intentionally null

        final var feedback = AiFeedbackDto.corrective("Check your work.");

        this.aiInteractionLogger.logInteraction(event, feedback);

        assertEquals(1, this.aiInteractionRepository.findBySessionId(event.sessionId, 0, 100).size(),
                "Record should be persisted even without user/exercise ids");
    }

    @Test
    @DisplayName("logInteraction sets correct field values on persisted record")
    @TestTransaction
    void testLogInteraction_setsCorrectFields() {
        final String sessionId = "fields-session-" + UUID.randomUUID();
        final var event = new GraspableEventDto();
        event.sessionId = sessionId;
        event.eventType = "factor";
        event.expressionBefore = "x^2";
        event.expressionAfter = "x*x";
        event.correct = true;

        final var feedback = AiFeedbackDto.hint("Good step!");

        this.aiInteractionLogger.logInteraction(event, feedback);

        final var records = this.aiInteractionRepository.findBySessionId(sessionId, 0, 100);
        assertNotNull(records);
        assertTrue(records.stream().anyMatch(r -> sessionId.equals(r.sessionId)),
                "Persisted record should have matching sessionId");
    }

    @Test
    @DisplayName("logQuestionInteraction persists two records (question + answer)")
    @TestTransaction
    void testLogQuestionInteraction_persistsTwoRecords() {
        final String sessionId = "q-session-" + UUID.randomUUID();

        this.aiInteractionLogger.logQuestionInteraction(sessionId, this.teacherId(), this.createExerciseId(),
                "What is the next step?", "Try factoring the expression.");

        assertEquals(2, this.aiInteractionRepository.findBySessionId(sessionId, 0, 100).size(),
                "logQuestionInteraction should persist exactly two records");
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("logQuestionInteraction works with null user and exercise ids")
    @TestTransaction
    void testLogQuestionInteraction_noUserOrExercise() {
        final String sessionId = "q-anon-session-" + UUID.randomUUID();

        this.aiInteractionLogger.logQuestionInteraction(sessionId, null, null, "Help me.", "Sure, here is help.");

        assertEquals(2, this.aiInteractionRepository.findBySessionId(sessionId, 0, 100).size(),
                "Two records should be persisted even without ids");
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("logQuestionInteraction records have correct event types")
    @TestTransaction
    void testLogQuestionInteraction_eventTypes() {
        final String sessionId = "evt-session-" + UUID.randomUUID();

        this.aiInteractionLogger.logQuestionInteraction(sessionId, null, null, "My question.", "My answer.");

        final var records = this.aiInteractionRepository.findBySessionId(sessionId, 0, 100);
        assertNotNull(records);
        assertEquals(2, records.size(), "Exactly two records for this session");
        assertTrue(records.stream().anyMatch(r -> "QUESTION".equals(r.eventType)),
                "One record should have eventType QUESTION");
        assertTrue(records.stream().anyMatch(r -> "QUESTION_ANSWER".equals(r.eventType)),
                "One record should have eventType QUESTION_ANSWER");
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("logInteraction falls back to UNKNOWN when eventType or feedbackType are null")
    @TestTransaction
    void testLogInteraction_nullEventTypeAndFeedbackType() {
        final var event = new GraspableEventDto();
        event.sessionId = "null-type-session-" + UUID.randomUUID();
        event.eventType = null;
        event.correct = null;

        final var feedback = new AiFeedbackDto();
        feedback.type = null;

        this.aiInteractionLogger.logInteraction(event, feedback);

        assertEquals(1, this.aiInteractionRepository.findBySessionId(event.sessionId, 0, 100).size(),
                "One interaction record should be persisted even with null types");

        final var records = this.aiInteractionRepository.findBySessionId(event.sessionId, 0, 100);
        assertNotNull(records);
        assertTrue(records.stream().anyMatch(r -> "UNKNOWN".equals(r.eventType)),
                "eventType should default to UNKNOWN");
        assertTrue(records.stream().anyMatch(r -> "UNKNOWN".equals(r.feedbackType)),
                "feedbackType should default to UNKNOWN");
    }

    @Test
    @DisplayName("logInteraction stores a blank event type as UNKNOWN and cuts a long one at 50 code points")
    @TestTransaction
    void testLogInteraction_storedEventType() {
        final var emoji = new String(Character.toChars(0x1F600));
        final var first50 = "a".repeat(49) + emoji;

        assertEquals("UNKNOWN", this.storedEventType("\0"));
        assertEquals("UNKNOWN", this.storedEventType("   "));
        assertEquals("UNKNOWN", this.storedEventType(" ".repeat(50) + "simplify"));
        // @NotBlank tests String.isBlank(), which also counts Unicode spaces such as EM SPACE
        assertEquals("UNKNOWN", this.storedEventType(Character.toString(0x2003)));
        assertEquals("UNKNOWN", this.storedEventType(Character.toString(0x2003).repeat(50) + "simplify"));
        assertEquals(first50, this.storedEventType(first50 + "b".repeat(10)));
    }

    private String storedEventType(final String eventType) {
        final var event = new GraspableEventDto();
        event.sessionId = "type-session-" + UUID.randomUUID();
        event.eventType = eventType;
        this.aiInteractionLogger.logInteraction(event, AiFeedbackDto.positive("Correct!"));
        final var records = this.aiInteractionRepository.findBySessionId(event.sessionId, 0, 100);
        assertEquals(1, records.size(), "the row exists");
        return Objects.requireNonNull(records.getFirst().eventType);
    }

    @Test
    @DisplayName("logQuestionInteraction logs nothing above DEBUG for an existing exercise and an unknown one")
    @TestTransaction
    void testLogQuestionInteraction_logsNothingAboveDebug() {
        final Long userId = this.teacherId();
        final Long exerciseId = this.createExerciseId();
        assertTrue(TestLogCapture
                .infoOrAbove(AiInteractionLogger.class, () -> this.aiInteractionLogger
                        .logQuestionInteraction("log-session-" + UUID.randomUUID(), userId, exerciseId, "Q?", "A."))
                .isEmpty());
        assertTrue(TestLogCapture
                .infoOrAbove(AiInteractionLogger.class, () -> this.aiInteractionLogger
                        .logQuestionInteraction("log-session-" + UUID.randomUUID(), userId, 999_999L, "Q?", "A."))
                .isEmpty());
    }

    @Test
    @DisplayName("logQuestionInteraction persists two records when user and exercise are not found")
    @TestTransaction
    void testLogQuestionInteraction_persistsTwoRecordsWhenUserAndExerciseNotFound() {
        final String sessionId = "notfound-session-" + UUID.randomUUID();

        this.aiInteractionLogger.logQuestionInteraction(sessionId, 999_999L, 999_999L, "Question?", "Answer.");

        assertEquals(2, this.aiInteractionRepository.findBySessionId(sessionId, 0, 100).size(),
                "Two records should still be persisted when user/exercise not found");
    }

    @Test
    @DisplayName("logQuestionInteraction links both records to the looked-up user and exercise")
    @TestTransaction
    void testLogQuestionInteraction_linksUserAndExercise() {
        final String sessionId = "link-session-" + UUID.randomUUID();
        final Long userId = this.teacherId();
        final Long exerciseId = this.createExerciseId();

        this.aiInteractionLogger.logQuestionInteraction(sessionId, userId, exerciseId, "Q?", "A.");

        final var records = this.aiInteractionRepository.findBySessionId(sessionId, 0, 100);
        assertEquals(2, records.size());
        records.forEach(r -> {
            assertNotNull(r.user, "record must carry the user");
            assertEquals(userId, r.user.id);
            assertNotNull(r.exercise, "record must carry the exercise");
            assertEquals(exerciseId, r.exercise.id);
        });
    }

    @Test
    @DisplayName("logQuestionInteraction leaves user and exercise null on both records for unknown ids")
    @TestTransaction
    void testLogQuestionInteraction_unknownIdsLeaveLinksNull() {
        final String sessionId = "nolink-session-" + UUID.randomUUID();

        this.aiInteractionLogger.logQuestionInteraction(sessionId, 999_999L, 999_999L, "Q?", "A.");

        final var records = this.aiInteractionRepository.findBySessionId(sessionId, 0, 100);
        assertEquals(2, records.size());
        records.forEach(r -> {
            assertNull(r.user);
            assertNull(r.exercise);
        });
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("logQuestionInteraction stores the question and answer lengths as the conversation context")
    @TestTransaction
    void testLogQuestionInteraction_conversationContext() throws Exception {
        final String sessionId = "ctx-session-" + UUID.randomUUID();

        this.aiInteractionLogger.logQuestionInteraction(sessionId, null, null, "What?", "Because of this.");

        final var records = this.aiInteractionRepository.findBySessionId(sessionId, 0, 100);
        assertEquals(2, records.size());
        for (final var eventType : List.of("QUESTION", "QUESTION_ANSWER")) {
            final var record = records.stream().filter(r -> eventType.equals(r.eventType)).findFirst().orElseThrow();
            assertNotNull(record.conversationContext, eventType);
            final var json = this.objectMapper.readTree(record.conversationContext);
            assertEquals(2, json.size(), eventType + ": only the two length keys");
            assertEquals(5, json.get("questionLength").asInt(), eventType);
            assertEquals(16, json.get("answerLength").asInt(), eventType);
        }
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Both logs commit from a virtual thread that has no request context or transaction")
    void testLogsCommitFromBareVirtualThread() {
        final String sessionId = "vt-session-" + UUID.randomUUID();
        final Long userId = QuarkusTransaction.requiringNew().call(this::teacherId);
        final var event = new GraspableEventDto();
        event.sessionId = sessionId;
        event.eventType = "simplify";
        event.studentId = userId;

        CompletableFuture.runAsync(() -> {
            this.aiInteractionLogger.logInteraction(event, AiFeedbackDto.positive("Correct!"));
            this.aiInteractionLogger.logQuestionInteraction(sessionId, userId, null, "Q?", "A.");
        }, VirtualThreads.perTask("log-test-")).join();

        final var users = QuarkusTransaction.requiringNew().call(() -> this.aiInteractionRepository
                .findBySessionId(sessionId, 0, 100).stream().map(r -> r.user != null ? r.user.id : null).toList());
        assertEquals(List.of(userId, userId, userId), users, "three rows, each linked to the user");
    }

    @Test
    @DisplayName("logInteraction stores its text without U+0000, so the insert succeeds")
    @TestTransaction
    void testLogInteraction_dropsNul() {
        final String nul = Character.toString(0);
        final var event = new GraspableEventDto();
        event.sessionId = "nul-session-" + UUID.randomUUID();
        event.eventType = "sim" + nul + "plify";
        event.expressionBefore = "2x" + nul + "+2";
        event.expressionAfter = "2(x" + nul + "+1)";
        event.correct = true;
        final var feedback = AiFeedbackDto.positive("Cor" + nul + "rect!");

        this.aiInteractionLogger.logInteraction(event, feedback);

        final var records = this.aiInteractionRepository.findBySessionId(event.sessionId, 0, 100);
        assertEquals(1, records.size());
        final var stored = records.get(0);
        assertEquals("simplify", stored.eventType);
        assertEquals("2x+2", stored.expressionBefore);
        assertEquals("2(x+1)", stored.expressionAfter);
        assertEquals("Correct!", stored.feedbackMessage);
        assertTrue(Objects.requireNonNull(stored.conversationContext).contains("\"exprBeforeLen\":4"));
    }

    @Test
    @DisplayName("logQuestionInteraction stores the question and the answer without U+0000, so the inserts succeed")
    @TestTransaction
    void testLogQuestionInteraction_dropsNul() {
        final String nul = Character.toString(0);
        final String sessionId = "nul-q-session-" + UUID.randomUUID();

        this.aiInteractionLogger.logQuestionInteraction(sessionId, this.teacherId(), this.createExerciseId(),
                "Wh" + nul + "y?", "Be" + nul + "cause.");

        final var records = this.aiInteractionRepository.findBySessionId(sessionId, 0, 100);
        assertEquals(2, records.size());
        assertTrue(records.stream().anyMatch(r -> "Why?".equals(r.studentMessage)));
        assertTrue(records.stream().anyMatch(r -> "Because.".equals(r.feedbackMessage)));
        assertTrue(records.stream()
                .allMatch(r -> Objects.requireNonNull(r.conversationContext).contains("\"questionLength\":4")));
    }

    @Test
    @DisplayName("logInteraction stores expressions over the limit cut with the marker, and the context lengths match")
    @TestTransaction
    void testLogInteraction_cutsExpressions() {
        final var event = new GraspableEventDto();
        event.sessionId = "cut-session-" + UUID.randomUUID();
        event.eventType = "simplify";
        event.expressionBefore = "b".repeat(AppConstants.AI_INPUT_MAX_LENGTH + 5);
        event.expressionAfter = "a".repeat(AppConstants.AI_INPUT_MAX_LENGTH + 1);

        this.aiInteractionLogger.logInteraction(event, AiFeedbackDto.positive("Correct!"));

        final var records = this.aiInteractionRepository.findBySessionId(event.sessionId, 0, 100);
        assertEquals(1, records.size());
        final var stored = records.get(0);
        assertEquals("b".repeat(AppConstants.AI_INPUT_MAX_LENGTH) + "...[truncated]", stored.expressionBefore);
        assertEquals("a".repeat(AppConstants.AI_INPUT_MAX_LENGTH) + "...[truncated]", stored.expressionAfter);
        final var context = Objects.requireNonNull(stored.conversationContext);
        assertTrue(context.contains("\"exprBeforeLen\":" + Objects.requireNonNull(stored.expressionBefore).length()));
        assertTrue(context.contains("\"exprAfterLen\":" + Objects.requireNonNull(stored.expressionAfter).length()));
    }

    @Test
    @DisplayName("logInteraction strips U+0000 before it cuts, so 2000 characters then U+0000 get no marker")
    @TestTransaction
    void testLogInteraction_stripsNulBeforeCut() {
        final var event = new GraspableEventDto();
        event.sessionId = "cut-nul-session-" + UUID.randomUUID();
        event.eventType = "simplify";
        event.expressionAfter = "a".repeat(AppConstants.AI_INPUT_MAX_LENGTH) + Character.toString(0);

        this.aiInteractionLogger.logInteraction(event, AiFeedbackDto.positive("Correct!"));

        final var records = this.aiInteractionRepository.findBySessionId(event.sessionId, 0, 100);
        assertEquals(1, records.size());
        assertEquals("a".repeat(AppConstants.AI_INPUT_MAX_LENGTH), records.get(0).expressionAfter);
    }

    @Test
    @DisplayName("logQuestionInteraction stores a question over the limit cut and the answer whole")
    @TestTransaction
    void testLogQuestionInteraction_cutsQuestion() {
        final String sessionId = "cut-q-session-" + UUID.randomUUID();
        final var answer = "z".repeat(AppConstants.AI_INPUT_MAX_LENGTH + 10);
        final var storedQuestion = "q".repeat(AppConstants.AI_INPUT_MAX_LENGTH) + "...[truncated]";

        this.aiInteractionLogger.logQuestionInteraction(sessionId, this.teacherId(), this.createExerciseId(),
                "q".repeat(AppConstants.AI_INPUT_MAX_LENGTH + 1), answer);

        final var records = this.aiInteractionRepository.findBySessionId(sessionId, 0, 100);
        assertEquals(2, records.size());
        assertTrue(records.stream().anyMatch(r -> storedQuestion.equals(r.studentMessage)));
        assertTrue(records.stream().anyMatch(r -> answer.equals(r.feedbackMessage)));
        assertTrue(records.stream().allMatch(r -> Objects.requireNonNull(r.conversationContext)
                .contains("\"questionLength\":" + storedQuestion.length())));
    }
}
