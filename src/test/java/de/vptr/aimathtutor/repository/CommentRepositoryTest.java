package de.vptr.aimathtutor.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import jakarta.inject.Inject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.entity.CommentEntity;
import de.vptr.aimathtutor.util.UlidUtil;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class CommentRepositoryTest {

    @Inject
    CommentRepository commentRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    ExerciseRepository exerciseRepository;

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("findByExerciseIdWithRelations should load relations")
    @TestTransaction
    void testFindByExerciseIdWithRelations_loadsRelations() {
        final var user = this.userRepository.findByUsername("student1");
        final var exercise = this.exerciseRepository.findAllOrdered().get(0);

        final var comment = new CommentEntity();
        comment.content = "Test content";
        comment.user = user;
        comment.exercise = exercise;
        comment.publicId = UlidUtil.generate();
        this.commentRepository.persist(comment);
        this.commentRepository.flush();

        final var found = this.commentRepository.findByExerciseIdWithRelations(exercise.id, 0, 100).stream()
                .filter(c -> comment.publicId.equals(c.publicId)).findFirst();
        assertTrue(found.isPresent());
        assertNotNull(found.get().user);
        assertNotNull(found.get().exercise);
        assertEquals("student1", found.get().user.username);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("countByUserInLastSeconds should count correctly")
    @TestTransaction
    void testCountByUserInLastSeconds() {
        final var user = this.userRepository.findByUsername("student1");
        final var exercise = this.exerciseRepository.findAllOrdered().get(0);

        final long preCount = this.commentRepository.countByUserInLastSeconds(user.id, 60);

        final var comment = new CommentEntity();
        comment.content = "Timed content";
        comment.user = user;
        comment.exercise = exercise;
        this.commentRepository.persist(comment);
        this.commentRepository.flush();

        final long postCount = this.commentRepository.countByUserInLastSeconds(user.id, 60);
        assertEquals(preCount + 1, postCount);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("countByUserInLastDays should count correctly")
    @TestTransaction
    void testCountByUserInLastDays() {
        final var user = this.userRepository.findByUsername("student1");
        final var exercise = this.exerciseRepository.findAllOrdered().get(0);

        final long preCount = this.commentRepository.countByUserInLastDays(user.id, 1);

        final var comment = new CommentEntity();
        comment.content = "Daily content";
        comment.user = user;
        comment.exercise = exercise;
        this.commentRepository.persist(comment);
        this.commentRepository.flush();

        final long postCount = this.commentRepository.countByUserInLastDays(user.id, 1);
        assertEquals(preCount + 1, postCount);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("findTopLevelByExercise should filter replies and status")
    @TestTransaction
    void testFindTopLevelByExercise() {
        final var exercise = this.exerciseRepository.findAllOrdered().get(0);

        final var parent = new CommentEntity();
        parent.content = "Parent";
        parent.exercise = exercise;
        parent.status = CommentStatus.VISIBLE;
        this.commentRepository.persist(parent);

        final var reply = new CommentEntity();
        reply.content = "Reply";
        reply.exercise = exercise;
        reply.parentComment = parent;
        reply.status = CommentStatus.VISIBLE;
        this.commentRepository.persist(reply);

        final var hidden = new CommentEntity();
        hidden.content = "Hidden";
        hidden.exercise = exercise;
        hidden.status = CommentStatus.HIDDEN;
        this.commentRepository.persist(hidden);

        this.commentRepository.flush();

        final var topLevel = this.commentRepository.findTopLevelByExercise(exercise.id, 0, 10);
        assertTrue(topLevel.stream().anyMatch(c -> "Parent".equals(c.content)));
        assertFalse(topLevel.stream().anyMatch(c -> "Reply".equals(c.content)));
        assertFalse(topLevel.stream().anyMatch(c -> "Hidden".equals(c.content)));
    }

    @Test
    @DisplayName("deleteByPublicId should remove the comment")
    @TestTransaction
    void testDeleteByPublicId() {
        final var exercise = this.exerciseRepository.findAllOrdered().get(0);
        final var comment = new CommentEntity();
        comment.content = "To be deleted";
        comment.exercise = exercise;
        comment.publicId = UlidUtil.generate();
        this.commentRepository.persist(comment);
        this.commentRepository.flush();

        assertTrue(this.commentRepository.findByPublicId(comment.publicId).isPresent());
        assertTrue(this.commentRepository.deleteByPublicId(comment.publicId));
        assertFalse(this.commentRepository.findByPublicId(comment.publicId).isPresent());
    }

    @Test
    @DisplayName("Null and not-found handling for repository methods")
    @TestTransaction
    void testNullAndNotFoundHandling() {
        assertFalse(this.commentRepository.deleteByPublicId("non-existent-public-id"));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Null guard paths for optional and relation-loading methods")
    void testNullGuardPaths() {
        assertTrue(this.commentRepository.findByPublicId(null).isEmpty());
        assertTrue(this.commentRepository.findByExerciseIdWithRelations(null, 0, 10).isEmpty());
        assertTrue(this.commentRepository.findByUserIdWithRelations(null).isEmpty());
        assertTrue(this.commentRepository.findRepliesWithRelations(null).isEmpty());
        assertTrue(this.commentRepository.findRepliesWithRelations(List.of()).isEmpty());
        assertTrue(this.commentRepository.findNewestRepliesWithRelations(null, 1).isEmpty());
        assertTrue(this.commentRepository.findNewestRepliesWithRelations(List.of(), 1).isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> this.commentRepository.findNewestRepliesWithRelations(List.of(1L), 0));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("persist(null) returns null and deleteByPublicId covers both found and not-found paths")
    @TestTransaction
    void testPersistNullAndDeleteByPublicId() {
        assertNull(this.commentRepository.persist(null));

        final var exercise = this.exerciseRepository.findAllOrdered().get(0);
        final var comment = new CommentEntity();
        comment.content = "delete test";
        comment.exercise = exercise;
        comment.publicId = UlidUtil.generate();
        this.commentRepository.persist(comment);
        this.commentRepository.flush();

        assertFalse(this.commentRepository.deleteByPublicId(UlidUtil.generate()));
        assertTrue(this.commentRepository.deleteByPublicId(comment.publicId));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("countByUserInLastSeconds and countByUserInLastDays throw on non-positive values")
    void testCountByUserInLastSeconds_invalidArgs() {
        final var user = this.userRepository.findByUsername("student1");
        assertThrows(IllegalArgumentException.class, () -> this.commentRepository.countByUserInLastSeconds(user.id, 0));
        assertThrows(IllegalArgumentException.class, () -> this.commentRepository.countByUserInLastDays(user.id, 0));
    }
}
