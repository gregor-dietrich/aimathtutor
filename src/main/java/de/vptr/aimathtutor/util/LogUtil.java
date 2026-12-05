package de.vptr.aimathtutor.util;

import java.util.Locale;
import java.util.Objects;

import jakarta.annotation.Nullable;

/**
 * Makes values safe to embed in a plain-text log line.
 * <p>
 * The console and file logs are plain text, so a value holding a line break or another control character could forge or
 * overwrite a log line. {@link #safe(Object)} escapes them. find-sec-bugs treats it as encoding CR and LF
 * ({@code findsecbugs-taint.txt}). The escaping is not reversible: a value that already holds a backslash and an
 * {@code n} logs the same as one holding a line feed.
 */
public final class LogUtil {

    private static final char LINE_SEPARATOR = (char) 0x2028;
    private static final char PARAGRAPH_SEPARATOR = (char) 0x2029;

    private LogUtil() {
        // Utility class
    }

    /**
     * Renders a value for a log message with its line breaks and other control characters escaped.
     *
     * @param value
     *            the value to log, may be null
     * @return the value's string form (the same instance when nothing needs escaping) with CR and LF written as
     *         {@code \r} and {@code \n}, and every other control character except TAB, plus the Unicode line and
     *         paragraph separators, written as {@code \}{@code uXXXX} escapes; {@code "null"} for null
     */
    public static String safe(@Nullable final Object value) {
        final var text = Objects.requireNonNullElse(String.valueOf(value), "null");
        var first = 0;
        while (first < text.length() && !needsEscape(text.charAt(first))) {
            first++;
        }
        if (first == text.length()) {
            return text;
        }
        final var out = new StringBuilder(text.length() + 16).append(text, 0, first);
        for (var i = first; i < text.length(); i++) {
            final var c = text.charAt(i);
            switch (c) {
                case '\r' -> out.append("\\r");
                case '\n' -> out.append("\\n");
                default -> {
                    if (needsEscape(c)) {
                        out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    private static boolean needsEscape(final char c) {
        return c != '\t' && (Character.isISOControl(c) || c == LINE_SEPARATOR || c == PARAGRAPH_SEPARATOR);
    }
}
