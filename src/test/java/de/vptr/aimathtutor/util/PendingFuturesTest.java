package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("PendingFutures")
class PendingFuturesTest {

    /** A future that counts the {@code cancel} calls it receives. */
    private static final class CountingFuture<T> extends CompletableFuture<T> {
        final AtomicInteger cancels = new AtomicInteger();

        @Override
        public boolean cancel(final boolean mayInterruptIfRunning) {
            this.cancels.incrementAndGet();
            return super.cancel(mayInterruptIfRunning);
        }
    }

    private final PendingFutures pendingFutures = new PendingFutures();

    @Test
    @DisplayName("track returns the same future")
    void trackReturnsSameFuture() {
        final var future = new CompletableFuture<String>();

        assertSame(future, this.pendingFutures.track(future));
    }

    @Test
    @DisplayName("cancelAll cancels a pending future")
    void cancelAllCancelsPending() {
        final var future = new CompletableFuture<String>();
        final var _ = this.pendingFutures.track(future);

        this.pendingFutures.cancelAll();

        assertTrue(future.isCancelled());
    }

    @Test
    @DisplayName("track keeps the futures still pending")
    void trackKeepsPending() {
        final var first = this.pendingFutures.track(new CompletableFuture<String>());
        final var second = this.pendingFutures.track(new CompletableFuture<String>());

        this.pendingFutures.cancelAll();

        assertTrue(first.isCancelled());
        assertTrue(second.isCancelled());
    }

    @Test
    @DisplayName("cancelAll leaves a completed future's value alone")
    void cancelAllKeepsCompletedValue() {
        final var future = new CompletableFuture<String>();
        final var _ = this.pendingFutures.track(future);
        future.complete("done");

        this.pendingFutures.cancelAll();

        assertEquals("done", future.join());
        assertFalse(future.isCancelled());
    }

    @Test
    @DisplayName("a completed future is dropped at the next track")
    void trackDropsCompleted() {
        final var completed = new CountingFuture<String>();
        final var _ = this.pendingFutures.track(completed);
        completed.complete("done");
        final var pending = this.pendingFutures.track(new CompletableFuture<String>());

        this.pendingFutures.cancelAll();

        assertEquals(0, completed.cancels.get());
        assertTrue(pending.isCancelled());
    }

    @Test
    @DisplayName("a second cancelAll cancels nothing")
    void secondCancelAllCancelsNothing() {
        final var future = new CountingFuture<String>();
        final var _ = this.pendingFutures.track(future);

        this.pendingFutures.cancelAll();
        this.pendingFutures.cancelAll();

        assertEquals(1, future.cancels.get());
    }

    @Test
    @DisplayName("stillCurrent holds until cancelAll, and a check taken after it holds again")
    void stillCurrentEndsAtCancelAll() {
        final var before = this.pendingFutures.stillCurrent();
        assertTrue(before.getAsBoolean());

        this.pendingFutures.cancelAll();
        final var after = this.pendingFutures.stillCurrent();

        assertFalse(before.getAsBoolean());
        assertTrue(after.getAsBoolean());
    }
}
