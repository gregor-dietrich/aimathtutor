package de.vptr.aimathtutor.util;

import java.util.stream.Stream;

/** The six characters of #394 that display as blank, for the services' name and title checks. */
public final class TestBlankNames {

    private TestBlankNames() {
        // Utility class
    }

    /**
     * No-break space, figure space, narrow no-break space, zero width space, Hangul filler and Braille pattern blank,
     * built at run time because Error Prone and Checkstyle refuse them spelled out or escaped in source.
     *
     * @return the six code points, each as a one-character string
     */
    public static Stream<String> issueCharacters() {
        return Stream.of(0x00A0, 0x2007, 0x202F, 0x200B, 0x3164, 0x2800).map(Character::toString);
    }
}
