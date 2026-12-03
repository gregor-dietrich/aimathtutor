package de.vptr.aimathtutor.util;

import java.util.stream.Stream;

/** Texts the tests share, built at run time because Error Prone and Checkstyle refuse them spelled out in source. */
public final class TestTexts {

    private TestTexts() {
        // Utility class
    }

    /**
     * Characters that display as blank: no-break space, figure space, narrow no-break space, zero width space, Hangul
     * filler and Braille pattern blank, built at run time because Error Prone and Checkstyle refuse them spelled out or
     * escaped in source.
     *
     * @return the six code points, each as a one-character string
     */
    public static Stream<String> blankLookingCharacters() {
        return Stream.of(0x00A0, 0x2007, 0x202F, 0x200B, 0x3164, 0x2800).map(Character::toString);
    }

    /**
     * Text with characters the HTML sanitizer used to encode or drop, which is stored as typed.
     *
     * @return the text
     */
    public static String typedContent() {
        return "a & b + c = d <b>x</b> " + Character.toString(0x1F600) + " x" + Character.toString(0x2260) + "y";
    }
}
