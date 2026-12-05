package de.vptr.aimathtutor.util;

import java.util.Locale;
import java.util.function.Supplier;

/** Runs test code under another JVM default locale. */
public final class TestDefaultLocale {

    private TestDefaultLocale() {
        // Utility class
    }

    /**
     * Runs the body with the given default locale, then restores the previous default and its display and format
     * categories. Setting the default also sets both categories, so restoring the default alone would overwrite a
     * category the JVM started with set apart.
     *
     * @param <T>
     *            the body's result type
     * @param locale
     *            the default locale for the body
     * @param body
     *            the code to run
     * @return the body's result
     */
    public static <T> T call(final Locale locale, final Supplier<T> body) {
        final var previous = Locale.getDefault();
        final var previousDisplay = Locale.getDefault(Locale.Category.DISPLAY);
        final var previousFormat = Locale.getDefault(Locale.Category.FORMAT);
        Locale.setDefault(locale);
        try {
            return body.get();
        } finally {
            Locale.setDefault(previous);
            Locale.setDefault(Locale.Category.DISPLAY, previousDisplay);
            Locale.setDefault(Locale.Category.FORMAT, previousFormat);
        }
    }
}
