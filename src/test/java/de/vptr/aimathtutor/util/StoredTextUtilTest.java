package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import jakarta.validation.ValidationException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class StoredTextUtilTest {

    private static final String NUL = Character.toString(0);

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

    @Test
    @DisplayName("withoutNul returns null for null and removes every U+0000")
    void withoutNul_removesEveryNul() {
        assertNull(StoredTextUtil.withoutNul(null));
        assertEquals("", StoredTextUtil.withoutNul(NUL));
        assertEquals("abc", StoredTextUtil.withoutNul("abc"));
        assertEquals("abcd", StoredTextUtil.withoutNul(NUL + "a" + NUL + NUL + "bc" + NUL + "d"));
    }

    @Test
    @DisplayName("requireNameLength passes null and a name up to the limit, and refuses a longer one")
    void requireNameLength_checksLimit() {
        assertDoesNotThrow(() -> StoredTextUtil.requireNameLength(null, 3));
        assertDoesNotThrow(() -> StoredTextUtil.requireNameLength("abc", 3));

        final var thrown = assertThrows(ValidationException.class, () -> StoredTextUtil.requireNameLength("abcd", 3));

        assertEquals(ValidationException.class, thrown.getClass());
        assertEquals("Name must be at most 3 characters", thrown.getMessage());
    }
}
