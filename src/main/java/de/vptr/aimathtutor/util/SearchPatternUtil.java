package de.vptr.aimathtutor.util;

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
 * a plain "i" in PostgreSQL). The exception is usernames, which are stored in Java's lower case, so they are also
 * compared with the Java-lowercased pattern ({@code UserRepository.search},
 * {@code StudentSessionRepository.searchByUserOrExerciseTerm}).
 * </p>
 *
 * <p>
 * Accepted trade: PostgreSQL lower-cases letter by letter, so a word-final capital sigma becomes a medial sigma, not
 * the final one Java writes. An all-capitals query ending in a capital sigma therefore does not find lower-case text
 * ending in a final sigma (it finds text written in capitals). Usernames are not affected, because of their second
 * comparison.
 * </p>
 */
public final class SearchPatternUtil {

    /** Escape character used in the generated patterns; queries must declare {@code ESCAPE '!'}. */
    public static final char ESCAPE_CHAR = '!';

    private SearchPatternUtil() {
        // Utility class
    }

    /**
     * Escapes the {@code LIKE} metacharacters ({@code !}, {@code %}, {@code _}) in the given term so they are treated
     * literally. The escape character itself is escaped first to avoid double-escaping the escapes added for {@code %}
     * and {@code _}.
     *
     * @param term
     *            the raw search term
     * @return the term with {@code LIKE} metacharacters escaped
     */
    public static String escapeLike(final String term) {
        return term.replace("!", "!!").replace("%", "!%").replace("_", "!_");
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
