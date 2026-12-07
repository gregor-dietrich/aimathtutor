package de.vptr.aimathtutor.util;

import java.util.Objects;

import jakarta.annotation.Nullable;
import jakarta.validation.ValidationException;

/**
 * Checks and cleans user text before it is stored. PostgreSQL text cannot hold U+0000, so refusing it here turns it
 * into a refusal with a message instead of an unexpected database failure. {@link #cut(String, int)} also cuts the copy
 * of a text that goes into a prompt or a log line, which is never stored, and {@link #cutBrowserText(String)} a math
 * action's texts, a chat question and a custom problem's expression before a view keeps them.
 */
public final class StoredTextUtil {

    private static final String TRUNCATION_MARKER = "...[truncated]";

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
     * Cuts a text to a number of code points (never inside a surrogate pair) and ends a cut text with
     * {@code ...[truncated]}. The marker is not counted toward {@code maxLength}, so cutting a cut text changes
     * nothing.
     *
     * @param text
     *            the text to cut, may be {@code null}
     * @param maxLength
     *            the number of code points to keep
     * @return {@code null} for {@code null}, the text itself if it has at most {@code maxLength} code points, otherwise
     *         its first {@code maxLength} code points followed by the marker
     */
    @Nullable
    public static String cut(@Nullable final String text, final int maxLength) {
        if (text == null) {
            return null;
        }
        final var prefix = prefix(text, maxLength);
        return prefix.length() == text.length() ? text : prefix + TRUNCATION_MARKER;
    }

    /**
     * A text a browser sent, as the server keeps it: cut to {@link AppConstants#AI_INPUT_MAX_LENGTH} code points, with
     * {@code ...[truncated]} ending a cut text (see {@link #cut(String, int)}).
     *
     * @param text
     *            the text the browser sent; {@code null} only from a crafted client
     * @return the text itself if it is within the bound, an empty text for {@code null}, otherwise its first code
     *         points followed by the marker
     */
    public static String cutBrowserText(@Nullable final String text) {
        return Objects.requireNonNullElse(cut(text, AppConstants.AI_INPUT_MAX_LENGTH), "");
    }

    /**
     * The first code points of a text, never cut inside a surrogate pair.
     *
     * @param text
     *            the text
     * @param maxLength
     *            the number of code points to keep
     * @return the text itself if it has at most {@code maxLength} code points, otherwise its first {@code maxLength}
     *         code points
     */
    public static String prefix(final String text, final int maxLength) {
        return text.codePointCount(0, text.length()) <= maxLength ? text
                : text.substring(0, text.offsetByCodePoints(0, maxLength));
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
