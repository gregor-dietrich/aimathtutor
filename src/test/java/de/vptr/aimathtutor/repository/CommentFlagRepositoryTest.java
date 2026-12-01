package de.vptr.aimathtutor.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.validation.ValidationException;
import jakarta.ws.rs.WebApplicationException;

import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.entity.CommentEntity;
import de.vptr.aimathtutor.entity.CommentFlagEntity;
import de.vptr.aimathtutor.util.UlidUtil;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;

@QuarkusTest
class CommentFlagRepositoryTest {

    @InjectSpy
    CommentFlagRepository commentFlagRepository;

    @Inject
    CommentRepository commentRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    ExerciseRepository exerciseRepository;

    @Inject
    EntityManager em;

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Null and not-found handling for repository methods")
    @TestTransaction
    void testNullAndNotFoundHandling() {
        assertFalse(this.commentFlagRepository.hasUserFlaggedComment(null, 1L));
        assertFalse(this.commentFlagRepository.hasUserFlaggedComment(1L, null));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("createFlag should throw when comment or flagger is null")
    @TestTransaction
    void testCreateFlag_nullArgs_throws() {
        final var user = this.userRepository.findByUsername("student1");
        assertThrows(WebApplicationException.class, () -> this.commentFlagRepository.createFlag(null, user));
        assertThrows(WebApplicationException.class,
                () -> this.commentFlagRepository.createFlag(new CommentEntity(), null));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("createFlag should create a flag")
    @TestTransaction
    void testCreateFlag_success() {
        final var exercise = this.exerciseRepository.findAllOrdered().get(0);
        final var student1 = this.userRepository.findByUsername("student1");
        final var student2 = this.userRepository.findByUsername("student2");

        final var comment = new CommentEntity();
        comment.content = "Flaggable comment";
        comment.exercise = exercise;
        comment.user = student1;
        comment.publicId = UlidUtil.generate();
        this.commentRepository.persist(comment);
        this.commentRepository.flush();

        assertFalse(this.commentFlagRepository.hasUserFlaggedComment(comment.id, student2.id));

        final CommentFlagEntity flag = this.commentFlagRepository.createFlag(comment, student2);
        assertNotNull(flag);
        assertNotNull(flag.publicId);

        assertTrue(this.commentFlagRepository.hasUserFlaggedComment(comment.id, student2.id));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("createFlag should throw when user already flagged the comment")
    @TestTransaction
    void testCreateFlag_alreadyFlagged_throws() {
        final var exercise = this.exerciseRepository.findAllOrdered().get(0);
        final var student1 = this.userRepository.findByUsername("student1");
        final var student2 = this.userRepository.findByUsername("student2");

        final var comment = new CommentEntity();
        comment.content = "Double flag target";
        comment.exercise = exercise;
        comment.user = student1;
        comment.publicId = UlidUtil.generate();
        this.commentRepository.persist(comment);
        this.commentRepository.flush();

        this.commentFlagRepository.createFlag(comment, student2);

        assertThrows(ValidationException.class, () -> this.commentFlagRepository.createFlag(comment, student2));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("createFlag maps the unique constraint on persist to a ValidationException with the cause kept")
    @TestTransaction
    void testCreateFlag_constraintViolation_mapped() {
        final var exercise = this.exerciseRepository.findAllOrdered().get(0);
        final var student1 = this.userRepository.findByUsername("student1");
        final var student2 = this.userRepository.findByUsername("student2");
        final var comment = new CommentEntity();
        comment.content = "Race flag target";
        comment.exercise = exercise;
        comment.user = student1;
        comment.publicId = UlidUtil.generate();
        this.commentRepository.persist(comment);
        this.commentRepository.flush();
        this.commentFlagRepository.createFlag(comment, student2);
        // The pre-check loses the race: it sees no flag although the row exists
        doReturn(false).when(this.commentFlagRepository).hasUserFlaggedComment(comment.id, student2.id);

        final var ex =
                assertThrows(ValidationException.class, () -> this.commentFlagRepository.createFlag(comment, student2));

        assertEquals("You have already flagged this comment", ex.getMessage());
        assertEquals(ConstraintKind.UNIQUE,
                assertInstanceOf(ConstraintViolationException.class, ex.getCause()).getKind());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("createFlag lets a foreign-key failure through instead of reporting it as a duplicate")
    @TestTransaction
    void testCreateFlag_foreignKeyViolation_notMapped() {
        final var exercise = this.exerciseRepository.findAllOrdered().get(0);
        final var student1 = this.userRepository.findByUsername("student1");
        final var student2 = this.userRepository.findByUsername("student2");
        final var comment = new CommentEntity();
        comment.content = "Vanishing flag target";
        comment.exercise = exercise;
        comment.user = student1;
        comment.publicId = UlidUtil.generate();
        this.commentRepository.persist(comment);
        this.commentRepository.flush();
        // As when another transaction deletes the comment before the insert; the session still holds it
        this.em.createNativeQuery("DELETE FROM comments WHERE id = :id").setParameter("id", comment.id).executeUpdate();

        final var ex = assertThrows(ConstraintViolationException.class,
                () -> this.commentFlagRepository.createFlag(comment, student2));

        assertEquals(ConstraintKind.FOREIGN_KEY, ex.getKind());
    }
}
