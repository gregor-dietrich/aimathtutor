package de.vptr.aimathtutor.util;

import java.util.concurrent.Executor;

/**
 * Executors that run tasks on virtual threads.
 */
public final class VirtualThreads {

    private VirtualThreads() {
        // Utility class
    }

    /**
     * Returns an executor that runs each task on a new virtual thread of its own, named with the prefix and a counter.
     * The thread inherits the submitting thread's context class loader and inheritable thread-locals; the request,
     * transaction and servlet context are plain thread-locals and do not ride along.
     *
     * @param namePrefix
     *            the prefix of each thread's name; a counter follows it
     * @return the executor
     */
    public static Executor perTask(final String namePrefix) {
        final var factory = Thread.ofVirtual().name(namePrefix, 0).factory();
        return task -> factory.newThread(task).start();
    }
}
