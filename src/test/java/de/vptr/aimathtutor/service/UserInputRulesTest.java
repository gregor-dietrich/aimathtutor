package de.vptr.aimathtutor.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import jakarta.annotation.Nullable;
import jakarta.validation.ValidationException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.vptr.aimathtutor.util.AppConstants;

class UserInputRulesTest {

    private static final String OK = "😀";
    private static final String TOO_LONG = "12345678901";

    @ParameterizedTest(name = "{0}")
    @DisplayName("Avatar emojis are checked for presence, both of them, before either is checked for length")
    @CsvSource(delimiter = '|', textBlock = """
            missing user emoji          | NULL   | OK       | User avatar emoji cannot be empty
            blank user emoji            | ' '    | OK       | User avatar emoji cannot be empty
            blank tutor emoji           | OK     | ' '      | Tutor avatar emoji cannot be empty
            long user, blank tutor      | LONG   | ' '      | Tutor avatar emoji cannot be empty
            long user emoji             | LONG   | OK       | User avatar emoji is too long
            long tutor emoji            | OK     | LONG     | Tutor avatar emoji is too long
            long user and tutor emojis  | LONG   | LONG     | User avatar emoji is too long
            """)
    void requireAvatarEmojis_reportsFirstFailingCheck(final String name, final String user, final String tutor,
            final String message) {
        final var thrown = assertThrows(ValidationException.class,
                () -> UserInputRules.requireAvatarEmojis(emoji(user), emoji(tutor)));
        assertEquals(message, thrown.getMessage());
    }

    @ParameterizedTest
    @DisplayName("Avatar emojis up to the limit are accepted")
    @CsvSource({ "😀,🤖", "1234567890,1234567890" })
    void requireAvatarEmojis_acceptsValidEmojis(final String user, final String tutor) {
        assertDoesNotThrow(() -> UserInputRules.requireAvatarEmojis(user, tutor));
    }

    @Nullable
    private static String emoji(final String token) {
        return switch (token) {
            case "NULL" -> null;
            case "OK" -> OK;
            case "LONG" -> TOO_LONG;
            default -> token;
        };
    }

    @ParameterizedTest
    @DisplayName("Avatar emojis holding U+0000 are refused, the user's and the tutor's")
    @CsvSource({ "USER", "TUTOR" })
    void requireAvatarEmojis_refusesNul(final String which) {
        final String nul = "a" + Character.toString(0);
        final boolean user = switch (which) {
            case "USER" -> true;
            case "TUTOR" -> false;
            default -> throw new IllegalArgumentException(which);
        };

        final var thrown = assertThrows(ValidationException.class,
                () -> UserInputRules.requireAvatarEmojis(user ? nul : OK, user ? OK : nul));

        assertEquals(AppConstants.NUL_CHARACTER_MESSAGE, thrown.getMessage());
    }
}
