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
}
