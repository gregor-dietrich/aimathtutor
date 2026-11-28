package de.vptr.aimathtutor.util;

import jakarta.annotation.Nullable;

/**
 * Makes values safe to embed in a plain-text log line.
 * <p>
 * The console and file logs are plain text, so a value holding a line break could forge a log line. find-sec-bugs
 * treats {@link #safe(Object)} as encoding CR and LF ({@code findsecbugs-taint.txt}).
 */
public final class LogUtil {

    private LogUtil() {
        // Utility class
    }

    /**
     * Renders a value for a log message with its line breaks escaped.
     *
     * @param value
     *            the value to log, may be null
     * @return the value's string form with CR, LF, NEL and the Unicode line and paragraph separators written as
     *         escapes, or {@code "null"}
     */
    public static String safe(@Nullable final Object value) {
        final var text = String.valueOf(value);
        final var out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            final var c = text.charAt(i);
            switch (c) {
                case '\r' -> out.append("\\r");
                case '\n' -> out.append("\\n");
                case '\u0085', '\u2028', '\u2029' -> out.append(String.format("\\u%04x", (int) c));
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
