package de.vptr.aimathtutor.service.comment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.validation.ValidationException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.entity.CommentEntity;
import de.vptr.aimathtutor.repository.CommentRepository;
import de.vptr.aimathtutor.repository.ExerciseRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Checks an author's rate-limit check against a post of the same author that has not committed yet. Concurrent
 * transactions can't share a test transaction, so the test commits its comment and deletes it afterwards.
 */
@QuarkusTest
class CommentRateLimitConcurrencyTest {

    private static final long WAIT_SECONDS = 10;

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

    /** Written by the posting thread, read by the clean-up, which may run without joining it. */
    private final List<String> committed = new CopyOnWriteArrayList<>();

    @AfterEach
    void deleteCommittedComments() {
        QuarkusTransaction.requiringNew()
                .run(() -> this.committed.forEach(publicId -> this.commentRepository.deleteByPublicId(publicId)));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("A second check by the same author waits for the first post to commit, then counts it")
    void secondCheckWaitsForFirstPostToCommit() throws Exception {
        final var userId =
                QuarkusTransaction.requiringNew().call(() -> this.userRepository.findByUsername("student2").id);
        final var inserted = new CountDownLatch(1);
        final var release = new CountDownLatch(1);
        final var executor = Executors.newFixedThreadPool(2);
        try {
            final var first = executor.submit(() -> QuarkusTransaction.requiringNew().run(() -> {
                this.rateLimitService.checkRateLimit(userId);
                final var comment = new CommentEntity();
                comment.content = "Concurrent comment";
                comment.exercise = this.exerciseRepository.findById(1L);
                comment.user = this.userRepository.findById(userId);
                comment.status = CommentStatus.VISIBLE;
                this.commentRepository.persist(comment);
                this.em.flush();
                this.committed.add(comment.publicId);
                inserted.countDown();
                try {
                    assertTrue(release.await(WAIT_SECONDS, TimeUnit.SECONDS), "The second check never finished");
                } catch (final InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }));
            assertTrue(inserted.await(WAIT_SECONDS, TimeUnit.SECONDS), "The first post was never inserted");

            final var second = executor.submit(
                    () -> QuarkusTransaction.requiringNew().run(() -> this.rateLimitService.checkRateLimit(userId)));
            // Without the lock, the check returns at once: the first post is not committed, so it counts nothing
            assertThrows(TimeoutException.class, () -> second.get(500, TimeUnit.MILLISECONDS));
            assertFalse(second.isDone(), "The second check did not wait for the first post");

            release.countDown();
            first.get(WAIT_SECONDS, TimeUnit.SECONDS);
            final var refusal =
                    assertThrows(ExecutionException.class, () -> second.get(WAIT_SECONDS, TimeUnit.SECONDS));
            assertTrue(refusal.getCause() instanceof ValidationException, String.valueOf(refusal.getCause()));
            assertEquals("Please wait before posting another comment", refusal.getCause().getMessage());
        } finally {
            release.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS));
        }
    }
}
