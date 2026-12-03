package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import jakarta.validation.ValidationException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class StoredTextUtilTest {

    private static final String NUL = Character.toString(0);

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("requireNoNul passes null, an empty text and a text without U+0000")
    void requireNoNul_passes() {
        assertDoesNotThrow(() -> StoredTextUtil.requireNoNul(null));
        assertDoesNotThrow(() -> StoredTextUtil.requireNoNul(""));
        assertDoesNotThrow(() -> StoredTextUtil.requireNoNul("abc"));
    }

    @Test
    @DisplayName("requireNoNul refuses a text holding U+0000, a lone one included")
    void requireNoNul_refuses() {
        for (final String text : new String[] { "a" + NUL + "b", NUL }) {
            final var thrown = assertThrows(ValidationException.class, () -> StoredTextUtil.requireNoNul(text));

            assertEquals(ValidationException.class, thrown.getClass());
            assertEquals(AppConstants.NUL_CHARACTER_MESSAGE, thrown.getMessage());
        }
    }
}
