package de.vptr.aimathtutor.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.dto.ActivityFilter;
import de.vptr.aimathtutor.dto.AiInteractionViewDto;
import de.vptr.aimathtutor.dto.ExerciseViewDto;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.dto.StudentProgressSummaryDto;
import de.vptr.aimathtutor.dto.StudentSessionViewDto;
import de.vptr.aimathtutor.entity.AiInteractionEntity;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.entity.StudentSessionEntity;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.repository.AiInteractionRepository;
import de.vptr.aimathtutor.repository.ExerciseRepository;
import de.vptr.aimathtutor.repository.StudentSessionRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.TestExerciseFactory;
import io.quarkus.test.InjectMock;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class AnalyticsServiceTest {

    // The mocked PermissionService accepts any credentials; the service's own checks are tested with it
    // (the guard itself is tested in PermissionServiceTest)
    private static final SessionCredentials CREDENTIALS =
            new SessionCredentials("admin-public-id", "stamp", "session-key");

    @Inject
    AnalyticsService analyticsService;

    @Inject
    GraspableMathService graspableMathService;

    @Inject
    ExerciseService exerciseService;

    @Inject
    UserRepository userRepository;

    @InjectMock
    PermissionService permissionService;

    @InjectMock
    AuthService authService;

    @Inject
    StudentSessionRepository studentSessionRepository;

    @Inject
    ExerciseRepository exerciseRepository;

    @Inject
    AiInteractionRepository aiInteractionRepository;

    @SuppressWarnings("NullAway")
    private Long studentId() {
        final var user = this.userRepository.findByUsername("student1");
        assertNotNull(user, "Seeded student1 must exist");
        return user.id;
    }

    /** Creates an exercise owned by the teacher; {@link #createSessionFor} then switches the current user. */
    @SuppressWarnings("NullAway")
    private Long createExercise() {
        when(this.authService.requireCurrentUser()).thenReturn(this.userRepository.findByUsername("teacher"));
        final var suffix = UUID.randomUUID().toString().substring(0, 8);
        final var dto = TestExerciseFactory.exerciseDto("analytics_ex_" + suffix, "content " + suffix, true, false);
        final ExerciseViewDto created = this.exerciseService.createExercise(dto);
        return created.id;
    }

    /** Creates a session as the given user, whom the mocked auth service then reports as the current user. */
    private String createSessionFor(final Long userId, final Long exerciseId) {
        when(this.authService.requireCurrentUser()).thenReturn(this.userRepository.findById(userId));
        return this.graspableMathService.createSession(exerciseId);
    }

    private String createSessionWithInteraction(final Long studentId, final Long exerciseId, final String eventType,
            final String feedbackType) {
        final String sessionId = this.createSessionFor(studentId, exerciseId);
        final var interaction = new AiInteractionEntity();
        interaction.sessionId = sessionId;
        final var user = this.userRepository.findById(studentId);
        assertNotNull(user, "Seeded student1 must exist");
        interaction.user = user;
        final var exercise = this.exerciseRepository.findById(exerciseId);
        assertNotNull(exercise, "Created exercise must exist");
        interaction.exercise = exercise;
        interaction.eventType = eventType;
        interaction.feedbackType = feedbackType;
        this.aiInteractionRepository.persist(interaction);
        return sessionId;
    }

    private StudentSessionEntity createAndPersistSession(final Long studentId, final Long exerciseId) {
        final var exercise = this.exerciseRepository.findById(exerciseId);
        assertNotNull(exercise, "Created exercise must exist");
        final var user = this.userRepository.findById(studentId);
        assertNotNull(user, "Seeded student1 must exist");
        final var session = new StudentSessionEntity();
        session.sessionId = UUID.randomUUID().toString();
        session.user = user;
        session.exercise = exercise;
        this.studentSessionRepository.persist(session);
        return session;
    }

    private List<String> sessionIds(@Nullable final String text) {
        return this.analyticsService.getSessions(CREDENTIALS, new ActivityFilter(text, null, null)).stream()
                .map(s -> s.sessionId).toList();
    }

    private List<StudentProgressSummaryDto> summaries(@Nullable final String text) {
        return this.analyticsService.getProgressSummaries(CREDENTIALS, new ActivityFilter(text, null, null));
    }

    @Test
    @TestTransaction
    @DisplayName("getSessions without a condition lists a new session")
    void testGetSessions() {
        final Long studentId = this.studentId();
        final Long exerciseId = this.createExercise();
        final String sessionId = this.createSessionFor(studentId, exerciseId);

        assertTrue(this.sessionIds(null).contains(sessionId), "New session should appear in the list");
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    @DisplayName("getSessionsByUserAndExercise filters by both user and exercise")
    void testGetSessionsByUserAndExercise() {
        final Long studentId = this.studentId();
        final Long exerciseId = this.createExercise();
        final String sessionId = this.createSessionFor(studentId, exerciseId);

        final var otherStudent = this.userRepository.findByUsername("student2");
        assertNotNull(otherStudent, "Seeded student2 must exist");
        final Long otherStudentId = otherStudent.id;
        final Long otherExerciseId = this.createExercise();
        final String otherSessionId = this.createSessionFor(otherStudentId, otherExerciseId);

        final Long differentExerciseId = this.createExercise();
        final String sameUserDiffExerciseSessionId = this.createSessionFor(studentId, differentExerciseId);

        final String diffUserSameExerciseSessionId = this.createSessionFor(otherStudentId, exerciseId);

        final List<StudentSessionViewDto> sessions =
                this.analyticsService.getSessionsByUserAndExercise(studentId, exerciseId);
        assertNotNull(sessions);
        assertFalse(sessions.isEmpty());
        assertTrue(sessions.stream().anyMatch(s -> sessionId.equals(s.sessionId)),
                "Expected session should be present");
        final var exercise = this.exerciseRepository.findById(exerciseId);
        assertNotNull(exercise);
        final String expectedExercisePublicId = exercise.publicId;
        for (final StudentSessionViewDto s : sessions) {
            assertEquals("student1", s.username, "All sessions should belong to student1");
            assertEquals(expectedExercisePublicId, s.exercisePublicId, "All sessions should belong to the exercise");
        }
        assertFalse(sessions.stream().anyMatch(s -> sameUserDiffExerciseSessionId.equals(s.sessionId)),
                "Session with same user but different exercise should be excluded");
        assertFalse(sessions.stream().anyMatch(s -> diffUserSameExerciseSessionId.equals(s.sessionId)),
                "Session with different user but same exercise should be excluded");
        assertFalse(sessions.stream().anyMatch(s -> otherSessionId.equals(s.sessionId)),
                "Session from other student/exercise should not appear");
    }

    @Test
    @TestTransaction
    @DisplayName("getSessionBySessionId returns the session matching the string ID")
    void testGetSessionBySessionId() {
        final Long studentId = this.studentId();
        final Long exerciseId = this.createExercise();
        final String sessionId = this.createSessionFor(studentId, exerciseId);

        final StudentSessionViewDto found = this.analyticsService.getSessionBySessionId(CREDENTIALS, sessionId);
        assertNotNull(found);
        assertEquals(sessionId, found.sessionId);
    }

    @Test
    @TestTransaction
    @DisplayName("getSessionBySessionId returns null for unknown session ID")
    void testGetSessionBySessionId_notFound() {
        final StudentSessionViewDto result =
                this.analyticsService.getSessionBySessionId(CREDENTIALS, "nonexistent-session-id");
        assertNull(result);
    }

    @Test
    @TestTransaction
    @DisplayName("getAiInteractionsBySession returns the session's interactions a page at a time, oldest first")
    void testGetAiInteractionsBySession_found() {
        final Long exerciseId = this.createExercise();
        final String sessionId = this.createSessionWithInteraction(this.studentId(), exerciseId, "test_event", "HINT");
        for (var i = 1; i < 3; i++) {
            final var interaction = new AiInteractionEntity();
            interaction.sessionId = sessionId;
            interaction.eventType = "test_event";
            interaction.feedbackType = "HINT";
            interaction.studentMessage = "message " + i;
            this.aiInteractionRepository.persist(interaction);
        }

        final List<AiInteractionViewDto> firstPage =
                this.analyticsService.getAiInteractionsBySession(CREDENTIALS, sessionId, 0, 2);
        final List<AiInteractionViewDto> secondPage =
                this.analyticsService.getAiInteractionsBySession(CREDENTIALS, sessionId, 1, 2);

        assertEquals(2, firstPage.size());
        assertEquals("HINT", firstPage.get(0).feedbackType);
        assertNull(firstPage.get(0).studentMessage);
        assertEquals("message 1", firstPage.get(1).studentMessage);
        assertEquals(1, secondPage.size());
        assertEquals("message 2", secondPage.get(0).studentMessage);
    }

    @Test
    @TestTransaction
    @DisplayName("getAiInteractionsBySession returns empty list for unknown session")
    void testGetAiInteractionsBySession_notFound() {
        final List<AiInteractionViewDto> interactions =
                this.analyticsService.getAiInteractionsBySession(CREDENTIALS, "no-such-session", 0, 50);
        assertNotNull(interactions);
        assertTrue(interactions.isEmpty());
    }

    @Test
    @TestTransaction
    @DisplayName("getProgressSummaries without a condition returns entries for the seeded users")
    void testGetProgressSummaries_noCondition() {
        final List<StudentProgressSummaryDto> summaries = this.summaries(null);
        assertNotNull(summaries);
        assertFalse(summaries.isEmpty(), "Seeded users should produce at least one summary");
    }

    @Test
    @TestTransaction
    @DisplayName("getTotalSessionsCount increases by 1 when adding a session")
    void testGetTotalSessionsCount() {
        final Long studentId = this.studentId();
        final Long exerciseId = this.createExercise();
        final long before = this.analyticsService.getTotalSessionsCount();
        this.createAndPersistSession(studentId, exerciseId);
        final long after = this.analyticsService.getTotalSessionsCount();
        assertEquals(before + 1, after, "Adding one session should increase total count by 1");
    }

    @Test
    @TestTransaction
    @DisplayName("getCompletedSessionsCount increases by 1 when adding a completed session")
    void testGetCompletedSessionsCount() {
        final Long studentId = this.studentId();
        final Long exerciseId = this.createExercise();
        final long before = this.analyticsService.getCompletedSessionsCount();
        final var session = this.createAndPersistSession(studentId, exerciseId);
        session.completed = true;
        final long after = this.analyticsService.getCompletedSessionsCount();
        assertEquals(before + 1, after, "Adding one completed session should increase completed count by 1");
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    @DisplayName("getActiveStudentsCount increases by 1 when adding a student with an active session")
    void testGetActiveStudentsCount() {
        final var admin = this.userRepository.findByUsername("admin");
        assertNotNull(admin, "Seeded admin must exist");
        final Long adminId = admin.id;
        for (final var existing : this.studentSessionRepository.findByUserId(adminId)) {
            existing.delete();
        }
        final Long exerciseId = this.createExercise();
        final long before = this.analyticsService.getActiveStudentsCount();
        final var exercise = this.exerciseRepository.findById(exerciseId);
        assertNotNull(exercise, "Created exercise must exist");
        final var user = this.userRepository.findById(adminId);
        assertNotNull(user, "Seeded admin must exist");
        final var session = new StudentSessionEntity();
        session.sessionId = UUID.randomUUID().toString();
        session.user = user;
        session.exercise = exercise;
        session.startTime = LocalDateTime.now(ZoneId.systemDefault());
        this.studentSessionRepository.persist(session);
        final long after = this.analyticsService.getActiveStudentsCount();
        assertEquals(before + 1, after, "Adding one active student should increase active count by 1");
    }

    @Test
    @TestTransaction
    @DisplayName("getTodaySessionsCount increases by 1 when adding a session with today's date")
    void testGetTodaySessionsCount() {
        final Long studentId = this.studentId();
        final Long exerciseId = this.createExercise();
        final long before = this.analyticsService.getTodaySessionsCount();
        final var session = this.createAndPersistSession(studentId, exerciseId);
        session.startTime = LocalDateTime.now(ZoneId.systemDefault());
        final long after = this.analyticsService.getTodaySessionsCount();
        assertEquals(before + 1, after, "Adding one session with today's date should increase today count by 1");
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    @DisplayName("getSessions finds an exercise title with a dotted capital I")
    void testGetSessions_dottedCapitalI() {
        when(this.authService.requireCurrentUser()).thenReturn(this.userRepository.findByUsername("teacher"));
        final var dto = TestExerciseFactory.exerciseDto("İstanbul", "content " + UUID.randomUUID(), true, false);
        final Long exerciseId = this.exerciseService.createExercise(dto).id;
        final String sessionId = this.createSessionFor(this.studentId(), exerciseId);

        assertTrue(this.sessionIds("İstanbul").contains(sessionId));
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    @DisplayName("getSessions finds a username with a dotted capital I, capitalised or lower-cased by Java")
    void testGetSessions_dottedCapitalIinUsername() {
        // Capital: a pre-4.0.3 account or SQL; lower-cased: what 4.0.3 to 4.x stored. Each is found by its own
        // username branch, and the exercise titles hold no such letter, so only the username can match.
        final var rank = this.userRepository.findByUsername("student1").rank;
        final var capital = "İstanbul";
        final var sessionIds = new ArrayList<String>();
        for (final var username : List.of(capital, capital.toLowerCase(Locale.ROOT))) {
            final var user = new UserEntity();
            user.username = username;
            user.password = "pw";
            user.email = "dotted_" + UUID.randomUUID() + "@example.com";
            user.activated = true;
            user.rank = rank;
            this.userRepository.persist(user);
            sessionIds.add(this.createSessionFor(user.id, this.createExercise()));
        }

        assertTrue(this.sessionIds(capital).containsAll(sessionIds), "both usernames' sessions");
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    @DisplayName("getSessionsByUserGroupedByExercise returns empty map for null user")
    void testGetSessionsByUserGroupedByExercise_nullUser() {
        final var result = this.analyticsService.getSessionsByUserGroupedByExercise(null);
        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    @DisplayName("getProgressSummaries gives a user with no sessions zero sessions and success rate")
    void testGetProgressSummaries_noSessions() {
        final var admin = this.userRepository.findByUsername("admin");
        assertNotNull(admin, "Seeded admin must exist");
        final var summaries = this.summaries(admin.username);

        final var summary = summaries.stream().filter(s -> admin.username.equals(s.username)).findFirst().orElseThrow();
        assertEquals(0, summary.totalSessions);
        assertEquals(0.0, summary.successRate);
    }

    @Test
    @TestTransaction
    @DisplayName("getProgressSummaries counts a new session once")
    void testGetProgressSummaries_withSession() {
        final Long studentId = this.studentId();
        final int baselineTotal = this.studentSummary().totalSessions;

        this.createSessionFor(studentId, this.createExercise());

        assertEquals(baselineTotal + 1, this.studentSummary().totalSessions,
                "Creating one session should increase totalSessions by 1");
    }

    private StudentProgressSummaryDto studentSummary() {
        return this.summaries("student1").stream().filter(s -> "student1".equals(s.username)).findFirst().orElseThrow();
    }

    @Test
    @TestTransaction
    @DisplayName("getPublishedExerciseCount returns a non-negative count")
    void testGetPublishedExerciseCount() {
        final long count = this.analyticsService.getPublishedExerciseCount();
        assertTrue(count >= 0, "Published exercise count should be non-negative");
        final Long exerciseId = this.createExercise();
        assertNotNull(exerciseId);
        final long after = this.analyticsService.getPublishedExerciseCount();
        assertTrue(after >= count, "Creating an exercise should not decrease published count");
    }

    @Test
    @TestTransaction
    @DisplayName("getCompletionRateHistogram returns all six buckets")
    void testGetCompletionRateHistogram() {
        final Long studentId = this.studentId();
        final Long exerciseId = this.createExercise();
        final var session = this.createAndPersistSession(studentId, exerciseId);
        session.actionsCount = 10;
        session.correctActions = 5;

        final var hist = this.analyticsService.getCompletionRateHistogram();
        assertNotNull(hist);
        assertTrue(hist.containsKey("0%"));
        assertTrue(hist.containsKey("1-25%"));
        assertTrue(hist.containsKey("26-50%"));
        assertTrue(hist.containsKey("51-75%"));
        assertTrue(hist.containsKey("76-99%"));
        assertTrue(hist.containsKey("100%"));
    }

    @Test
    @TestTransaction
    @DisplayName("getHintUsageBuckets returns all four buckets")
    void testGetHintUsageBuckets() {
        final Long studentId = this.studentId();
        final Long exerciseId = this.createExercise();
        final var session = this.createAndPersistSession(studentId, exerciseId);
        session.hintsUsed = 2;

        final var buckets = this.analyticsService.getHintUsageBuckets();
        assertNotNull(buckets);
        assertTrue(buckets.containsKey("0 hints"));
        assertTrue(buckets.containsKey("1-3 hints"));
        assertTrue(buckets.containsKey("4-7 hints"));
        assertTrue(buckets.containsKey("8+ hints"));
    }

    @Test
    @TestTransaction
    @DisplayName("getRecentSessions returns sessions within the limit")
    void testGetRecentSessions() {
        final Long studentId = this.studentId();
        final Long exerciseId = this.createExercise();
        this.createSessionFor(studentId, exerciseId);

        final var recent = this.analyticsService.getRecentSessions(CREDENTIALS, 10);
        assertNotNull(recent);
        assertFalse(recent.isEmpty(), "Should find at least one recent session");
        assertTrue(recent.size() <= 10, "Should not exceed the limit");
    }

    @Test
    @TestTransaction
    @DisplayName("getTopStudentsByCompletion returns top students sorted by completion")
    void testGetTopStudentsByCompletion() {
        final var top = this.analyticsService.getTopStudentsByCompletion(CREDENTIALS, 5);
        assertNotNull(top);
        assertTrue(top.size() <= 5, "Should not exceed the limit");
        if (top.size() >= 2) {
            assertTrue(top.get(0).completedSessions >= top.get(1).completedSessions,
                    "Should be sorted descending by completed sessions");
        }
    }

    @Test
    @TestTransaction
    @DisplayName("getCompletedSessionsByExercise returns a non-null map")
    void testGetCompletedSessionsByExercise() {
        final Long studentId = this.studentId();
        final Long exerciseId = this.createExercise();
        final ExerciseEntity exercise = this.exerciseRepository.findById(exerciseId);
        assertNotNull(exercise, "Created exercise must exist");
        final var session = this.createAndPersistSession(studentId, exerciseId);
        session.completed = true;
        session.actionsCount = 5;
        session.correctActions = 4;

        final var stats = this.analyticsService.getCompletedSessionsByExercise();
        assertNotNull(stats);
        assertTrue(stats.containsKey(exercise.title), "Stats should contain the seeded exercise title");
        assertEquals(1, stats.get(exercise.title), "Should have exactly one completed session for the exercise");
    }
}
