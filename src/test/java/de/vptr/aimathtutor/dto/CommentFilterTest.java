package de.vptr.aimathtutor.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import jakarta.annotation.Nullable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class CommentFilterTest {

    private static CommentFilter withText(@Nullable final String text) {
        return new CommentFilter(text, null, null, null, null, null, 0);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", "   ", "\t\n" })
    @DisplayName("A null or blank text sets no condition")
    void testText_blankBecomesNull(@Nullable final String text) {
        assertNull(withText(text).text());
    }

    @Test
    @DisplayName("A padded text is trimmed")
    void testText_paddedIsTrimmed() {
        assertEquals("two  words", withText(" \u2003two  words\n").text());
    }
}
