package de.vptr.aimathtutor.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogManager;
import java.util.logging.LogRecord;
import java.util.logging.SimpleFormatter;

/** Captures a component's log records for the duration of a test action. */
public final class TestLogCapture {

    private TestLogCapture() {
    }

    /** Returns records emitted by the named component while the action runs. */
    public static List<LogRecord> capture(final Class<?> source, final Runnable action) {
        // Synchronized: a test can log from worker threads
        final var records = Collections.synchronizedList(new ArrayList<LogRecord>());
        final var handler = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
                // nothing buffered
            }

            @Override
            public void close() {
                // nothing to release
            }
        };
        final var logger = Objects.requireNonNull(LogManager.getLogManager().getLogger(source.getName()),
                () -> "No logger " + source.getName()
                        + "; tests need the JBoss log manager, which creates loggers on demand (set by surefire)");
        logger.addHandler(handler);
        try {
            action.run();
        } finally {
            logger.removeHandler(handler);
        }
        return records;
    }

    /** Returns the formatted messages of the WARNING records the named component emits while the action runs. */
    public static List<String> warnings(final Class<?> source, final Runnable action) {
        return messages(source, action, level -> level.equals(Level.WARNING));
    }

    /**
     * Returns the formatted messages of the records at INFO or above the named component emits while the action runs.
     */
    public static List<String> infoOrAbove(final Class<?> source, final Runnable action) {
        return messages(source, action, level -> level.intValue() >= Level.INFO.intValue());
    }

    /**
     * Returns the formatted messages of the records at exactly DEBUG the named component emits while the action runs;
     * TRACE, which is below it, is excluded.
     */
    public static List<String> debug(final Class<?> source, final Runnable action) {
        return messages(source, action, level -> level.intValue() == Level.FINE.intValue());
    }

    private static List<String> messages(final Class<?> source, final Runnable action, final Predicate<Level> kept) {
        return capture(source, action).stream().filter(r -> kept.test(r.getLevel()))
                .map(r -> new SimpleFormatter().formatMessage(r)).toList();
    }
}
