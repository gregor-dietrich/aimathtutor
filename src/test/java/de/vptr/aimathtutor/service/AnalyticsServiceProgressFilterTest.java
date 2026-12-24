package de.vptr.aimathtutor.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.dto.ActivityFilter;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.entity.StudentSessionEntity;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.repository.ExerciseRepository;
import de.vptr.aimathtutor.repository.StudentSessionRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.service.security.PermissionService;
import io.quarkus.test.InjectMock;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;

@QuarkusTest
class AnalyticsServiceProgressFilterTest {

    // The mocked PermissionService accepts any credentials; the service's own checks are tested with it
    // (the guard itself is tested in PermissionServiceTest)
    private static final SessionCredentials CREDENTIALS =
            new SessionCredentials("admin-public-id", "stamp", "session-key");

    private static final LocalDate DAY = LocalDate.of(2001, 3, 10);
    private static final LocalDateTime NOON = DAY.atTime(12, 0);

    @Inject
    AnalyticsService analyticsService;

    @InjectSpy
    UserRepository userRepository;

    @Inject
    ExerciseRepository exerciseRepository;

    @Inject
    StudentSessionRepository studentSessionRepository;

    @Inject
    EntityManager entityManager;

    @InjectMock
    PermissionService permissionService;

    /** A new student with the given username, created at the given time, which orders the user listing. */
    @SuppressWarnings("NullAway")
    private UserEntity createStudent(final String username, final LocalDateTime created) {
        final var user = new UserEntity();
        user.username = username;
        user.password = "pw";
        user.email = username + "@example.com";
        user.activated = true;
        user.rank = this.userRepository.findByUsername("student1").rank;
        this.userRepository.persist(user);
        this.userRepository.flush();
        this.entityManager.createNativeQuery("UPDATE users SET created = ?1 WHERE id = ?2").setParameter(1, created)
                .setParameter(2, user.id).executeUpdate();
        return user;
    }

    private ExerciseEntity createExercise(final String title) {
        final var exercise = new ExerciseEntity();
        exercise.title = title;
        exercise.content = "x + 1";
        this.exerciseRepository.persist(exercise);
        return exercise;
    }

    private void createSession(final UserEntity user, final ExerciseEntity exercise, final LocalDateTime start) {
        final var session = new StudentSessionEntity();
        session.sessionId = UUID.randomUUID().toString();
        session.user = user;
        session.exercise = exercise;
        session.startTime = start;
        this.studentSessionRepository.persist(session);
    }

    private List<String> usernames(final ActivityFilter filter) {
        return this.analyticsService.getProgressSummaries(CREDENTIALS, filter).stream()
                .map(s -> Objects.requireNonNull(s.username)).toList();
    }

    @Test
    @TestTransaction
    @DisplayName("Progress summaries combine text and dates, keep the user order and total whole histories")
    void testGetProgressSummaries() {
        final var prefix = "prg" + UUID.randomUUID().toString().substring(0, 8);
        final var older = this.createStudent(prefix + "_older", NOON.minusDays(2));
        final var newer = this.createStudent(prefix + "_newer", NOON.minusDays(1));
        final var idle = this.createStudent(prefix + "_idle", NOON);
        final var exercise = this.createExercise(prefix);
        this.createSession(older, exercise, NOON);
        this.createSession(older, exercise, NOON.plusHours(1));
        this.createSession(older, exercise, NOON.plusDays(30));
        this.createSession(newer, exercise, NOON);
        this.createSession(idle, exercise, NOON.plusDays(30));
        final var inRange = List.of(prefix + "_newer", prefix + "_older");

        final var combined =
                this.analyticsService.getProgressSummaries(CREDENTIALS, new ActivityFilter(prefix, DAY, DAY));
        assertEquals(inRange, combined.stream().map(s -> s.username).toList());
        assertEquals(List.of(1, 3), combined.stream().map(s -> s.totalSessions).toList(),
                "totals include sessions outside the range");

        final var everyone =
                this.analyticsService.getProgressSummaries(CREDENTIALS, new ActivityFilter(null, null, null));
        assertEquals(List.of(1, 1, 3), everyone.stream()
                .filter(s -> Objects.requireNonNull(s.username).startsWith(prefix)).map(s -> s.totalSessions).toList(),
                "no condition");

        assertEquals(inRange, this.usernames(new ActivityFilter(null, DAY, DAY)), "dates alone");
        assertEquals(List.of(prefix + "_idle", prefix + "_newer", prefix + "_older"),
                this.usernames(new ActivityFilter(prefix, null, null)), "text alone");
        assertEquals(List.of(), this.usernames(new ActivityFilter(prefix, DAY.minusDays(1), DAY.minusDays(1))),
                "no session in the range");
        assertEquals(List.of(), this.usernames(new ActivityFilter(prefix + "_nobody", null, null)), "no user");
    }

    @Test
    @TestTransaction
    @DisplayName("Dates alone list the active users, newest first, without loading every user")
    void testGetProgressSummaries_datesAlone() {
        final var prefix = "prg" + UUID.randomUUID().toString().substring(0, 8);
        final var exercise = this.createExercise(prefix);
        // The newer user has the lower ID, so the order can only come from the creation time
        this.createSession(this.createStudent(prefix + "_newer", NOON), exercise, NOON);
        this.createSession(this.createStudent(prefix + "_older", NOON.minusDays(1)), exercise, NOON);
        this.entityManager.flush();
        this.entityManager.clear();

        assertEquals(List.of(prefix + "_newer", prefix + "_older"), this.usernames(new ActivityFilter(null, DAY, DAY)));
        verify(this.userRepository, never()).findAll();
    }
}
