package de.vptr.aimathtutor.util;

import jakarta.annotation.Nullable;
import jakarta.validation.ValidationException;

/**
 * Checks of user text before it is stored. PostgreSQL text cannot hold U+0000, so refusing it here turns it into a
 * refusal with a message instead of an unexpected database failure.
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
     * Refuses a name longer than its column.
     *
     * @param name
     *            the name to check, may be {@code null}, which passes
     * @param maxLength
     *            the column's length
     * @throws ValidationException
     *             if the name has more than {@code maxLength} characters
     */
    public static void requireNameLength(@Nullable final String name, final int maxLength) {
        if (name != null && name.length() > maxLength) {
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
