package de.vptr.aimathtutor.util;

import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.logging.Filter;
import java.util.logging.LogRecord;

import jakarta.annotation.Nullable;

import org.jboss.logmanager.ExtLogRecord;
import org.jboss.logmanager.ExtLogRecord.FormatStyle;
import org.jboss.logmanager.formatters.PatternFormatter;

import io.quarkus.logging.LoggingFilter;

/**
 * Escapes every record the console and file handlers print, named by {@code quarkus.log.console.filter} and
 * {@code quarkus.log.file.filter}.
 * <p>
 * It applies {@link LogUtil#safe(Object)} to the formatted message, other libraries' records included, and to the
 * {@code toString()} of the logged {@link Throwable}, its causes and its suppressed exceptions, which {@code %e} prints
 * unescaped.
 * <p>
 * The message is replaced only when it needs escaping. Independently, the throwable is replaced by an escaped copy only
 * when one of its texts needs escaping or one of its parts cannot be read. The copy keeps the original's stack frames
 * and copies its causes and suppressed exceptions. Stack frames are not escaped.
 * <p>
 * The filter never drops a record and never throws a {@link RuntimeException}. A throwable whose {@code toString()}
 * fails prints as its class name with a note. A cause or stack trace that cannot be read is left out. A message that
 * cannot be formatted prints its escaped pattern. It is idempotent, because the handlers share one record.
 * <p>
 * Accepted risk: a record found clean keeps its parameters and throwable, which the handler renders again, so the
 * filter assumes a logged value renders the same text both times. The app's own arguments are immutable values; a value
 * whose {@code toString()} changed in between would print as it then reads.
 * <p>
 * The per-call {@code LogUtil.safe()} wraps stay: find-sec-bugs' {@code CRLF_INJECTION_LOGS} is a static check of each
 * call, and on a handler without this filter the wraps still cover the app's own arguments.
 */
@LoggingFilter(name = LogEscapingFilter.NAME)
public final class LogEscapingFilter implements Filter {

    /** The filter name the log properties refer to. */
    public static final String NAME = "escape-control-characters";

    /** Renders the message alone; {@code ExtLogRecord.getFormattedMessage()} is deprecated. */
    private static final PatternFormatter MESSAGE_FORMATTER = new PatternFormatter("%s");

    private static final StackTraceElement[] NO_FRAMES = new StackTraceElement[0];

    @Override
    public boolean isLoggable(final LogRecord record) {
        try {
            escapeMessage(record);
        } catch (final RuntimeException ignored) {
            // The record is logged as it is: a filter never drops one.
        }
        try {
            escapeThrown(record);
        } catch (final RuntimeException ignored) {
            // The record is logged as it is: a filter never drops one.
        }
        return true;
    }

    private static void escapeMessage(final LogRecord record) {
        final var rawMessage = record.getMessage();
        String escaped;
        try {
            final var formatted = MESSAGE_FORMATTER.format(ExtLogRecord.wrap(record));
            escaped = LogUtil.safe(formatted);
            if (escaped.equals(formatted)) {
                return;
            }
        } catch (final RuntimeException e) {
            escaped = "[unformattable message] " + LogUtil.safe(rawMessage);
        }
        if (record instanceof final ExtLogRecord ext) {
            ext.setMessage(escaped, FormatStyle.NO_FORMAT);
        } else {
            record.setMessage(escaped);
        }
        record.setParameters(null);
    }

    private static void escapeThrown(final LogRecord record) {
        final var thrown = record.getThrown();
        if (thrown == null || thrown instanceof EscapedThrowable) {
            return;
        }
        final var copier = new Copier();
        final var copy = copier.copyGraph(thrown);
        if (copier.changed) {
            record.setThrown(copy);
        }
    }

    /** Builds escaped copies of a throwable graph, reproducing cycles through an identity map. */
    private static final class Copier {

        private final IdentityHashMap<Throwable, EscapedThrowable> copies = new IdentityHashMap<>();
        private final ArrayDeque<Throwable> pending = new ArrayDeque<>();
        private boolean changed;

        EscapedThrowable copyGraph(final Throwable root) {
            final var rootCopy = copyNode(root);
            while (!pending.isEmpty()) {
                final var original = pending.poll();
                final var copy = Objects.requireNonNull(this.copies.get(original));
                final var cause = causeOf(original);
                if (cause != null) {
                    final var causeCopy = copyNode(cause);
                    // initCause refuses a self-cause; EscapedThrowable keeps identity equals.
                    if (!causeCopy.equals(copy)) {
                        copy.initCause(causeCopy);
                    }
                }
                for (final var suppressed : original.getSuppressed()) {
                    copy.addSuppressed(copyNode(suppressed));
                }
            }
            return rootCopy;
        }

        private EscapedThrowable copyNode(final Throwable original) {
            final var existing = this.copies.get(original);
            if (existing != null) {
                return existing;
            }
            String text;
            try {
                text = String.valueOf(original.toString());
            } catch (final RuntimeException e) {
                text = original.getClass().getName() + " (toString failed: " + e.getClass().getName() + ")";
                this.changed = true;
            }
            final var escaped = LogUtil.safe(text);
            this.changed |= !escaped.equals(text);
            final var copy = new EscapedThrowable(escaped);
            copyFrames(original, copy);
            this.copies.put(original, copy);
            this.pending.add(original);
            return copy;
        }

        @Nullable
        private Throwable causeOf(final Throwable original) {
            try {
                return original.getCause();
            } catch (final RuntimeException e) {
                this.changed = true;
                return null;
            }
        }

        private void copyFrames(final Throwable original, final EscapedThrowable copy) {
            try {
                // setStackTrace refuses a null array or a null frame a subclass may return.
                copy.setStackTrace(original.getStackTrace());
            } catch (final RuntimeException e) {
                copy.setStackTrace(NO_FRAMES);
                this.changed = true;
            }
        }
    }

    /** An exception that prints the escaped text of the one it copies. */
    private static final class EscapedThrowable extends Exception {

        private static final long serialVersionUID = 1L;

        EscapedThrowable(final String text) {
            super(text);
        }

        /** Building a copy walks no stack: the original's frames are set instead. */
        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }

        // Throwable.toString() would prefix the copy's own class name; the message already is the original's escaped
        // toString().
        @SuppressWarnings("OverrideThrowableToString")
        @Override
        public String toString() {
            return String.valueOf(getMessage());
        }
    }
}
