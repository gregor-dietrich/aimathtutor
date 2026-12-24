package de.vptr.aimathtutor.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LimitedListTest {

    @ParameterizedTest
    @CsvSource({ "1, 1, false", "2, 2, false", "3, 2, true" })
    @DisplayName("Entries above the limit are left out and reported")
    void testOf(final int read, final int kept, final boolean cut) {
        final var entries = List.of("a", "b", "c").subList(0, read);

        assertEquals(new LimitedList<>(entries.subList(0, kept), cut), LimitedList.of(entries, 2));
    }
}
