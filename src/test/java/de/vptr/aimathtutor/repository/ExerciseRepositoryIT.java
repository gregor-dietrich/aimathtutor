package de.vptr.aimathtutor.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.hibernate.Hibernate;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.dto.ExerciseFilter;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.entity.UserRankEntity;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Integration tests for {@link ExerciseRepository}.
 */
@QuarkusTest
public class ExerciseRepositoryIT {

    @Inject
    ExerciseRepository exerciseRepository;
    @Inject
    UserRepository userRepository;
    @Inject
    UserRankRepository userRankRepository;
    @Inject
    LessonRepository lessonRepository;
    @Inject
    EntityManager entityManager;

    private UserEntity createUser(final String suffix) {
        final UserRankEntity rank = new UserRankEntity();
        rank.name = "Rank_" + suffix;
        this.userRankRepository.persist(rank);

        final UserEntity user = new UserEntity();
        user.username = "exuser_" + suffix;
        user.password = "pw";
        user.email = "exuser_" + suffix + "@example.com";
        user.activated = true;
        user.rank = rank;
        this.userRepository.persist(user);
        return user;
    }

    private ExerciseEntity createExercise(final UserEntity user, final String suffix) {
        final ExerciseEntity ex = new ExerciseEntity();
        ex.title = "Ex_" + suffix;
        ex.content = "x + 1";
        ex.user = user;
        ex.published = true;
        this.exerciseRepository.persist(ex);
        return ex;
    }

    @Test
    @TestTransaction
    public void testFindPublishedAndSearch() {
        final UserEntity user = this.createUser("srch");

        final ExerciseEntity ex1 = new ExerciseEntity();
        ex1.title = "Quadratic";
        ex1.content = "x^2 + 2x + 1";
        ex1.user = user;
        ex1.published = true;
        this.exerciseRepository.persist(ex1);

        final ExerciseEntity ex2 = new ExerciseEntity();
        ex2.title = "Linear";
        ex2.content = "x + 1";
        ex2.user = user;
        ex2.published = false;
        this.exerciseRepository.persist(ex2);

        final List<ExerciseEntity> published = this.exerciseRepository.findPublished();
        Assertions.assertTrue(published.stream().anyMatch(e -> "Quadratic".equals(e.title)));
        Assertions.assertFalse(published.stream().anyMatch(e -> "Linear".equals(e.title)));

        final List<ExerciseEntity> search = this.exerciseRepository.search("quad");
        Assertions.assertTrue(search.stream().anyMatch(e -> "Quadratic".equals(e.title)));
    }

    @Test
    @TestTransaction
    public void testFindByUserId_returnsUserExercises() {
        final UserEntity user = this.createUser("byuid");

        final ExerciseEntity ex = new ExerciseEntity();
        ex.title = "UserExercise";
        ex.content = "y + 3";
        ex.user = user;
        ex.published = true;
        this.exerciseRepository.persist(ex);

        final List<ExerciseEntity> result = this.exerciseRepository.findByUserId(Objects.requireNonNull(user.id));
        Assertions.assertFalse(result.isEmpty());
        Assertions.assertTrue(result.stream().anyMatch(e -> "UserExercise".equals(e.title)));
    }

    @Test
    @TestTransaction
    public void testFindByDateRange_includesRecentExercise() {
        final UserEntity user = this.createUser("drng");

        final ExerciseEntity ex = new ExerciseEntity();
        ex.title = "DateRangeEx";
        ex.content = "4z";
        ex.user = user;
        ex.published = true;
        this.exerciseRepository.persist(ex);

        final LocalDateTime start = LocalDateTime.now(ZoneId.systemDefault()).minusDays(1);
        final LocalDateTime end = LocalDateTime.now(ZoneId.systemDefault()).plusDays(1);
        final List<ExerciseEntity> result = this.exerciseRepository.findByDateRange(start, end);
        Assertions.assertFalse(result.isEmpty());
        Assertions.assertTrue(result.stream().anyMatch(e -> "DateRangeEx".equals(e.title)));
    }

    @Test
    @TestTransaction
    public void testSearch_blankQueryReturnsAll() {
        final UserEntity user = this.createUser("blnk");

        final ExerciseEntity ex = new ExerciseEntity();
        ex.title = "BlankSearchEx";
        ex.content = "5w";
        ex.user = user;
        ex.published = true;
        this.exerciseRepository.persist(ex);

        final List<ExerciseEntity> result = this.exerciseRepository.search("");
        Assertions.assertFalse(result.isEmpty(), "Blank search should return all exercises");
        Assertions.assertTrue(result.stream().anyMatch(e -> "BlankSearchEx".equals(e.title)),
                "Blank search should include the test exercise");
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testSearch_nullReturnsAll() {
        final UserEntity user = this.createUser("nullsrch");
        this.createExercise(user, "nullsrch");
        final List<ExerciseEntity> result = this.exerciseRepository.search(null);
        Assertions.assertFalse(result.isEmpty());
    }

    @Test
    @TestTransaction
    public void testFindAllOrdered_returnsResults() {
        final UserEntity user = this.createUser("fall");
        this.createExercise(user, "fall");
        Assertions.assertFalse(this.exerciseRepository.findAllOrdered().isEmpty());
    }

    @Test
    @TestTransaction
    public void testFindByPublicId_found() {
        final UserEntity user = this.createUser("fpub");
        final ExerciseEntity ex = this.createExercise(user, "fpub");
        final Optional<ExerciseEntity> found =
                this.exerciseRepository.findByPublicId(Objects.requireNonNull(ex.publicId));
        Assertions.assertTrue(found.isPresent());
        Assertions.assertEquals(ex.publicId, found.get().publicId);
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testFindByPublicId_null() {
        Assertions.assertTrue(this.exerciseRepository.findByPublicId(null).isEmpty());
    }

    @Test
    @TestTransaction
    public void testFindById_found() {
        final UserEntity user = this.createUser("fid");
        final ExerciseEntity ex = this.createExercise(user, "fid");
        final ExerciseEntity found = this.exerciseRepository.findById(Objects.requireNonNull(ex.id));
        Assertions.assertNotNull(found);
        Assertions.assertEquals(ex.id, found.id);
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testFindById_null() {
        Assertions.assertNull(this.exerciseRepository.findById(null));
    }

    @Test
    @TestTransaction
    public void testCountPublished_returnsCount() {
        final UserEntity user = this.createUser("cntpub");
        this.createExercise(user, "cntpub");
        Assertions.assertTrue(this.exerciseRepository.countPublished() >= 1);
    }

    @Test
    @TestTransaction
    public void testDeleteByPublicId_existing() {
        final UserEntity user = this.createUser("delpub");
        final ExerciseEntity ex = this.createExercise(user, "delpub");
        final String publicId = Objects.requireNonNull(ex.publicId);
        Assertions.assertTrue(this.exerciseRepository.deleteByPublicId(publicId));
        Assertions.assertTrue(this.exerciseRepository.findByPublicId(publicId).isEmpty());
    }

    @Test
    @TestTransaction
    public void testDeleteByPublicId_nonExisting() {
        Assertions.assertFalse(this.exerciseRepository.deleteByPublicId("nonexistent"));
    }

    private ExerciseEntity persistExercise(final UserEntity user, final String title, final String content,
            final boolean published, final LocalDateTime created) {
        final ExerciseEntity exercise = new ExerciseEntity();
        exercise.title = title;
        exercise.content = content;
        exercise.user = user;
        exercise.published = published;
        this.exerciseRepository.persist(exercise);
        // created is generated by the database, equal for every row of one transaction: set it to pin the order
        this.exerciseRepository.flush();
        this.entityManager.createNativeQuery("UPDATE exercises SET created = ?1 WHERE id = ?2").setParameter(1, created)
                .setParameter(2, exercise.id).executeUpdate();
        return exercise;
    }

    /** The public IDs {@code findFiltered} returns for the filter, in its order, without a limit that could bite. */
    private List<String> filtered(final ExerciseFilter filter) {
        return this.exerciseRepository.findFiltered(filter, Integer.MAX_VALUE).stream()
                .map(e -> Objects.requireNonNull(e.publicId)).toList();
    }

    private static ExerciseFilter byAuthor(final UserEntity author, @Nullable final String text,
            @Nullable final LocalDate start, @Nullable final LocalDate end, final boolean publishedOnly) {
        return new ExerciseFilter(text, start, end, author.id, publishedOnly);
    }

    @Test
    @TestTransaction
    public void testFindFiltered_eachConditionAloneAndEmptyFilter() {
        final UserEntity author = this.createUser("fltalone");
        final LocalDateTime created = LocalDateTime.of(2001, 5, 5, 12, 0);
        final String own = this.persistExercise(author, "zqxtitle", "x", false, created).publicId;
        final String other =
                this.persistExercise(this.createUser("fltalone2"), "other", "zqxcontent", true, created).publicId;

        Assertions.assertTrue(
                this.filtered(new ExerciseFilter(null, null, null, null, false)).containsAll(List.of(own, other)));
        Assertions.assertEquals(List.of(own), this.filtered(new ExerciseFilter("ZQXTITLE", null, null, null, false)),
                "title");
        Assertions.assertEquals(List.of(other),
                this.filtered(new ExerciseFilter("zqxcontent", null, null, null, false)), "content");
        Assertions.assertEquals(List.of(own), this.filtered(byAuthor(author, null, null, null, false)));
        final List<String> published = this.filtered(new ExerciseFilter(null, null, null, null, true));
        Assertions.assertTrue(published.contains(other));
        Assertions.assertFalse(published.contains(own));
    }

    @Test
    @TestTransaction
    public void testFindFiltered_textIsLiteral() {
        final UserEntity author = this.createUser("fltlit");
        final LocalDateTime created = LocalDateTime.of(2001, 5, 5, 12, 0);
        final String percent = this.persistExercise(author, "100%", "x", true, created).publicId;
        this.persistExercise(author, "1000", "x", true, created);
        final String underscore = this.persistExercise(author, "a", "x_1", true, created).publicId;
        this.persistExercise(author, "b", "xy1", true, created);

        Assertions.assertEquals(List.of(percent), this.filtered(byAuthor(author, "100%", null, null, false)));
        Assertions.assertEquals(List.of(underscore), this.filtered(byAuthor(author, "x_1", null, null, false)));
    }

    @Test
    @TestTransaction
    public void testFindFiltered_datesIncludeWholeDaysAndWorkAlone() {
        final UserEntity author = this.createUser("fltdate");
        final LocalDate day = LocalDate.of(2001, 3, 10);
        final String before =
                this.persistExercise(author, "before", "x", true, day.atStartOfDay().minusSeconds(1)).publicId;
        final String first = this.persistExercise(author, "first", "x", true, day.atStartOfDay()).publicId;
        final String last = this.persistExercise(author, "last", "x", true, day.atTime(23, 59, 59)).publicId;
        final String after = this.persistExercise(author, "after", "x", true, day.plusDays(1).atStartOfDay()).publicId;

        Assertions.assertEquals(List.of(after, last, first), this.filtered(byAuthor(author, null, day, null, false)),
                "start only");
        Assertions.assertEquals(List.of(last, first, before), this.filtered(byAuthor(author, null, null, day, false)),
                "end only, that day included");
    }

    @Test
    @TestTransaction
    public void testFindFiltered_conditionsApplyTogether() {
        final UserEntity author = this.createUser("fltcomb");
        final LocalDate day = LocalDate.of(2001, 3, 10);
        final LocalDateTime noon = day.atTime(12, 0);
        final String match = this.persistExercise(author, "needle", "x", true, noon).publicId;
        this.persistExercise(author, "hay", "x", true, noon);
        this.persistExercise(author, "needle", "x", false, noon);
        this.persistExercise(author, "needle", "x", true, noon.minusDays(1));
        this.persistExercise(author, "needle", "x", true, noon.plusDays(1));
        this.persistExercise(this.createUser("fltcomb2"), "needle", "x", true, noon);

        Assertions.assertEquals(List.of(match), this.filtered(byAuthor(author, "needle", day, day, true)));
    }

    @Test
    @TestTransaction
    public void testFindFiltered_orderLimitAndFetchedRelations() {
        final UserEntity author = this.createUser("fltorder");
        final LocalDateTime now = LocalDateTime.of(2001, 3, 10, 12, 0);
        final String tieLower = this.persistExercise(author, "tie lower", "x", true, now).publicId;
        final String tieHigher = this.persistExercise(author, "tie higher", "x", true, now).publicId;
        final String oldest = this.persistExercise(author, "old", "x", true, now.minusDays(1)).publicId;
        final ExerciseFilter filter = byAuthor(author, null, null, null, false);

        Assertions.assertEquals(List.of(tieHigher, tieLower, oldest), this.filtered(filter), "newest, then higher id");
        this.entityManager.clear();
        final List<ExerciseEntity> limited = this.exerciseRepository.findFiltered(filter, 2);
        Assertions.assertEquals(List.of(tieHigher, tieLower), limited.stream().map(e -> e.publicId).toList());
        Assertions.assertTrue(Hibernate.isInitialized(limited.getFirst().user));
    }
}
