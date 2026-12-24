package de.vptr.aimathtutor.dto;

import java.util.List;

/**
 * A listing that holds at most a fixed number of entries, and says whether more matched.
 *
 * @param items
 *            the entries, copied on construction
 * @param cut
 *            whether entries were left out
 */
public record LimitedList<T>(List<T> items, boolean cut) {

    public LimitedList {
        items = List.copyOf(items);
    }

    /**
     * Cuts a result to the limit.
     *
     * @param read
     *            the entries, queried with a maximum of {@code limit + 1}
     * @param limit
     *            the most entries to keep
     * @return the first {@code limit} entries, marked as cut when there were more
     */
    public static <T> LimitedList<T> of(final List<T> read, final int limit) {
        final var cut = read.size() > limit;
        return new LimitedList<>(cut ? read.subList(0, limit) : read, cut);
    }
}
