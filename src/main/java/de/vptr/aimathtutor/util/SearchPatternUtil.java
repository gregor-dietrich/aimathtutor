package de.vptr.aimathtutor.util;

import java.util.regex.Pattern;

import jakarta.annotation.Nullable;

/**
 * Helpers for building safe SQL {@code LIKE} patterns from user-supplied search terms. Escapes the {@code LIKE}
 * wildcard metacharacters ({@code %} and {@code _}) so they are matched literally rather than acting as wildcards.
 *
 * <p>
 * Uses {@code !} as the escape character. The queries that bind these patterns must declare {@code ESCAPE '!'} so the
 * escaping is applied (Hibernate does not enable a {@code LIKE} escape character by default). {@code !} is used instead
 * of the backslash to avoid escape-character ambiguity in JPQL/SQL string literals.
 * </p>
 *
 * <p>
 * Queries must also compare {@code LOWER(column) LIKE LOWER(:param)}, and callers must not lower-case the term in Java:
 * Java and PostgreSQL lower-case some letters differently (a dotted capital I becomes "i" plus a combining dot in Java,
 * a plain "i" in PostgreSQL). The exception is usernames: accounts stored by 4.0.3 to 4.x hold Java's lower case of the
 * typed name, so usernames are also compared with the pattern of the Java-lowercased term
 * ({@code UserRepository.search}, {@code StudentSessionRepository.findFiltered}).
 * </p>
 *
 * <p>
 * Accepted trade: PostgreSQL lower-cases letter by letter, so a word-final capital sigma becomes a medial sigma, not
 * the final one Java writes. A query with a capital sigma at the end of a word therefore does not find that word
 * written in lower case with a final sigma (it finds it written in capitals). Usernames are not affected, because of
 * their second comparison.
 * </p>
 */
public final class SearchPatternUtil {

    /** Escape character used in the generated patterns; queries must declare {@code ESCAPE '!'}. */
    public static final char ESCAPE_CHAR = '!';

    /**
     * White space at either end of a text, with the no-break spaces that {@link String#strip()} keeps. The lookbehind
     * starts a match only at the beginning of a run, so a long run inside a text is not scanned from each position.
     */
    private static final Pattern PADDING = Pattern.compile("^\\s+|(?<!\\s)\\s+$", Pattern.UNICODE_CHARACTER_CLASS);

    private SearchPatternUtil() {
        // Utility class
    }

    /**
     * Trims a search term, no-break spaces included, and turns a blank one into null.
     *
     * @param text
     *            the term as entered, or null
     * @return the trimmed term, or null
     */
    @Nullable
    public static String trimToNull(@Nullable final String text) {
        final var trimmed = text == null ? "" : PADDING.matcher(text).replaceAll("");
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * Escapes the {@code LIKE} metacharacters ({@code !}, {@code %}, {@code _}) in the given term so they are treated
     * literally. The escape character itself is escaped first to avoid double-escaping the escapes added for {@code %}
     * and {@code _}. U+0000 is removed first: PostgreSQL text cannot hold it, so a bound pattern with one fails as a
     * database error, and no stored text has one to find (a term {@code a U+0000 b} searches for {@code ab}).
     *
     * @param term
     *            the raw search term
     * @return the term without U+0000 and with {@code LIKE} metacharacters escaped
     */
    public static String escapeLike(final String term) {
        return term.replace("\0", "").replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    /**
     * Builds a "contains" pattern ({@code %term%}) with the term's {@code LIKE} metacharacters escaped. The surrounding
     * {@code %} wildcards are intentionally left unescaped.
     *
     * @param term
     *            the raw search term, trimmed by the caller but not lower-cased
     * @return a {@code LIKE} pattern matching rows that contain the literal term
     */
    public static String containsPattern(final String term) {
        return "%" + escapeLike(term) + "%";
    }
}
