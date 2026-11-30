package de.vptr.aimathtutor.util;

import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Lets a view keep the futures it started, and cancel the ones still pending when it detaches or is rebuilt. A future
 * that has completed is dropped at the next {@link #track}.
 */
public final class PendingFutures {

    private final Queue<CompletableFuture<?>> pending = new ConcurrentLinkedQueue<>();

    /**
     * Keeps the future, and drops the kept ones that have completed.
     *
     * @param future
     *            the future to keep
     * @return the same future
     */
    public <T> CompletableFuture<T> track(final CompletableFuture<T> future) {
        this.pending.removeIf(CompletableFuture::isDone);
        this.pending.add(future);
        return future;
    }

    /** Cancels every future still kept (one that has completed stays as it is), then forgets them. */
    public void cancelAll() {
        this.pending.forEach(future -> future.cancel(true));
        this.pending.clear();
    }
}
