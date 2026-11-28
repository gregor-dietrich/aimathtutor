package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayName("LogUtil")
class LogUtilTest {

    @Test
    @DisplayName("renders null as the text null")
    void nullIsRendered() {
        assertEquals("null", LogUtil.safe(null));
    }

    @Test
    @DisplayName("leaves text without line breaks unchanged")
    void plainTextIsUnchanged() {
        assertEquals("user-1 logged in: 100% \\ \t ok ü", LogUtil.safe("user-1 logged in: 100% \\ \t ok ü"));
    }

    @Test
    @DisplayName("uses the string form of a non-string value")
    void objectsUseTheirStringForm() {
        assertEquals("42", LogUtil.safe(42L));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("lineBreaks")
    @DisplayName("escapes a line break so it cannot start a new log line")
    void lineBreaksAreEscaped(final String name, final String input, final String expected) {
        assertEquals(expected, LogUtil.safe(input));
    }

    private static Stream<Arguments> lineBreaks() {
        return Stream.of(arguments("CR", "a\rb", "a\\rb"), arguments("LF", "a\nb", "a\\nb"),
                arguments("CRLF", "a\r\nb", "a\\r\\nb"), arguments("NEL", "a\u0085b", "a\\u0085b"),
                arguments("LS", "a\u2028b", "a\\u2028b"), arguments("PS", "a\u2029b", "a\\u2029b"));
    }

    @Test
    @DisplayName("escapes a forged log line")
    void forgedLineIsEscaped() {
        assertEquals("bob\\n2026-01-01 INFO admin logged in", LogUtil.safe("bob\n2026-01-01 INFO admin logged in"));
    }
}
