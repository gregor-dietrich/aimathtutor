package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("VisibleTextUtil")
class VisibleTextUtilTest {

    private static final int[] BLANK_CODE_POINTS = { 0x00A0, 0x2007, 0x202F, 0x3000, 0x1680, 0x2028, 0x0085, 0x200B,
            0x200C, 0x200D, 0x2060, 0xFEFF, 0x00AD, 0x202E, 0x2066, 0x2061, 0xE0041, 0x0301, 0xFE0F, 0x034F, 0x115F,
            0x1160, 0x3164, 0xFFA0, 0x2800, 0x1D159, 0xE000 };

    // Built at run time: Error Prone and Checkstyle refuse these characters spelled out or escaped in source
    static Stream<String> blankTexts() {
        final var each = IntStream.of(BLANK_CODE_POINTS).mapToObj(Character::toString);
        final var all = IntStream.of(BLANK_CODE_POINTS)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
        return Stream.concat(each, Stream.of("", " ", "   ", "\t\n", all, " " + all + " "));
    }

    static Stream<String> visibleTexts() {
        final var zwnj = Character.toString(0x200C);
        return Stream.of("x" + Character.toString(0x00B2) + " + " + Character.toString(0x00BD),
                Character.toString(0x211D), "x" + Character.toString(0x2081), "f" + Character.toString(0x2032) + "(x)",
                Character.toString(0x1F600), AppConstants.AVATAR_DEFAULT_TUTOR,
                Character.toString(0x0645) + zwnj + Character.toString(0x06CC), Character.toString(0x3164) + "A",
                "Algebra" + Character.toString(0x200B), Character.toString(0x00A0) + "1" + Character.toString(0x00A0));
    }

    @ParameterizedTest
    @NullSource
    @MethodSource("blankTexts")
    @DisplayName("displaysAsBlank is true for null, white space and invisible characters")
    void displaysAsBlank_blank(final String text) {
        assertTrue(VisibleTextUtil.displaysAsBlank(text));
    }

    @ParameterizedTest
    @ValueSource(strings = { "%", "a", "1", "Name" })
    @MethodSource("visibleTexts")
    @DisplayName("displaysAsBlank is false when a letter, number, punctuation mark or symbol is present")
    void displaysAsBlank_visible(final String text) {
        assertFalse(VisibleTextUtil.displaysAsBlank(text));
    }

    @Test
    @DisplayName("shorten returns a text of exactly the limit unchanged")
    void shorten_atLimit() {
        assertEquals("abcde", VisibleTextUtil.shorten("abcde", 5));
    }

    @Test
    @DisplayName("shorten cuts a text one code point over the limit and marks the cut")
    void shorten_overLimit() {
        assertEquals("abcde...", VisibleTextUtil.shorten("abcdef", 5));
    }

    @Test
    @DisplayName("shorten cuts supplementary characters by code points, never inside a surrogate pair")
    void shorten_supplementary() {
        final var emoji = Character.toString(0x1F600);
        assertEquals(emoji.repeat(3) + "...", VisibleTextUtil.shorten(emoji.repeat(4), 3));
    }

    @Test
    @DisplayName("shorten leaves a text unchanged whose UTF-16 length is over the limit but whose code points are not")
    void shorten_utf16LongerThanLimit() {
        final var emoji = Character.toString(0x1F600).repeat(3);
        assertEquals(6, emoji.length());
        assertEquals(emoji, VisibleTextUtil.shorten(emoji, 3));
    }
}
