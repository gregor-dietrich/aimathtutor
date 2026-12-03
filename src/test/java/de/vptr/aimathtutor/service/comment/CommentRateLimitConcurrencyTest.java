package de.vptr.aimathtutor.service.comment;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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

    /** Written by the posting thread, read by the clean-up, which runs only after the posting thread has ended. */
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
        final var otherUserId =
                QuarkusTransaction.requiringNew().call(() -> this.userRepository.findByUsername("student1").id);
        final var inserted = new CountDownLatch(1);
        final var release = new CountDownLatch(1);
        final var executor = Executors.newFixedThreadPool(3);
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
                assertTrue(release.await(WAIT_SECONDS, TimeUnit.SECONDS), "The test never released the first post");
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }));
        final boolean terminated;
        try {
            assertTrue(inserted.await(WAIT_SECONDS, TimeUnit.SECONDS), "The first post was never inserted");

            // The lock is per author: another author's check must not wait for the first post
            final var other = executor.submit(() -> QuarkusTransaction.requiringNew()
                    .run(() -> this.rateLimitService.checkRateLimit(otherUserId)));
            assertDoesNotThrow(() -> other.get(5, TimeUnit.SECONDS),
                    "Another author's check must not wait for this author's post");

            final var second = executor.submit(
                    () -> QuarkusTransaction.requiringNew().run(() -> this.rateLimitService.checkRateLimit(userId)));
            this.awaitWaitingOnAdvisoryLock(second);

            release.countDown();
            first.get(WAIT_SECONDS, TimeUnit.SECONDS);
            final var refusal =
                    assertThrows(ExecutionException.class, () -> second.get(WAIT_SECONDS, TimeUnit.SECONDS));
            // The refusal also needs the second transaction to start within 5 seconds of the first one, whose start
            // is the comment's creation time: a stall in between fails here as a timing failure, not a lock failure
            assertEquals("Please wait before posting another comment",
                    assertInstanceOf(ValidationException.class, refusal.getCause(),
                            "The second check should be refused; if it was allowed or failed otherwise, the test "
                                    + "may have stalled for more than 5 seconds between the two transactions")
                            .getMessage());
        } finally {
            // The clean-up must run only after the first post's transaction has ended, whatever happened above
            release.countDown();
            executor.shutdown();
            terminated = executor.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS);
            if (!terminated) {
                executor.shutdownNow();
            }
        }
        assertTrue(terminated, "The posting threads did not end");
    }

    /** Waits until a transaction is waiting for an advisory lock, and fails if {@code second} finishes first. */
    private void awaitWaitingOnAdvisoryLock(final Future<?> second) throws InterruptedException {
        final var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        while (System.nanoTime() < deadline) {
            assertFalse(second.isDone(), "The second check did not wait for the first post");
            final var waiting = QuarkusTransaction.requiringNew()
                    .call(() -> ((Number) this.em
                            .createNativeQuery(
                                    "SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted")
                            .getSingleResult()).longValue());
            if (waiting > 0) {
                return;
            }
            TimeUnit.MILLISECONDS.sleep(20);
        }
        fail("The second check neither finished nor waited on the lock");
    }
}
