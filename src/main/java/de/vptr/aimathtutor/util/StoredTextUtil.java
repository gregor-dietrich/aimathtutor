package de.vptr.aimathtutor.util;

import jakarta.annotation.Nullable;
import jakarta.validation.ValidationException;

/**
 * Checks and cleans user text before it is stored. PostgreSQL text cannot hold U+0000, so refusing it here turns it
 * into a refusal with a message instead of an unexpected database failure.
 */
public final class StoredTextUtil {

    private StoredTextUtil() {
        // Utility class
    }

    /**
     * Refuses a text that holds U+0000.
     *
     * @param text
     *            the text to check, may be {@code null}, which passes
     * @throws ValidationException
     *             with {@link AppConstants#NUL_CHARACTER_MESSAGE} if the text holds U+0000
     */
    public static void requireNoNul(@Nullable final String text) {
        if (text != null && text.indexOf('\0') >= 0) {
            throw new ValidationException(AppConstants.NUL_CHARACTER_MESSAGE);
        }
    }

    /**
     * Refuses a name that cannot be stored: one that displays as blank, holds U+0000 or is longer than its column, in
     * that order.
     *
     * @param name
     *            the name to check, may be {@code null}, which displays as blank
     * @param blankMessage
     *            the refusal's message for a name that displays as blank
     * @param maxLength
     *            the column's length in characters (code points)
     * @throws ValidationException
     *             with {@code blankMessage} if the name displays as blank, otherwise as {@link #requireNoNul(String)}
     *             and {@link #requireNameLength(String, int)} do
     */
    public static void requireStorableName(@Nullable final String name, final String blankMessage,
            final int maxLength) {
        if (VisibleTextUtil.displaysAsBlank(name)) {
            throw new ValidationException(blankMessage);
        }
        requireNoNul(name);
        requireNameLength(name, maxLength);
    }

    /**
     * Refuses a name longer than its column.
     *
     * @param name
     *            the name to check, may be {@code null}, which passes
     * @param maxLength
     *            the column's length in characters (code points)
     * @throws ValidationException
     *             if the name has more than {@code maxLength} characters (code points, as PostgreSQL counts a
     *             {@code VARCHAR})
     */
    public static void requireNameLength(@Nullable final String name, final int maxLength) {
        if (name != null && name.codePointCount(0, name.length()) > maxLength) {
            throw new ValidationException("Name must be at most " + maxLength + " characters");
        }
    }

    /**
     * Removes every U+0000 from a text, for stored copies that have no user to show a refusal to.
     *
     * @param text
     *            the text to clean, may be {@code null}
     * @return {@code null} for {@code null}, otherwise the text without U+0000
     */
    @Nullable
    public static String withoutNul(@Nullable final String text) {
        return text != null ? text.replace("\0", "") : null;
    }
}
