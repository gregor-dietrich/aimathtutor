package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.util.Locale;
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
    @DisplayName("leaves text without control characters (TAB aside) unchanged")
    void plainTextIsUnchanged() {
        assertEquals("user-1 logged in: 100% \\ \t ok ü", LogUtil.safe("user-1 logged in: 100% \\ \t ok ü"));
    }

    @Test
    @DisplayName("uses the string form of a non-string value")
    void objectsUseTheirStringForm() {
        assertEquals("42", LogUtil.safe(42L));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("controlCharacters")
    @DisplayName("escapes a control character so it cannot start or overwrite a log line")
    void controlCharactersAreEscaped(final String name, final String input, final String expected) {
        assertEquals(expected, LogUtil.safe(input));
    }

    private static Stream<Arguments> controlCharacters() {
        return Stream.of(arguments("CR", "a\rb", "a\\rb"), arguments("LF", "a\nb", "a\\nb"),
                arguments("CRLF", "a\r\nb", "a\\r\\nb"), arguments("NEL", "a\u0085b", "a\\u0085b"),
                arguments("LS", "a\u2028b", "a\\u2028b"), arguments("PS", "a\u2029b", "a\\u2029b"),
                arguments("VT", "a" + (char) 0x0b + "b", "a\\u000bb"),
                arguments("FF", "a" + (char) 0x0c + "b", String.format(Locale.ROOT, "a\\u%04xb", 0x0c)),
                arguments("BS", "a\bb", "a\\u0008b"), arguments("ESC", "a" + (char) 0x1b + "[2Kb", "a\\u001b[2Kb"),
                arguments("DEL", "a" + (char) 0x7f + "b", "a\\u007fb"),
                arguments("CSI", "a" + (char) 0x9b + "b", "a\\u009bb"));
    }

    @Test
    @DisplayName("renders an object whose toString returns null as the text null")
    void nullToStringIsRendered() {
        assertEquals("null", LogUtil.safe(new Object() {
            @Override
            @SuppressWarnings({ "ToStringReturnsNull", "NullAway" })
            public String toString() {
                return null;
            }
        }));
    }

    @Test
    @DisplayName("returns a clean string as the same instance")
    void cleanStringIsNotCopied() {
        final var text = new String("clean \t text");
        assertSame(text, LogUtil.safe(text));
    }

    @Test
    @DisplayName("escapes a forged log line")
    void forgedLineIsEscaped() {
        assertEquals("bob\\n2026-01-01 INFO admin logged in", LogUtil.safe("bob\n2026-01-01 INFO admin logged in"));
    }
}
