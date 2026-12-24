package de.vptr.aimathtutor.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.stream.Stream;

import jakarta.annotation.Nullable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** The text component of the admin filter records. */
class FilterTextTest {

    /** Puts a text into a filter and reads it back. */
    @FunctionalInterface
    interface TextOf {
        @Nullable
        String of(@Nullable String text);
    }

    static Stream<Named<TextOf>> filters() {
        return Stream.of(Named.of("ExerciseFilter", text -> new ExerciseFilter(text, null, null, null, false).text()),
                Named.of("ActivityFilter", text -> new ActivityFilter(text, null, null).text()),
                Named.of("UserGroupFilter", text -> new UserGroupFilter(text, null).name()),
                Named.of("CommentFilter", text -> new CommentFilter(text, null, null, null, null, null, 0).text()));
    }

    @ParameterizedTest
    @MethodSource("filters")
    @DisplayName("A null or blank text sets no condition, and a padded one is trimmed")
    void testText(final TextOf filter) {
        assertNull(filter.of(null));
        for (final var blank : List.of("", "   ", "\t\n", "\u3000", "\u00a0")) {
            assertNull(filter.of(blank));
        }
        assertEquals("two \u00a0words", filter.of("\u00a0\u2003two \u00a0words\u202f\n"));
    }
}
