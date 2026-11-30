package de.vptr.aimathtutor.repository;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.entity.CommentEntity;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.entity.UserEntity;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Integration tests for {@link CommentRepository}.
 */
@QuarkusTest
public class CommentRepositoryIT extends AbstractRepositoryIT {

    @Inject
    CommentRepository commentRepository;

    @Inject
    EntityManager entityManager;

    @Test
    @TestTransaction
    public void testFindByExerciseIdWithRelations_eagerFetch() {
        final UserEntity user = this.createUser("eager", "cmtuser_");
        final ExerciseEntity ex = this.createExercise(user, "EagerExercise", "x + 1");

        final CommentEntity comment = new CommentEntity();
        comment.content = "Nice!";
        comment.exercise = ex;
        comment.user = user;
        this.commentRepository.persist(comment);

        final List<CommentEntity> comments =
                this.commentRepository.findByExerciseIdWithRelations(Objects.requireNonNull(ex.id), 0, 10);
        Assertions.assertFalse(comments.isEmpty());
        final CommentEntity loaded = comments.get(0);
        Assertions.assertNotNull(loaded.user);
        Assertions.assertNotNull(loaded.exercise);
        Assertions.assertEquals("cmtuser_eager", loaded.user.username);
        Assertions.assertEquals("EagerExercise", loaded.exercise.title);
    }

    @Test
    @TestTransaction
    public void testFindByStatus_returnsOnlyVisible() {
        final UserEntity user = this.createUser("status", "cmtuser_");
        final ExerciseEntity ex = this.createExercise(user, "StatusExercise", "x + 1");

        final CommentEntity visible = new CommentEntity();
        visible.content = "Visible comment";
        visible.exercise = ex;
        visible.user = user;
        visible.status = CommentStatus.VISIBLE;
        this.commentRepository.persist(visible);

        final CommentEntity hidden = new CommentEntity();
        hidden.content = "Hidden comment";
        hidden.exercise = ex;
        hidden.user = user;
        hidden.status = CommentStatus.HIDDEN;
        this.commentRepository.persist(hidden);

        final List<CommentEntity> result = this.commentRepository.findByStatus(CommentStatus.VISIBLE);
        Assertions.assertTrue(result.stream().allMatch(c -> CommentStatus.VISIBLE.equals(c.status)),
                "All returned comments should be VISIBLE");
        Assertions.assertTrue(result.stream().anyMatch(c -> "Visible comment".equals(c.content)));
        Assertions.assertFalse(result.stream().anyMatch(c -> "Hidden comment".equals(c.content)));
    }

    @Test
    @TestTransaction
    public void testFindFlaggedComments_returnsAboveThreshold() {
        final UserEntity user = this.createUser("flag", "cmtuser_");
        final ExerciseEntity ex = this.createExercise(user, "FlagExercise", "x + 1");

        final CommentEntity flagged = new CommentEntity();
        flagged.content = "Flagged comment";
        flagged.exercise = ex;
        flagged.user = user;
        flagged.flagsCount = 3;
        this.commentRepository.persist(flagged);

        final CommentEntity clean = new CommentEntity();
        clean.content = "Clean comment";
        clean.exercise = ex;
        clean.user = user;
        clean.flagsCount = 0;
        this.commentRepository.persist(clean);

        final List<CommentEntity> result = this.commentRepository.findFlaggedComments(2);
        Assertions.assertTrue(result.stream().anyMatch(c -> "Flagged comment".equals(c.content)),
                "Flagged comment with 3 flags should appear when threshold is 2");
        Assertions.assertFalse(result.stream().anyMatch(c -> "Clean comment".equals(c.content)),
                "Clean comment should not appear");
    }

    @Test
    @TestTransaction
    public void testSearch_returnsMatchingComments() {
        final UserEntity user = this.createUser("srch", "cmtuser_");
        final ExerciseEntity ex = this.createExercise(user, "SearchExercise", "x + 1");

        final CommentEntity comment = new CommentEntity();
        comment.content = "UniqueSearchableContent_XYZ";
        comment.exercise = ex;
        comment.user = user;
        this.commentRepository.persist(comment);

        final List<CommentEntity> result = this.commentRepository.search("UniqueSearchableContent_XYZ");
        Assertions.assertFalse(result.isEmpty(), "Search should find the comment by content");
        Assertions.assertTrue(result.stream().anyMatch(c -> "UniqueSearchableContent_XYZ".equals(c.content)));
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testFindByPublicId_nullReturnsEmpty() {
        Assertions.assertTrue(this.commentRepository.findByPublicId(null).isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testFindByExerciseIdWithRelations_nullReturnsEmpty() {
        Assertions.assertTrue(this.commentRepository.findByExerciseIdWithRelations(null, 0, 10).isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testFindByUserIdWithRelations_nullReturnsEmpty() {
        Assertions.assertTrue(this.commentRepository.findByUserIdWithRelations(null).isEmpty());
    }

    @Test
    @TestTransaction
    public void testFindRepliesWithRelations_nullReturnsEmpty() {
        Assertions.assertTrue(this.commentRepository.findRepliesWithRelations(null).isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testPersist_nullReturnsNull() {
        Assertions.assertNull(this.commentRepository.persist(null));
    }

    @Test
    @TestTransaction
    public void testDeleteById_notFoundReturnsFalse() {
        Assertions.assertFalse(this.commentRepository.deleteById(-999L));
    }

    @Test
    @TestTransaction
    public void testDeleteByPublicId_notFoundReturnsFalse() {
        Assertions.assertFalse(this.commentRepository.deleteByPublicId("00000000000000000000000000"));
    }

    private CommentEntity createComment(final String suffix) {
        final UserEntity user = this.createUser(suffix, "cruser_");
        final ExerciseEntity ex = this.createExercise(user, "Ex_" + suffix, "x+1");
        final CommentEntity c = new CommentEntity();
        c.content = "Content_" + suffix;
        c.exercise = ex;
        c.user = user;
        this.commentRepository.persist(c);
        return c;
    }

    @Test
    @TestTransaction
    public void testFindAllOrderedWithRelations_returnsComments() {
        this.createComment("fallwr");
        Assertions.assertFalse(this.commentRepository.findAllOrderedWithRelations(0, 10).isEmpty());
    }

    @Test
    @TestTransaction
    public void testFindByPublicId_found() {
        final CommentEntity c = this.createComment("fpub");
        final var found = this.commentRepository.findByPublicId(Objects.requireNonNull(c.publicId));
        Assertions.assertTrue(found.isPresent());
        Assertions.assertEquals(c.publicId, found.get().publicId);
    }

    @Test
    @TestTransaction
    public void testFindById_found() {
        final CommentEntity c = this.createComment("fid");
        final CommentEntity found = this.commentRepository.findById(Objects.requireNonNull(c.id));
        Assertions.assertNotNull(found);
        Assertions.assertEquals(c.content, found.content);
    }

    @Test
    @TestTransaction
    public void testFindByUserIdWithRelations_found() {
        final CommentEntity c = this.createComment("fuidwr");
        final Long userId = Objects.requireNonNull(Objects.requireNonNull(c.user).id);
        final List<CommentEntity> result = this.commentRepository.findByUserIdWithRelations(userId);
        Assertions.assertFalse(result.isEmpty());
    }

    @Test
    @TestTransaction
    public void testDeleteById_existingComment() {
        final CommentEntity c = this.createComment("delid");
        final Long id = Objects.requireNonNull(c.id);
        Assertions.assertTrue(this.commentRepository.deleteById(id));
        Assertions.assertNull(this.commentRepository.findById(id));
    }

    @Test
    @TestTransaction
    public void testDeleteByPublicId_existingComment() {
        final CommentEntity c = this.createComment("delpub");
        final String publicId = Objects.requireNonNull(c.publicId);
        Assertions.assertTrue(this.commentRepository.deleteByPublicId(publicId));
        Assertions.assertTrue(this.commentRepository.findByPublicId(publicId).isEmpty());
    }

    private CommentEntity persistComment(final ExerciseEntity exercise, final UserEntity author,
            @Nullable final CommentEntity parent, final String content, final CommentStatus status,
            final LocalDateTime created) {
        final CommentEntity comment = new CommentEntity();
        comment.content = content;
        comment.exercise = exercise;
        comment.user = author;
        comment.parentComment = parent;
        comment.status = status;
        this.commentRepository.persist(comment);
        // created is generated by the database, equal for every row of one transaction: set it to pin the order
        this.commentRepository.flush();
        this.setCreated(comment.id, created);
        return comment;
    }

    private void setCreated(@Nullable final Long commentId, final LocalDateTime created) {
        this.entityManager.createNativeQuery("UPDATE comments SET created = ?1 WHERE id = ?2").setParameter(1, created)
                .setParameter(2, commentId).executeUpdate();
    }

    @Test
    @TestTransaction
    public void testFindRepliesWithRelations_returnsVisibleRepliesOfAllParentsOldestFirst() {
        final CommentEntity parent = this.createComment("rplywrpar");
        final CommentEntity otherParent = this.createComment("rplywrother");
        final LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        final ExerciseEntity exercise = Objects.requireNonNull(parent.exercise);
        final UserEntity author = Objects.requireNonNull(parent.user);
        final CommentEntity newer =
                this.persistComment(exercise, author, parent, "newer", CommentStatus.VISIBLE, now.minusMinutes(1));
        final CommentEntity older =
                this.persistComment(exercise, author, parent, "older", CommentStatus.VISIBLE, now.minusMinutes(5));
        this.persistComment(exercise, author, parent, "hidden", CommentStatus.HIDDEN, now.minusMinutes(3));
        final CommentEntity otherReply = this.persistComment(Objects.requireNonNull(otherParent.exercise),
                Objects.requireNonNull(otherParent.user), otherParent, "other", CommentStatus.VISIBLE, now);

        final List<CommentEntity> replies = this.commentRepository.findRepliesWithRelations(
                List.of(Objects.requireNonNull(parent.id), Objects.requireNonNull(otherParent.id)));
        Assertions.assertEquals(List.of(older.publicId, newer.publicId, otherReply.publicId),
                replies.stream().map(r -> r.publicId).toList(),
                "visible replies of both parents, oldest first, hidden one excluded");

        final List<CommentEntity> onlyOther =
                this.commentRepository.findRepliesWithRelations(List.of(Objects.requireNonNull(otherParent.id)));
        Assertions.assertEquals(List.of(otherReply.publicId), onlyOther.stream().map(r -> r.publicId).toList());
    }

    @Test
    @TestTransaction
    public void testFindNewestRepliesWithRelations_cutsEachParentToItsNewestVisible() {
        final CommentEntity parent = this.createComment("newrplpar");
        final CommentEntity otherParent = this.createComment("newrplother");
        final LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        final ExerciseEntity exercise = Objects.requireNonNull(parent.exercise);
        final UserEntity author = Objects.requireNonNull(parent.user);
        this.persistComment(exercise, author, parent, "oldest", CommentStatus.VISIBLE, now.minusMinutes(9));
        final CommentEntity middle =
                this.persistComment(exercise, author, parent, "middle", CommentStatus.VISIBLE, now.minusMinutes(5));
        final CommentEntity newest =
                this.persistComment(exercise, author, parent, "newest", CommentStatus.VISIBLE, now.minusMinutes(2));
        this.persistComment(exercise, author, parent, "hidden", CommentStatus.HIDDEN, now.minusMinutes(1));
        final CommentEntity otherReply = this.persistComment(Objects.requireNonNull(otherParent.exercise),
                Objects.requireNonNull(otherParent.user), otherParent, "other", CommentStatus.VISIBLE, now);

        final List<CommentEntity> replies = this.commentRepository.findNewestRepliesWithRelations(
                List.of(Objects.requireNonNull(parent.id), Objects.requireNonNull(otherParent.id)), 2);

        Assertions.assertEquals(List.of(middle.publicId, newest.publicId, otherReply.publicId),
                replies.stream().map(r -> r.publicId).toList(),
                "the two newest visible replies of the first parent and the only one of the second, oldest first");
    }

    @Test
    @TestTransaction
    public void testFindTopLevelByExercise_excludesRepliesHiddenAndDeletedWithoutVisibleReply() {
        final UserEntity author = this.createUser("toplvlvis", "cmtuser_");
        final ExerciseEntity exercise = this.createExercise(author, "TopLevelExercise", "x + 1");
        final LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        final CommentEntity visible =
                this.persistComment(exercise, author, null, "visible", CommentStatus.VISIBLE, now);
        this.persistComment(exercise, author, null, "hidden top", CommentStatus.HIDDEN, now);
        this.persistComment(exercise, author, visible, "a reply", CommentStatus.VISIBLE, now);
        this.persistComment(exercise, author, null, "deleted alone", CommentStatus.DELETED, now);
        final CommentEntity deletedHiddenReply =
                this.persistComment(exercise, author, null, "deleted, hidden reply", CommentStatus.DELETED, now);
        this.persistComment(exercise, author, deletedHiddenReply, "hidden reply", CommentStatus.HIDDEN, now);
        final CommentEntity deletedDeletedReply =
                this.persistComment(exercise, author, null, "deleted, deleted reply", CommentStatus.DELETED, now);
        this.persistComment(exercise, author, deletedDeletedReply, "deleted reply", CommentStatus.DELETED, now);
        final CommentEntity hiddenWithReply =
                this.persistComment(exercise, author, null, "hidden with reply", CommentStatus.HIDDEN, now);
        this.persistComment(exercise, author, hiddenWithReply, "visible reply", CommentStatus.VISIBLE, now);
        final CommentEntity deletedWithReplies = this.persistComment(exercise, author, null, "deleted with replies",
                CommentStatus.DELETED, now.minusMinutes(1));
        this.persistComment(exercise, author, deletedWithReplies, "visible reply 1", CommentStatus.VISIBLE, now);
        this.persistComment(exercise, author, deletedWithReplies, "visible reply 2", CommentStatus.VISIBLE, now);
        final Long exId = Objects.requireNonNull(exercise.id);

        final List<CommentEntity> result = this.commentRepository.findTopLevelByExercise(exId, 0, 10);
        Assertions.assertEquals(List.of(visible.publicId, deletedWithReplies.publicId),
                result.stream().map(r -> r.publicId).toList(),
                "only the visible top-level comment and the deleted one with visible replies, each once; "
                        + "no replies, hidden heads or deleted heads without a visible reply");
    }

    @Test
    @TestTransaction
    public void testFindTopLevelByExercise_equalCreatedPagesByIdDescending() {
        final UserEntity author = this.createUser("tiepage", "cmtuser_");
        final ExerciseEntity exercise = this.createExercise(author, "TiePageExercise", "x + 1");
        final LocalDateTime same = LocalDateTime.now(ZoneId.systemDefault()).minusMinutes(1);
        final List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            ids.add(this.persistComment(exercise, author, null, "tie " + i, CommentStatus.VISIBLE,
                    same.minusHours(1)).id);
        }
        // Give the rows their shared time in the order 2nd, 4th, 1st, 3rd, so that their order in the table and in
        // the index is neither ascending nor descending by id: without the tie-breaker no scan returns them by id
        for (final int i : new int[] { 1, 3, 0, 2 }) {
            this.setCreated(ids.get(i), same);
        }
        final Long exId = Objects.requireNonNull(exercise.id);

        final List<Long> paged = new ArrayList<>();
        for (int page = 0; page < 4; page++) {
            final List<CommentEntity> result = this.commentRepository.findTopLevelByExercise(exId, page, 1);
            Assertions.assertEquals(1, result.size());
            paged.add(result.get(0).id);
        }
        Assertions.assertEquals(ids.reversed(), paged, "equal created: one comment per page, highest id first");
    }

    @Test
    @TestTransaction
    public void testCountByUserInLastDays_returnsCount() {
        final CommentEntity c = this.createComment("cntinterval");
        final Long userId = Objects.requireNonNull(Objects.requireNonNull(c.user).id);
        final long count = this.commentRepository.countByUserInLastDays(userId, 1);
        Assertions.assertTrue(count >= 1, "expected at least one comment for the created user");
    }

    @Test
    @TestTransaction
    public void testCountByUserInLastSeconds_returnsCount() {
        final CommentEntity c = this.createComment("cntsec");
        final Long userId = Objects.requireNonNull(Objects.requireNonNull(c.user).id);
        final long count = this.commentRepository.countByUserInLastSeconds(userId, 60);
        Assertions.assertTrue(count >= 1, "expected at least one comment for the created user in the last 60 seconds");
    }

    @Test
    public void testCountByUserInLastSeconds_throwsOnInvalidWindow() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> this.commentRepository.countByUserInLastSeconds(1L, 0));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> this.commentRepository.countByUserInLastSeconds(1L, -1));
    }

    @Test
    public void testCountByUserInLastDays_throwsOnInvalidWindow() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> this.commentRepository.countByUserInLastDays(1L, 0));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> this.commentRepository.countByUserInLastDays(1L, -1));
    }

    @Test
    @TestTransaction
    public void testFindByDateRange_returnsComments() {
        this.createComment("daterange");
        final LocalDateTime start = LocalDateTime.now(ZoneId.systemDefault()).minusDays(1);
        final LocalDateTime end = LocalDateTime.now(ZoneId.systemDefault()).plusDays(1);
        final List<CommentEntity> result = this.commentRepository.findByDateRange(start, end);
        Assertions.assertFalse(result.isEmpty());
    }

    @Test
    @TestTransaction
    public void testPersist_validComment() {
        final UserEntity user = this.createUser("perval", "cruser_");
        final ExerciseEntity ex = this.createExercise(user, "PersistEx", "y+2");
        final CommentEntity c = new CommentEntity();
        c.content = "Persisted comment";
        c.exercise = ex;
        c.user = user;
        final CommentEntity result = this.commentRepository.persist(c);
        Assertions.assertNotNull(result);
        Assertions.assertNotNull(result.id);
        Assertions.assertNotNull(result.publicId);
    }
}
