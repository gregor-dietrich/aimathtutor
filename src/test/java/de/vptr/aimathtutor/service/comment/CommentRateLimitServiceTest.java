package de.vptr.aimathtutor.service.comment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

@QuarkusTest
class CommentRateLimitServiceTest {

    @Inject
    CommentRateLimitService rateLimitService;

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

        assertTrue(this.rateLimitService.checkRateLimit(user.id));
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
