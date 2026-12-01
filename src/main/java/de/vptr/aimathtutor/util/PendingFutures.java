package de.vptr.aimathtutor.util;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/**
 * Keeps the futures a view started through the {@link AiChatUtil} helpers, and cancels the ones still pending. A future
 * that has completed is dropped at the next {@link #track}. {@link #stillCurrent()} lets a UI command tell whether
 * {@link #cancelAll()} ran since its call started. Not thread-safe: use it from the UI thread only.
 */
public final class PendingFutures {

    private final List<CompletableFuture<?>> pending = new ArrayList<>();

    private long generation;

    /**
     * Keeps the future, and drops the kept ones that have completed.
     *
     * @param future
     *            the future to keep
     * @return the same future
     */
    <T> CompletableFuture<T> track(final CompletableFuture<T> future) {
        this.pending.removeIf(CompletableFuture::isDone);
        this.pending.add(future);
        return future;
    }

    /**
     * Cancels every future still kept (one that has completed stays as it is), then forgets them, and ends every check
     * {@link #stillCurrent()} returned before it.
     */
    public void cancelAll() {
        this.pending.forEach(future -> future.cancel(true));
        this.pending.clear();
        this.generation++;
    }

    /**
     * Takes the current generation, which each {@link #cancelAll()} advances. The check also covers a result that
     * completed before {@code cancelAll()} and was already handed to {@code ui.access()}: evaluate it inside that
     * command, on the UI thread.
     *
     * @return a check that is true until the next {@code cancelAll()}
     */
    BooleanSupplier stillCurrent() {
        final long taken = this.generation;
        return () -> this.generation == taken;
    }
}
