package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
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

    @Test
    @DisplayName("requireNameLength counts code points: 255 supplementary characters pass, 256 are refused")
    void requireNameLength_countsCodePoints() {
        final var emoji = Character.toString(0x1F600);

        assertDoesNotThrow(() -> StoredTextUtil.requireNameLength(emoji.repeat(255), 255));
        assertEquals("Name must be at most 255 characters",
                assertThrows(ValidationException.class, () -> StoredTextUtil.requireNameLength(emoji.repeat(256), 255))
                        .getMessage());
    }

    @Test
    @DisplayName("requireStorableName passes a good name and refuses blank, U+0000 and long names, in that order")
    void requireStorableName_checksInOrder() {
        assertDoesNotThrow(() -> StoredTextUtil.requireStorableName("abc", "Blank", 3));
        for (final String blank : new String[] { null, "  ", NUL + "  " }) {
            assertEquals("Blank",
                    assertThrows(ValidationException.class, () -> StoredTextUtil.requireStorableName(blank, "Blank", 3))
                            .getMessage());
        }
        assertEquals(AppConstants.NUL_CHARACTER_MESSAGE, assertThrows(ValidationException.class,
                () -> StoredTextUtil.requireStorableName("a" + NUL + "bcd", "Blank", 3)).getMessage());
        assertEquals("Name must be at most 3 characters",
                assertThrows(ValidationException.class, () -> StoredTextUtil.requireStorableName("abcd", "Blank", 3))
                        .getMessage());
    }

    @Test
    @DisplayName("cut returns null for null and a text of at most the limit unchanged")
    void cut_keepsShortText() {
        assertNull(StoredTextUtil.cut(null, 3));
        assertEquals("", StoredTextUtil.cut("", 3));
        assertEquals("abc", StoredTextUtil.cut("abc", 3));
    }

    @Test
    @DisplayName("cut keeps the first code points of a text one over the limit and ends it with the marker")
    void cut_marksCutText() {
        assertEquals("abc...[truncated]", StoredTextUtil.cut("abcd", 3));
    }

    @Test
    @DisplayName("cut counts code points and never splits a surrogate pair")
    void cut_countsCodePoints() {
        final var emoji = Character.toString(0x1F600);

        assertEquals(emoji.repeat(3), StoredTextUtil.cut(emoji.repeat(3), 3));
        assertEquals(emoji.repeat(3) + "...[truncated]", StoredTextUtil.cut(emoji.repeat(4), 3));
        assertEquals("a" + emoji + "...[truncated]", StoredTextUtil.cut("a" + emoji + emoji, 2));
    }

    @Test
    @DisplayName("cut twice equals cut once, the marker not counted toward the limit")
    void cut_isIdempotent() {
        final var once = StoredTextUtil.cut("abcdef", 3);

        assertEquals(once, StoredTextUtil.cut(once, 3));
    }

    @Test
    @DisplayName("cutBrowserText keeps a text of exactly 2000 code points, as the same instance")
    void cutBrowserText_keepsTextAtTheBound() {
        final var text = "a".repeat(AppConstants.AI_INPUT_MAX_LENGTH);

        assertSame(text, StoredTextUtil.cutBrowserText(text));
    }

    @Test
    @DisplayName("cutBrowserText cuts a text of 2001 code points and ends it with the marker")
    void cutBrowserText_cutsTextOverTheBound() {
        final var text = "a".repeat(AppConstants.AI_INPUT_MAX_LENGTH) + "b";

        assertEquals("a".repeat(AppConstants.AI_INPUT_MAX_LENGTH) + "...[truncated]",
                StoredTextUtil.cutBrowserText(text));
    }

    @Test
    @DisplayName("cutBrowserText answers a null, which only a crafted client sends, with an empty text")
    void cutBrowserText_turnsNullIntoEmptyText() {
        assertEquals("", StoredTextUtil.cutBrowserText(null));
    }

    @Test
    @DisplayName("cutBrowserText never splits a surrogate pair at the bound")
    void cutBrowserText_keepsSurrogatePairWhole() {
        final var emoji = Character.toString(0x1F600);
        final var kept = "a".repeat(AppConstants.AI_INPUT_MAX_LENGTH - 1) + emoji;

        assertEquals(kept + "...[truncated]", StoredTextUtil.cutBrowserText(kept + "b"));
    }
}
