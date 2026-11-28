package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import org.jboss.logmanager.ExtLogRecord;
import org.jboss.logmanager.ExtLogRecord.FormatStyle;
import org.jboss.logmanager.formatters.PatternFormatter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.fasterxml.jackson.databind.ObjectMapper;

@DisplayName("LogEscapingFilter escapes whole log records")
class LogEscapingFilterTest {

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
        // A frame line names a class; "at [Source" is the redacted Jackson location, not a frame.
        return text.isEmpty() || text.startsWith("failed")
                || (text.startsWith("at ") && text.length() > 3 && Character.isLetter(text.charAt(3)))
                || text.startsWith("Caused by: ") || text.startsWith("Suppressed: ") || text.startsWith("... ")
                || text.startsWith("[CIRCULAR REFERENCE");
    }

    private static void assertAllLinesValid(final String out) {
        assertEquals(List.of(), out.lines().filter(l -> !validLine(l)).toList(), out);
    }

    private static String frame0(final Throwable thrown) {
        return "at " + thrown.getStackTrace()[0];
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
        final var suppressed = new UnsupportedOperationException("sup\nforged");
        thrown.addSuppressed(suppressed);
        final var record = withThrown(thrown);
        final var out = filtered(record);
        assertAllLinesValid(out);
        assertTrue(out.contains(IllegalStateException.class.getName() + ": top\\r\\nforged"));
        assertTrue(
                out.contains("Caused by: " + IllegalArgumentException.class.getName() + ": cause\\nforged\\u001b[2K"));
        assertTrue(out.contains("Suppressed: " + UnsupportedOperationException.class.getName() + ": sup\\nforged"));
        assertTrue(out.contains("\t" + frame0(thrown)), out);
        assertTrue(out.contains("\t" + frame0(cause)), out);
        assertTrue(out.contains(frame0(suppressed)), out);
        assertNotSame(thrown, record.getThrown());
        assertEquals(thrown.getStackTrace().length, record.getThrown().getStackTrace().length);
        assertEquals(thrown.getStackTrace()[0], record.getThrown().getStackTrace()[0]);
    }

    @Test
    @DisplayName("an overridden toString is escaped")
    void testOverriddenToString() {
        final var overridden = new RuntimeException("x") {

            private static final long serialVersionUID = 1L;

            @SuppressWarnings("OverrideThrowableToString")
            @Override
            public String toString() {
                return "custom\nforged";
            }
        };
        assertTrue(filtered(withThrown(overridden)).contains("custom\\nforged"));
    }

    @Test
    @DisplayName("a throwing toString prints the class name with a note")
    void testThrowingToString() {
        final var throwing = new RuntimeException("x") {

            private static final long serialVersionUID = 1L;

            @SuppressWarnings("OverrideThrowableToString")
            @Override
            public String toString() {
                throw new IllegalStateException("boom");
            }
        };
        final var record = withThrown(throwing);
        final var out = filtered(record);
        assertTrue(out.contains(
                throwing.getClass().getName() + " (toString failed: " + IllegalStateException.class.getName() + ")"),
                out);
        assertNotSame(throwing, record.getThrown());
    }

    @Test
    @DisplayName("a throwing getCause is replaced by a copy without a cause")
    void testThrowingGetCause() {
        final var brokenCause = new RuntimeException("broken") {

            private static final long serialVersionUID = 1L;

            @Override
            public synchronized Throwable getCause() {
                throw new IllegalStateException("boom");
            }
        };
        final var record = withThrown(brokenCause);
        final var out = filtered(record);
        assertTrue(out.contains(brokenCause.toString()), out);
        assertNotSame(brokenCause, record.getThrown());
        assertNull(record.getThrown().getCause());
    }

    @Test
    @DisplayName("a throwing getStackTrace is replaced by a copy without frames")
    void testThrowingGetStackTrace() {
        final var brokenFrames = new RuntimeException("broken") {

            private static final long serialVersionUID = 1L;

            @Override
            public StackTraceElement[] getStackTrace() {
                throw new IllegalStateException("boom");
            }
        };
        final var record = withThrown(brokenFrames);
        final var out = filtered(record);
        assertTrue(out.contains(brokenFrames.toString()), out);
        assertNotSame(brokenFrames, record.getThrown());
        assertEquals(0, record.getThrown().getStackTrace().length);
    }

    @Test
    @DisplayName("a null stack trace or a null frame is replaced by a copy without frames")
    @SuppressWarnings("NullAway")
    void testNullFrames() {
        for (final StackTraceElement[] frames : new StackTraceElement[][] { null, { null } }) {
            final var broken = new RuntimeException("broken\nframes") {

                private static final long serialVersionUID = 1L;

                @Override
                public StackTraceElement[] getStackTrace() {
                    return frames;
                }
            };
            final var record = withThrown(broken);
            final var out = filtered(record);
            assertTrue(out.contains("broken\\nframes"), out);
            assertNotSame(broken, record.getThrown());
            assertEquals(0, record.getThrown().getStackTrace().length);
        }
    }

    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("a cause cycle terminates and is reproduced")
    void testCauseCycle() {
        final var a = new RuntimeException("a\nforged");
        final var b = new RuntimeException("b", a);
        a.initCause(b);
        final var out = filtered(withThrown(a));
        assertTrue(out.contains("[CIRCULAR REFERENCE"), out);
        assertTrue(out.contains("a\\nforged"), out);
        assertTrue(out.contains("\t" + frame0(a)), out);
        assertTrue(out.contains("\t" + frame0(b)), out);
        assertAllLinesValid(out);
    }

    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("a throwable that is its own cause terminates")
    void testSelfCause() {
        final var self = new RuntimeException("self\nforged") {

            private static final long serialVersionUID = 1L;

            @Override
            public synchronized Throwable getCause() {
                return this;
            }
        };
        final var out = filtered(withThrown(self));
        assertTrue(out.contains("self\\nforged"), out);
        assertAllLinesValid(out);
    }

    @Test
    @DisplayName("a pattern that does not match its parameters is logged as its escaped pattern")
    void testUnmatchedPattern() {
        final var record = printf("%d\n", "text");
        assertTrue(this.filter.isLoggable(record));
        assertEquals("[unformattable message] %d\\n", record.getMessage());
    }

    @Test
    @DisplayName("a parameter whose toString throws is logged as its escaped pattern")
    void testThrowingParameter() {
        final var parameter = new Object() {

            @Override
            public String toString() {
                throw new IllegalStateException("boom");
            }
        };
        final var record = printf("v\n%s", parameter);
        assertTrue(this.filter.isLoggable(record));
        assertEquals("[unformattable message] v\\n%s", record.getMessage());
    }

    @Test
    @DisplayName("a null message does not drop the record")
    @SuppressWarnings("NullAway")
    void testNullMessage() {
        final var record = printf(null);
        assertTrue(this.filter.isLoggable(record));
        assertNull(record.getMessage());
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
        final var unfiltered = this.formatter.format(withThrown(failure));
        assertTrue(unfiltered.contains("\n at [Source"), () -> "not self-proving: " + unfiltered);
        final var record = withThrown(failure);
        final var out = filtered(record);
        assertTrue(out.contains("\\n at [Source"), out);
        assertNotSame(failure, record.getThrown());
        assertFalse(out.chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t'),
                () -> "control character in " + out);
        assertAllLinesValid(out);
    }

    @Test
    @DisplayName("a Jackson message with an unrecognized token renders without control characters")
    void testJacksonUnrecognizedToken() {
        final var failure =
                assertThrows(IOException.class, () -> new ObjectMapper().readTree("{\"message\": tru\u001b\u009bx}"));
        final var unfiltered = this.formatter.format(withThrown(failure));
        assertTrue(unfiltered.contains("tru\u001b\u009bx"), () -> "not self-proving: " + unfiltered);
        final var record = withThrown(failure);
        final var out = filtered(record);
        assertFalse(out.chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t'),
                () -> "control character in " + out);
        assertNotSame(failure, record.getThrown());
        assertTrue(out.contains("tru\\u001b\\u009bx"), out);
        assertAllLinesValid(out);
    }

    @Test
    @DisplayName("a plain LogRecord is escaped as well")
    void testPlainLogRecord() {
        final var record = new LogRecord(Level.INFO, "a\nb {0}");
        record.setParameters(new Object[] { "c\u001bd" });
        assertTrue(this.filter.isLoggable(record));
        assertEquals("a\\nb c\\u001bd", record.getMessage());
        assertNull(record.getParameters());
    }

    @Test
    @DisplayName("both log handlers name the filter")
    void testPropertiesPin() throws IOException {
        final var properties = new Properties();
        properties.load(new StringReader(Files.readString(Path.of("src/main/resources/application.properties"))));
        assertEquals(LogEscapingFilter.NAME, properties.getProperty("quarkus.log.console.filter"));
        assertEquals(LogEscapingFilter.NAME, properties.getProperty("quarkus.log.file.filter"));
        for (final var key : properties.stringPropertyNames()) {
            if (key.endsWith("quarkus.log.console.filter") || key.endsWith("quarkus.log.file.filter")) {
                assertEquals(LogEscapingFilter.NAME, properties.getProperty(key), key);
            }
        }
    }
}
