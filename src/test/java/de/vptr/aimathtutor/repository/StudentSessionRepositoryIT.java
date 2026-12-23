package de.vptr.aimathtutor.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.hibernate.Hibernate;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.dto.ActivityFilter;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.entity.StudentSessionEntity;
import de.vptr.aimathtutor.entity.UserEntity;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Integration tests for {@link StudentSessionRepository}.
 */
@QuarkusTest
public class StudentSessionRepositoryIT extends AbstractRepositoryIT {

    @Inject
    StudentSessionRepository sessionRepository;

    @Inject
    EntityManager entityManager;

    @Test
    @TestTransaction
    public void testSearchByUserOrExerciseTerm_returnsMatchingSession() {
        final UserEntity user = this.createUser("srch", "sessuser_");
        final ExerciseEntity ex = this.createExercise(user, "SearchableExercise", "x + 2");

        final StudentSessionEntity session = new StudentSessionEntity();
        session.sessionId = "sess-srch-" + UUID.randomUUID();
        session.user = user;
        session.exercise = ex;
        session.startTime = LocalDateTime.now(ZoneId.systemDefault());
        this.sessionRepository.persist(session);

        final List<StudentSessionEntity> found = this.sessionRepository.searchByUserOrExerciseTerm("sessuser_srch");
        Assertions.assertFalse(found.isEmpty());
        Assertions.assertTrue(found.stream().anyMatch(s -> Objects.equals(s.sessionId, session.sessionId)));
    }

    @Test
    @TestTransaction
    public void testCountActiveStudentsSince_includesRecentSession() {
        final UserEntity user = this.createUser("cnt", "sessuser_");
        final ExerciseEntity ex = this.createExercise(user, "CountExercise", "x + 2");

        final StudentSessionEntity session = new StudentSessionEntity();
        session.sessionId = "sess-cnt-" + UUID.randomUUID();
        session.user = user;
        session.exercise = ex;
        session.startTime = LocalDateTime.now(ZoneId.systemDefault()).minusMinutes(5);
        this.sessionRepository.persist(session);

        final long count = this.sessionRepository
                .countActiveStudentsSince(LocalDateTime.now(ZoneId.systemDefault()).minusHours(1));
        Assertions.assertTrue(count >= 1, "Should count at least the student we just created a session for");
    }

    @Test
    @TestTransaction
    public void testFindByUserId_returnsUserSessions() {
        final UserEntity user = this.createUser("byuid", "sessuser_");
        final ExerciseEntity ex = this.createExercise(user, "ByUserExercise", "x + 2");

        final StudentSessionEntity session = new StudentSessionEntity();
        session.sessionId = "sess-byuid-" + UUID.randomUUID();
        session.user = user;
        session.exercise = ex;
        session.startTime = LocalDateTime.now(ZoneId.systemDefault());
        this.sessionRepository.persist(session);

        final List<StudentSessionEntity> found = this.sessionRepository.findByUserId(Objects.requireNonNull(user.id));
        Assertions.assertFalse(found.isEmpty());
        Assertions.assertTrue(found.stream().anyMatch(s -> Objects.equals(s.sessionId, session.sessionId)));
    }

    private StudentSessionEntity createSession(final String suffix) {
        final UserEntity user = this.createUser(suffix, "sessuser2_");
        final ExerciseEntity ex = this.createExercise(user, "Ex_" + suffix, "x + 2");
        final StudentSessionEntity s = new StudentSessionEntity();
        s.sessionId = "sess-" + suffix + "-" + UUID.randomUUID();
        s.user = user;
        s.exercise = ex;
        s.startTime = LocalDateTime.now(ZoneId.systemDefault()).minusMinutes(5);
        s.completed = true;
        this.sessionRepository.persist(s);
        return s;
    }

    @Test
    @TestTransaction
    public void testFindBySessionId_found() {
        final StudentSessionEntity s = this.createSession("fsid");
        final StudentSessionEntity found = this.sessionRepository.findBySessionId(s.sessionId);
        Assertions.assertNotNull(found);
        Assertions.assertEquals(s.sessionId, found.sessionId);
    }

    @Test
    @TestTransaction
    public void testFindBySessionId_null() {
        Assertions.assertNull(this.sessionRepository.findBySessionId(null));
    }

    @Test
    @TestTransaction
    public void testFindBySessionIdWithRelations_found() {
        final StudentSessionEntity s = this.createSession("fsidwr");
        final StudentSessionEntity found = this.sessionRepository.findBySessionIdWithRelations(s.sessionId);
        Assertions.assertNotNull(found);
        Assertions.assertEquals(s.sessionId, found.sessionId);
    }

    @Test
    @TestTransaction
    public void testFindBySessionIdWithRelations_null() {
        Assertions.assertNull(this.sessionRepository.findBySessionIdWithRelations(null));
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testFindByUserId_null() {
        Assertions.assertTrue(this.sessionRepository.findByUserId(null).isEmpty());
    }

    @Test
    @TestTransaction
    public void testFindAll_returnsResults() {
        this.createSession("fall");
        Assertions.assertFalse(this.sessionRepository.findAll().isEmpty());
    }

    @Test
    @TestTransaction
    public void testFindByUserIdAndExerciseId_found() {
        final StudentSessionEntity s = this.createSession("fuidex");
        final Long uid = Objects.requireNonNull(Objects.requireNonNull(s.user).id);
        final Long exId = Objects.requireNonNull(Objects.requireNonNull(s.exercise).id);
        final List<StudentSessionEntity> result = this.sessionRepository.findByUserIdAndExerciseId(uid, exId);
        Assertions.assertFalse(result.isEmpty());
    }

    @Test
    @TestTransaction
    public void testFindByUserIdAndExerciseId_nullUserId() {
        Assertions.assertTrue(this.sessionRepository.findByUserIdAndExerciseId(null, 1L).isEmpty());
    }

    @Test
    @TestTransaction
    public void testFindByStartTimeAfter_found() {
        this.createSession("fstafter");
        final LocalDateTime yesterday = LocalDateTime.now(ZoneId.systemDefault()).minusDays(1);
        Assertions.assertFalse(this.sessionRepository.findByStartTimeAfter(yesterday).isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testFindByStartTimeAfter_null() {
        Assertions.assertTrue(this.sessionRepository.findByStartTimeAfter(null).isEmpty());
    }

    @Test
    @TestTransaction
    public void testFindByStartTimeBefore_found() {
        this.createSession("fstbefore");
        final LocalDateTime tomorrow = LocalDateTime.now(ZoneId.systemDefault()).plusDays(1);
        Assertions.assertFalse(this.sessionRepository.findByStartTimeBefore(tomorrow).isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testFindByStartTimeBefore_null() {
        Assertions.assertTrue(this.sessionRepository.findByStartTimeBefore(null).isEmpty());
    }

    @Test
    @TestTransaction
    public void testFindByUserIdIn_found() {
        final StudentSessionEntity s = this.createSession("fuidin");
        final Long userId = Objects.requireNonNull(Objects.requireNonNull(s.user).id);
        final List<StudentSessionEntity> result = this.sessionRepository.findByUserIdIn(List.of(userId));
        Assertions.assertFalse(result.isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testFindByUserIdIn_null() {
        Assertions.assertTrue(this.sessionRepository.findByUserIdIn(null).isEmpty());
    }

    @Test
    @TestTransaction
    public void testFindByUserIdIn_empty() {
        Assertions.assertTrue(this.sessionRepository.findByUserIdIn(List.of()).isEmpty());
    }

    @Test
    @TestTransaction
    public void testFindByStartTimeBetween_found() {
        this.createSession("fstbetween");
        final LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        final List<StudentSessionEntity> result = this.sessionRepository.findByStartTimeBetween(now.minusDays(1), now);
        Assertions.assertFalse(result.isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testFindByStartTimeBetween_null() {
        Assertions.assertTrue(this.sessionRepository.findByStartTimeBetween(null, null).isEmpty());
    }

    @Test
    @TestTransaction
    public void testCountByCompleted_returnsCount() {
        this.createSession("cntcmpl");
        final long count = this.sessionRepository.countByCompleted(true);
        Assertions.assertTrue(count >= 1);
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testCountByCompleted_null() {
        Assertions.assertEquals(0L, this.sessionRepository.countByCompleted(null));
    }

    @Test
    @TestTransaction
    public void testCountAll_returnsCount() {
        this.createSession("cntall");
        Assertions.assertTrue(this.sessionRepository.countAll() >= 1);
    }

    @Test
    @TestTransaction
    public void testCountActiveStudentsBetween_returnsCount() {
        this.createSession("cntactbet");
        final LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        final long count = this.sessionRepository.countActiveStudentsBetween(now.minusDays(1), now);
        Assertions.assertTrue(count >= 0);
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testCountActiveStudentsBetween_null() {
        Assertions.assertEquals(0L, this.sessionRepository.countActiveStudentsBetween(null, null));
    }

    @Test
    @TestTransaction
    public void testCountByStartTimeBetween_returnsCount() {
        this.createSession("cntstrbet");
        final LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        final long count = this.sessionRepository.countByStartTimeBetween(now.minusDays(1), now);
        Assertions.assertTrue(count >= 0);
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testCountByStartTimeBetween_null() {
        Assertions.assertEquals(0L, this.sessionRepository.countByStartTimeBetween(null, null));
    }

    @Test
    @TestTransaction
    public void testCountByStartTimeRangeHalfOpen_returnsCount() {
        this.createSession("cntsthalf");
        final LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        final long count = this.sessionRepository.countByStartTimeGreaterThanEqualAndStartTimeLessThan(now.minusDays(1),
                now.plusDays(1));
        Assertions.assertTrue(count >= 0);
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testCountByStartTimeRangeHalfOpen_null() {
        Assertions.assertEquals(0L,
                this.sessionRepository.countByStartTimeGreaterThanEqualAndStartTimeLessThan(null, null));
    }

    @Test
    @TestTransaction
    public void testFindCompletedSessionsByExercise_returnsList() {
        Assertions.assertNotNull(this.sessionRepository.findCompletedSessionsByExercise());
    }

    @Test
    @TestTransaction
    public void testSearchByUserOrExerciseTerm_null() {
        Assertions.assertTrue(this.sessionRepository.searchByUserOrExerciseTerm(null).isEmpty());
    }

    @Test
    @TestTransaction
    public void testSearchByUserOrExerciseTerm_empty() {
        Assertions.assertTrue(this.sessionRepository.searchByUserOrExerciseTerm("").isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testCountActiveStudentsSince_null() {
        Assertions.assertEquals(0L, this.sessionRepository.countActiveStudentsSince(null));
    }

    private String persistSession(final UserEntity user, final ExerciseEntity exercise, final LocalDateTime start) {
        final StudentSessionEntity session = new StudentSessionEntity();
        session.sessionId = "sess-flt-" + UUID.randomUUID();
        session.user = user;
        session.exercise = exercise;
        session.startTime = start;
        this.sessionRepository.persist(session);
        return Objects.requireNonNull(session.publicId);
    }

    /** The public IDs {@code findFiltered} returns for the filter, in its order. */
    private List<String> filtered(final ActivityFilter filter) {
        return this.sessionRepository.findFiltered(filter).stream().map(s -> Objects.requireNonNull(s.publicId))
                .toList();
    }

    @Test
    @TestTransaction
    public void testFindFiltered_textMatchesUsernameOrTitleLiterally() {
        final LocalDateTime start = LocalDateTime.of(2001, 3, 10, 12, 0);
        final UserEntity named = this.createUser("zqx_name", "fltuser_");
        final UserEntity plain = this.createUser("zqxyname", "fltuser_");
        final ExerciseEntity percent = this.createExercise(plain, "zqx 100% title", "x");
        final ExerciseEntity other = this.createExercise(plain, "zqx 1000 title", "x");
        final String byName = this.persistSession(named, other, start);
        final String byTitle = this.persistSession(plain, percent, start);

        Assertions.assertEquals(List.of(byName), this.filtered(new ActivityFilter("ZQX_NAME", null, null)));
        Assertions.assertEquals(List.of(byTitle), this.filtered(new ActivityFilter("zqx 100%", null, null)));
        Assertions.assertTrue(this.filtered(new ActivityFilter(null, null, null)).containsAll(List.of(byName, byTitle)),
                "empty filter");
    }

    @Test
    @TestTransaction
    public void testFindFiltered_findsUsernameStoredInJavaLowerCase() {
        final String stored = "İstanbul".toLowerCase(Locale.ROOT);
        final UserEntity user = this.createUser(stored, "");
        final ExerciseEntity exercise = this.createExercise(user, "FilterDottedExercise", "x");
        final String session = this.persistSession(user, exercise, LocalDateTime.of(2001, 3, 10, 12, 0));

        Assertions.assertEquals(List.of(session), this.filtered(new ActivityFilter("İstanbul", null, null)));
    }

    @Test
    @TestTransaction
    public void testFindFiltered_datesIncludeWholeDaysAndWorkAlone() {
        final UserEntity user = this.createUser("fltdate", "fltuser_");
        final ExerciseEntity exercise = this.createExercise(user, "FilterDateExercise", "x");
        final LocalDate day = LocalDate.of(2001, 3, 10);
        final String before = this.persistSession(user, exercise, day.atStartOfDay().minusSeconds(1));
        final String first = this.persistSession(user, exercise, day.atStartOfDay());
        final String last = this.persistSession(user, exercise, day.atTime(23, 59, 59));
        final String after = this.persistSession(user, exercise, day.plusDays(1).atStartOfDay());
        // The text keeps demo data and other sessions out
        final String name = "fltuser_fltdate";

        Assertions.assertEquals(List.of(after, last, first), this.filtered(new ActivityFilter(name, day, null)),
                "start only");
        Assertions.assertEquals(List.of(last, first, before), this.filtered(new ActivityFilter(name, null, day)),
                "end only, that day included");
        Assertions.assertEquals(List.of(last, first), this.filtered(new ActivityFilter(null, day, day)), "dates alone");
        Assertions.assertEquals(List.of(last, first), this.filtered(new ActivityFilter(name, day, day)),
                "all together");
    }

    @Test
    @TestTransaction
    public void testFindFiltered_orderAndFetchedRelations() {
        final UserEntity user = this.createUser("fltorder", "fltuser_");
        final ExerciseEntity exercise = this.createExercise(user, "FilterOrderExercise", "x");
        final LocalDateTime start = LocalDateTime.of(2001, 3, 10, 12, 0);
        final String tie = this.persistSession(user, exercise, start);
        final String otherTie = this.persistSession(user, exercise, start);
        final String newest = this.persistSession(user, exercise, start.plusHours(1));
        final boolean tieFirst = tie.compareTo(otherTie) > 0;
        this.entityManager.flush();
        this.entityManager.clear();

        final List<StudentSessionEntity> found =
                this.sessionRepository.findFiltered(new ActivityFilter("fltuser_fltorder", null, null));

        Assertions.assertEquals(List.of(newest, tieFirst ? tie : otherTie, tieFirst ? otherTie : tie),
                found.stream().map(s -> s.publicId).toList(), "newest start first, then higher public ID");
        Assertions.assertTrue(Hibernate.isInitialized(found.getFirst().user));
        Assertions.assertTrue(Hibernate.isInitialized(found.getFirst().exercise));
    }
}
