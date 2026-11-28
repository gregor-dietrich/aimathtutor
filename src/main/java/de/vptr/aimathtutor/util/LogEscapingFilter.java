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

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.quarkus.logging.LoggingFilter;

/**
 * Escapes every record the console and file handlers print, named by {@code quarkus.log.console.filter} and
 * {@code quarkus.log.file.filter}.
 * <p>
 * It applies {@link LogUtil#safe(Object)} to the formatted message, other libraries' records included, and to the
 * {@code toString()} of the logged {@link Throwable}, its causes and its suppressed exceptions, which {@code %e} prints
 * unescaped. A record that needs nothing keeps its message, parameters and throwable untouched. Otherwise the message
 * is replaced by the escaped text, and the throwable by an escaped copy (same stack frames, causes and suppressed
 * exceptions) only when one of those texts needs escaping. Stack frames are not escaped.
 * <p>
 * The filter never drops a record and never throws: a part it cannot render is replaced by its class name. It is
 * idempotent, because the handlers may share one record.
 * <p>
 * The per-call {@code LogUtil.safe()} wraps stay: find-sec-bugs' {@code CRLF_INJECTION_LOGS} is a static check of each
 * call, and a handler added without this filter would still be covered.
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
            final var formatted = MESSAGE_FORMATTER
                    .format(record instanceof final ExtLogRecord ext ? ext : ExtLogRecord.wrap(record));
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
        final var copy = copier.copy(thrown);
        if (copier.dirty) {
            record.setThrown(copy);
        }
    }

    /** Builds escaped copies of a throwable graph, reproducing cycles through an identity map. */
    private static final class Copier {

        private final IdentityHashMap<Throwable, EscapedThrowable> copies = new IdentityHashMap<>();
        private final ArrayDeque<Throwable> pending = new ArrayDeque<>();
        private boolean dirty;

        EscapedThrowable copy(final Throwable root) {
            final var rootCopy = copyOf(root);
            while (!pending.isEmpty()) {
                final var original = pending.poll();
                final var copy = Objects.requireNonNull(this.copies.get(original));
                final var cause = causeOf(original);
                if (cause != null) {
                    copy.setCause(copyOf(cause));
                }
                for (final var suppressed : suppressedOf(original)) {
                    copy.addSuppressed(copyOf(suppressed));
                }
            }
            return rootCopy;
        }

        private EscapedThrowable copyOf(final Throwable original) {
            final var existing = this.copies.get(original);
            if (existing != null) {
                return existing;
            }
            String text;
            try {
                text = String.valueOf(original.toString());
            } catch (final RuntimeException e) {
                text = original.getClass().getName() + " (toString failed: " + e.getClass().getName() + ")";
                this.dirty = true;
            }
            final var escaped = LogUtil.safe(text);
            this.dirty |= !escaped.equals(text);
            final var copy = new EscapedThrowable(escaped, framesOf(original));
            this.copies.put(original, copy);
            this.pending.add(original);
            return copy;
        }

        @Nullable
        private static Throwable causeOf(final Throwable original) {
            try {
                return original.getCause();
            } catch (final RuntimeException e) {
                return null;
            }
        }

        private static Throwable[] suppressedOf(final Throwable original) {
            try {
                final var suppressed = original.getSuppressed();
                return suppressed == null ? new Throwable[0] : suppressed;
            } catch (final RuntimeException e) {
                return new Throwable[0];
            }
        }

        private static StackTraceElement[] framesOf(final Throwable original) {
            try {
                return Objects.requireNonNullElse(original.getStackTrace(), NO_FRAMES);
            } catch (final RuntimeException e) {
                return NO_FRAMES;
            }
        }
    }

    /** An exception that prints the escaped text of the one it copies. */
    private static final class EscapedThrowable extends Exception {

        private static final long serialVersionUID = 1L;

        private final String text;
        private final transient StackTraceElement[] frames;
        @Nullable
        private transient Throwable cause;

        EscapedThrowable(final String text, final StackTraceElement[] frames) {
            super(text, null, true, false);
            this.text = text;
            this.frames = frames.clone();
        }

        synchronized void setCause(final EscapedThrowable cause) {
            this.cause = cause;
        }

        // The copy must print the original's class name and text, which getMessage() alone cannot.
        @SuppressWarnings("OverrideThrowableToString")
        @Override
        public String toString() {
            return this.text;
        }

        @Override
        public StackTraceElement[] getStackTrace() {
            return this.frames.clone();
        }

        @SuppressFBWarnings(value = "EI_EXPOSE_REP",
                justification = "getCause() is the Throwable contract; the cause is another escaped copy")
        @Override
        @Nullable
        public synchronized Throwable getCause() {
            return this.cause;
        }
    }
}
