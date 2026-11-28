package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import jakarta.annotation.Nullable;

import org.jboss.logmanager.ExtLogRecord;
import org.jboss.logmanager.ExtLogRecord.FormatStyle;
import org.jboss.logmanager.formatters.PatternFormatter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

@DisplayName("LogEscapingFilter escapes whole log records")
class LogEscapingFilterTest {

    private static final String FILTER_KEY_PREFIX = "quarkus.log.";

    private final LogEscapingFilter filter = new LogEscapingFilter();
    private final PatternFormatter formatter = new PatternFormatter("%s%e%n");

    private static ExtLogRecord printf(final String message, final Object... parameters) {
        final var record =
                new ExtLogRecord(Level.INFO, message, FormatStyle.PRINTF, LogEscapingFilterTest.class.getName());
        record.setParameters(parameters);
        return record;
    }

    private static ExtLogRecord withThrown(final Throwable thrown) {
        final var record =
                new ExtLogRecord(Level.SEVERE, "failed", FormatStyle.NO_FORMAT, LogEscapingFilterTest.class.getName());
        record.setThrown(thrown);
        return record;
    }

    private String filtered(final ExtLogRecord record) {
        assertTrue(this.filter.isLoggable(record));
        return this.formatter.format(record);
    }

    private static boolean validLine(final String line) {
        final var text = line.stripLeading();
        return text.isEmpty() || text.startsWith("failed") || text.startsWith("at ") || text.startsWith("Caused by: ")
                || text.startsWith("Suppressed: ") || text.startsWith("... ") || text.startsWith("[CIRCULAR REFERENCE");
    }

    private static class Hostile extends RuntimeException {

        private static final long serialVersionUID = 1L;
        @Nullable
        private transient Throwable cause;

        Hostile(final String message, @Nullable final Throwable cause) {
            super(message);
            this.cause = cause;
        }

        void setCause(@Nullable final Throwable cause) {
            this.cause = cause;
        }

        @Override
        @Nullable
        public synchronized Throwable getCause() {
            return this.cause;
        }
    }

    @Test
    @DisplayName("a parameter with line breaks and control characters stays on one line")
    void testPrintfParameterEscaped() {
        final var out = filtered(printf("user %s", "a\r\nb\u001bc\u009bd"));
        assertEquals("user a\\r\\nb\\u001bc\\u009bd" + System.lineSeparator(), out);
    }

    @Test
    @DisplayName("a clean record keeps its message, parameters and throwable")
    void testCleanRecordUntouched() {
        final var thrown = new IllegalStateException("clean");
        final var record = printf("user %s", "alice");
        record.setThrown(thrown);
        final Object[] parameters = record.getParameters();
        assertTrue(this.filter.isLoggable(record));
        assertEquals("user %s", record.getMessage());
        assertSame(parameters, record.getParameters());
        assertEquals(FormatStyle.PRINTF, record.getFormatStyle());
        assertSame(thrown, record.getThrown());
    }

    @Test
    @DisplayName("causes and suppressed exceptions are escaped and keep class names and frames")
    void testCauseAndSuppressedEscaped() {
        final var cause = new IllegalArgumentException("cause\nforged\u001b[2K");
        final var thrown = new IllegalStateException("top\r\nforged", cause);
        thrown.addSuppressed(new UnsupportedOperationException("sup\nforged"));
        final var record = withThrown(thrown);
        final var out = filtered(record);
        for (final var line : (Iterable<String>) out.lines()::iterator) {
            assertTrue(validLine(line), () -> "unexpected line: " + line);
        }
        assertTrue(out.contains(IllegalStateException.class.getName() + ": top\\r\\nforged"));
        assertTrue(
                out.contains("Caused by: " + IllegalArgumentException.class.getName() + ": cause\\nforged\\u001b[2K"));
        assertTrue(out.contains("Suppressed: " + UnsupportedOperationException.class.getName() + ": sup\\nforged"));
        assertNotSame(thrown, record.getThrown());
        assertEquals(thrown.getStackTrace().length, record.getThrown().getStackTrace().length);
        assertEquals(thrown.getStackTrace()[0], record.getThrown().getStackTrace()[0]);
    }

    @Test
    @DisplayName("hostile throwables terminate and never drop the record")
    void testHostileThrowables() {
        final var overridden = new RuntimeException("x") {

            private static final long serialVersionUID = 1L;

            @SuppressWarnings("OverrideThrowableToString")
            @Override
            public String toString() {
                return "custom\nforged";
            }
        };
        assertTrue(filtered(withThrown(overridden)).contains("custom\\nforged"));

        final var throwing = new RuntimeException("x") {

            private static final long serialVersionUID = 1L;

            @SuppressWarnings("OverrideThrowableToString")
            @Override
            public String toString() {
                throw new IllegalStateException("boom");
            }
        };
        assertTrue(
                filtered(withThrown(throwing)).contains("toString failed: " + IllegalStateException.class.getName()));

        final var brokenCause = new RuntimeException("broken\ncause") {

            private static final long serialVersionUID = 1L;

            @Override
            public synchronized Throwable getCause() {
                throw new IllegalStateException("boom");
            }
        };
        assertTrue(filtered(withThrown(brokenCause)).contains("broken\\ncause"));

        final var a = new Hostile("a\nforged", null);
        final var b = new Hostile("b", a);
        a.setCause(b);
        final var cycleOut = filtered(withThrown(a));
        assertTrue(cycleOut.contains("[CIRCULAR REFERENCE"), cycleOut);

        final Throwable[] selfRef = new Throwable[1];
        selfRef[0] = new Hostile("self\nforged", null) {

            private static final long serialVersionUID = 1L;

            @Override
            public synchronized Throwable getCause() {
                return selfRef[0];
            }
        };
        assertTrue(filtered(withThrown(selfRef[0])).contains("self\\nforged"));
    }

    @Test
    @DisplayName("filtering twice changes nothing the second time")
    void testIdempotent() {
        final var record = withThrown(new IllegalStateException("top\nforged", new RuntimeException("c\nd")));
        final var first = filtered(record);
        final var thrown = record.getThrown();
        final var message = record.getMessage();
        final var second = filtered(record);
        assertEquals(first, second);
        assertSame(thrown, record.getThrown());
        assertEquals(message, record.getMessage());
    }

    @Test
    @DisplayName("a Jackson parse failure renders without control characters")
    void testJacksonParseFailure() {
        final var failure = assertThrows(IOException.class, () -> new ObjectMapper().readTree("{\"a\":\n\u001b[2K"));
        final var out = filtered(withThrown(failure));
        assertFalse(out.chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t'),
                () -> "control character in " + out);
        for (final var line : (Iterable<String>) out.lines()::iterator) {
            assertTrue(validLine(line), () -> "unexpected line: " + line);
        }
    }

    @Test
    @DisplayName("a plain LogRecord is escaped as well")
    void testPlainLogRecord() {
        final var record = new LogRecord(Level.INFO, "a\nb {0}");
        record.setParameters(new Object[] { "c\u001bd" });
        assertTrue(this.filter.isLoggable(record));
        assertEquals("a\\nb c\\u001bd", record.getMessage());
        assertEquals(null, record.getParameters());
    }

    @Test
    @DisplayName("both log handlers name the filter")
    void testPropertiesPin() throws IOException {
        final var properties = new Properties();
        properties.load(new StringReader(Files.readString(Path.of("src/main/resources/application.properties"))));
        assertEquals(LogEscapingFilter.NAME, properties.getProperty(FILTER_KEY_PREFIX + "console.filter"));
        assertEquals(LogEscapingFilter.NAME, properties.getProperty(FILTER_KEY_PREFIX + "file.filter"));
    }
}
