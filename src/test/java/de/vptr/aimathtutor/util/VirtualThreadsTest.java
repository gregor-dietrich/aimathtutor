package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class VirtualThreadsTest {

    private record Seen(Thread thread, ClassLoader contextClassLoader) {
    }

    @Test
    @DisplayName("perTask runs a task on a virtual thread named with the prefix, inheriting the context class loader")
    void perTask_runsOnNamedVirtualThread() {
        final var executor = VirtualThreads.perTask("test-task-");
        final var submitter = Thread.currentThread();
        final var original = submitter.getContextClassLoader();
        final var loader = new ClassLoader(original) {
            // Marker loader
        };
        submitter.setContextClassLoader(loader);
        try {
            final var seen = CompletableFuture
                    .supplyAsync(() -> new Seen(Thread.currentThread(), Thread.currentThread().getContextClassLoader()),
                            executor)
                    .join();
            assertTrue(seen.thread().isVirtual());
            assertTrue(seen.thread().getName().startsWith("test-task-"), seen.thread().getName());
            assertSame(loader, seen.contextClassLoader());
        } finally {
            submitter.setContextClassLoader(original);
        }
    }
}
