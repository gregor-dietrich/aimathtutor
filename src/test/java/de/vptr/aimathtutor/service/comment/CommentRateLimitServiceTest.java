package de.vptr.aimathtutor.service.comment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.validation.ValidationException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.entity.CommentEntity;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.repository.CommentRepository;
import de.vptr.aimathtutor.repository.ExerciseRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.util.TestLogCapture;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;

@QuarkusTest
class CommentRateLimitServiceTest {

    @Inject
    CommentRateLimitService rateLimitService;

    @InjectSpy
    CommentRepository commentRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    ExerciseRepository exerciseRepository;

    @Inject
    EntityManager em;

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should reject null user ID")
    void shouldRejectNullUserId() {
        final var ex = assertThrows(IllegalArgumentException.class, () -> this.rateLimitService.checkRateLimit(null));
        assertEquals("User ID is required", ex.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should pass when user has no recent comments")
    @TestTransaction
    void shouldPassWhenNoRecentComments() {
        final UserEntity user = this.userRepository.findById(1L);
        assertFalse(this.rateLimitService.checkRateLimit(user.id));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should reject when user posted within 5 seconds")
    @TestTransaction
    void shouldRejectWhenPostedWithinFiveSeconds() {
        final UserEntity user = this.userRepository.findById(1L);
        final ExerciseEntity exercise = this.exerciseRepository.findById(1L);

        final var comment = new CommentEntity();
        comment.content = "Test comment";
        comment.exercise = exercise;
        comment.user = user;
        comment.status = CommentStatus.VISIBLE;
        this.commentRepository.persist(comment);
        this.em.flush();

        final var ex = assertThrows(ValidationException.class, () -> this.rateLimitService.checkRateLimit(user.id));
        assertEquals("Please wait before posting another comment", ex.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should reject when user reached daily limit")
    @TestTransaction
    void shouldRejectWhenReachedDailyLimit() {
        final UserEntity user = this.userRepository.findById(1L);

        this.seedBackdatedComments(user, 200);

        final var ex = assertThrows(ValidationException.class, () -> this.rateLimitService.checkRateLimit(user.id));
        assertEquals("Daily comment limit exceeded", ex.getMessage());

        final Runnable refused =
                () -> assertThrows(ValidationException.class, () -> this.rateLimitService.checkRateLimit(user.id));
        assertEquals(0, TestLogCapture.warnings(CommentRateLimitService.class, refused).size());
        assertEquals(1, TestLogCapture.debug(CommentRateLimitService.class, refused).size());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should report that the admitted comment reaches the daily limit")
    @TestTransaction
    void shouldReportWhenAdmittedCommentReachesDailyLimit() {
        final UserEntity user = this.userRepository.findById(1L);
        this.seedBackdatedComments(user, 199);

        final var warnings = TestLogCapture.warnings(CommentRateLimitService.class,
                () -> assertTrue(this.rateLimitService.checkRateLimit(user.id)));

        // The warning belongs after the persist, in CommentService
        assertEquals(0, warnings.size());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should take the author's lock before counting")
    @TestTransaction
    void shouldLockBeforeCounting() {
        final UserEntity user = this.userRepository.findById(1L);

        this.rateLimitService.checkRateLimit(user.id);

        final var order = inOrder(this.commentRepository);
        order.verify(this.commentRepository).lockCommentsOf(user.id);
        order.verify(this.commentRepository).countByUserInLastSeconds(eq(user.id), anyInt());
        order.verify(this.commentRepository).countByUserInLastDays(eq(user.id), anyInt());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should report nothing when the admitted comment stays below the daily limit")
    @TestTransaction
    void shouldReportNothingBelowDailyLimit() {
        final UserEntity user = this.userRepository.findById(1L);
        this.seedBackdatedComments(user, 198);

        assertFalse(this.rateLimitService.checkRateLimit(user.id));
    }

    /** Persists {@code count} comments by {@code user} on exercise 1, backdated so the 5-second window is clear. */
    @SuppressWarnings("NullAway")
    private void seedBackdatedComments(final UserEntity user, final int count) {
        assertEquals(0L,
                this.em.createQuery("SELECT COUNT(c) FROM CommentEntity c WHERE c.user.id = :id", Long.class)
                        .setParameter("id", user.id).getSingleResult(),
                "The exact-count tests need a user without comments: the backdating UPDATE moves every comment of the"
                        + " user into the window");
        final ExerciseEntity exercise = this.exerciseRepository.findById(1L);
        for (int i = 0; i < count; i++) {
            final var comment = new CommentEntity();
            comment.content = "Bulk comment " + i;
            comment.exercise = exercise;
            comment.user = user;
            comment.status = CommentStatus.VISIBLE;
            this.commentRepository.persist(comment);
        }
        this.em.flush();

        this.em.createNativeQuery(
                "UPDATE comments SET created = CURRENT_TIMESTAMP - interval '10 seconds' WHERE user_id = ?1")
                .setParameter(1, user.id).executeUpdate();
        this.em.flush();
    }
}
