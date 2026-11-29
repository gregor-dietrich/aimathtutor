package de.vptr.aimathtutor.util;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Supplier;

import jakarta.annotation.Nullable;
import jakarta.validation.ValidationException;

import org.jboss.logging.Logger;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;

import de.vptr.aimathtutor.exception.PermissionDeniedException;

/**
 * Utility for loading data asynchronously into Vaadin views with consistent timeout, error handling, and UI access
 * patterns.
 */
public final class AsyncDataLoader {

    private static final Logger LOG = Logger.getLogger(AsyncDataLoader.class);

    private static final ThreadFactory LOAD_THREADS = Thread.ofVirtual().name("async-load-", 0).factory();

    /**
     * Runs each load, and its UI callback, on a virtual thread of its own. The suppliers block on the database, and the
     * common pool's parallelism (the CPU count minus one, at least one) would run every user's loads one at a time on a
     * small host. A virtual thread inherits the creating thread's context class loader, the app's in dev mode, so a
     * bean first created in the supplier can read its config. It gets no request, transaction or servlet context.
     */
    private static final Executor LOAD_EXECUTOR = task -> LOAD_THREADS.newThread(task).start();

    private AsyncDataLoader() {
        // Utility class
    }

    /**
     * Loads data asynchronously and updates the UI on completion. Uses {@link AppConstants#ADMIN_ASYNC_TIMEOUT_SECONDS}
     * as the timeout. Prefer the {@link #load(Supplier, Component, Consumer, Runnable, Duration, String)} overload for
     * dashboard panels that should fail fast.
     */
    public static <T> void load(final Supplier<T> dataSupplier, final Component component, final Consumer<T> onSuccess,
            final String errorMessage) {
        load(dataSupplier, component, onSuccess, null, errorMessage);
    }

    /**
     * Loads data asynchronously and updates the UI on completion. Uses {@link AppConstants#ADMIN_ASYNC_TIMEOUT_SECONDS}
     * as the timeout.
     */
    public static <T> void load(final Supplier<T> dataSupplier, final Component component, final Consumer<T> onSuccess,
            @Nullable final Runnable onError, final String errorMessage) {
        load(dataSupplier, component, onSuccess, onError, Duration.ofSeconds(AppConstants.ADMIN_ASYNC_TIMEOUT_SECONDS),
                errorMessage);
    }

    /**
     * Loads data asynchronously with a caller-specified timeout. Use a short timeout (e.g. 5 s) for fast dashboard tile
     * queries that should not hold the whole panel hostage if the DB is slow; use a longer timeout for heavy reports or
     * batch summaries.
     * <p>
     * A service rejection thrown by the supplier (see {@link ServiceRejectionUtil#isRejection}) has its message shown,
     * and a rejection that the session ended returns to the login page. A {@link PermissionDeniedException} has its
     * message shown. On timeout the supplier is not cancelled and may still complete its work, so the notification
     * tells the user to reload to see the current state.
     *
     * @param <T>
     *            the type of data being loaded
     * @param dataSupplier
     *            supplier that fetches the data
     * @param component
     *            Vaadin component used to access the UI thread
     * @param onSuccess
     *            callback invoked with the loaded data on success
     * @param onError
     *            callback invoked on error (after the notification is shown)
     * @param timeout
     *            maximum time to wait before aborting and notifying the user; must be positive
     * @param errorMessage
     *            user-facing message shown if loading fails
     */
    public static <T> void load(final Supplier<T> dataSupplier, final Component component, final Consumer<T> onSuccess,
            @Nullable final Runnable onError, final Duration timeout, final String errorMessage) {
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be a positive duration");
        }
        // A timeout completes the future on the JDK's shared delay-scheduler thread, so the callback gets a thread of
        // its own. That thread then inherits the scheduler's context class loader, in dev mode not the app's, so the
        // callback runs under the caller's loader: a load started from a callback (and any bean the callback creates)
        // then gets the app's loader.
        final var classLoader = Thread.currentThread().getContextClassLoader();
        final var _ = CompletableFuture.supplyAsync(dataSupplier, LOAD_EXECUTOR)
                .orTimeout(timeout.toNanos(), TimeUnit.NANOSECONDS).whenCompleteAsync((data, throwable) -> {
                    final var _ =
                            withContextClassLoader(classLoader, () -> component.getUI().map(ui -> ui.access(() -> {
                                if (throwable == null) {
                                    onSuccess.accept(data);
                                } else {
                                    showFailure(ui, throwable, onError, timeout, errorMessage);
                                }
                            })));
                }, LOAD_EXECUTOR);
    }

    private static void showFailure(final UI ui, final Throwable throwable, @Nullable final Runnable onError,
            final Duration timeout, final String errorMessage) {
        final var cause = unwrap(throwable);
        if (cause instanceof final ValidationException rejection && ServiceRejectionUtil.isRejection(rejection)) {
            // Expected service rejection; the message can carry user data, so it is never logged.
            ServiceRejectionUtil.showRejection(ui, ServiceRejectionUtil.rejectionMessage(rejection));
        } else if (cause instanceof final PermissionDeniedException denied) {
            // The message names the missing permission, not user data; expected, so DEBUG without it.
            LOG.debug("Service denied a permission");
            NotificationUtil.showError(denied.getMessage() != null ? denied.getMessage() : errorMessage);
        } else if (cause instanceof TimeoutException) {
            showTimeout(timeout, errorMessage);
        } else {
            LOG.errorf(cause, "Async load failed: %s", LogUtil.safe(errorMessage));
            NotificationUtil.showError(errorMessage);
        }
        if (onError == null) {
            return;
        }
        onError.run();
    }

    private static Throwable unwrap(final Throwable throwable) {
        return throwable instanceof CompletionException && throwable.getCause() != null ? throwable.getCause()
                : throwable;
    }

    private static void showTimeout(final Duration timeout, final String errorMessage) {
        LOG.warnf("Async call timed out after %s: %s", LogUtil.safe(timeout), LogUtil.safe(errorMessage));
        NotificationUtil.showError(errorMessage + (errorMessage.endsWith(".") ? "" : ".")
                + " The server did not respond in time; reload the page to see the current state.");
    }

    private static <T> T withContextClassLoader(final ClassLoader loader, final Supplier<T> work) {
        final var thread = Thread.currentThread();
        final var previous = thread.getContextClassLoader();
        thread.setContextClassLoader(loader);
        try {
            return work.get();
        } finally {
            thread.setContextClassLoader(previous);
        }
    }
}
