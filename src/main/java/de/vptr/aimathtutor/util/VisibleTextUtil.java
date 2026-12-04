package de.vptr.aimathtutor.util;

import java.util.regex.Pattern;

import jakarta.annotation.Nullable;

/**
 * Decides how a text displays: whether it displays as blank, and how to shorten it without cutting a character in two.
 *
 * <p>
 * A text displays as blank when it is {@code null}, or holds no code point whose general category is a letter, number,
 * punctuation mark or symbol ({@code L*}, {@code N*}, {@code P*}, {@code S*}), other than six glyphs that draw nothing
 * although Unicode files them as letters or symbols: the Hangul fillers U+115F, U+1160, U+3164 and U+FFA0, the Braille
 * pattern blank U+2800 and the musical symbol null notehead U+1D159. Spaces of every width, controls, format
 * characters, lone combining marks and private-use code points are not in those categories either, so
 * {@link String#isBlank()} alone (which knows only white space) does not cover them.
 * </p>
 *
 * <p>
 * The text is deliberately not normalised: NFKC would rewrite maths notation (a superscript two to a plain 2, the
 * double-struck R to an ordinary R). A text with a visible character anywhere is not blank, whatever format characters
 * or marks it also holds, because ZWJ and ZWNJ belong in emoji sequences and in Persian and Indic text.
 * </p>
 */
public final class VisibleTextUtil {

    private static final Pattern VISIBLE =
            Pattern.compile("[\\p{L}\\p{N}\\p{P}\\p{S}&&[^\\x{115F}\\x{1160}\\x{3164}\\x{FFA0}\\x{2800}\\x{1D159}]]");

    private VisibleTextUtil() {
        // Utility class
    }

    /**
     * Checks whether a text displays as blank.
     *
     * @param text
     *            the text to check, may be {@code null}
     * @return {@code true} if the text is {@code null} or holds no visible character
     */
    public static boolean displaysAsBlank(@Nullable final String text) {
        return text == null || !VISIBLE.matcher(text).find();
    }

    /**
     * Cuts a text to at most the given number of code points, marking a cut with "...", never inside a surrogate pair.
     *
     * @param text
     *            the text to shorten
     * @param maxCodePoints
     *            the most code points to keep
     * @return the text, or its first {@code maxCodePoints} code points followed by "..." when it is longer
     */
    public static String shorten(final String text, final int maxCodePoints) {
        return text.codePointCount(0, text.length()) > maxCodePoints
                ? text.substring(0, text.offsetByCodePoints(0, maxCodePoints)) + "..." : text;
    }
}
