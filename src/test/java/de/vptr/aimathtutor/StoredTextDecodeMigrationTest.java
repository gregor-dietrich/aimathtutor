package de.vptr.aimathtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.stream.Stream;

import javax.sql.DataSource;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import de.vptr.aimathtutor.util.UlidUtil;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Runs the stored-text decode section of V3 over lesson names, exercise content and comment content holding what the
 * HTML sanitizer used to store, and reads the texts back.
 */
@QuarkusTest
@DisplayName("V3 stored text decode")
class StoredTextDecodeMigrationTest {

    private static final String MIGRATION = "db/migration/V3__drop_comment_session_index.sql";
    private static final String MARKER =
            "-- Stored text: decode the HTML encoding the lesson, exercise and comment services stored it in.";

    @Inject
    DataSource dataSource;

    private static String cp(final int codePoint) {
        return Character.toString(codePoint);
    }

    private static Arguments of(final String stored, final String expected) {
        return Arguments.of(stored, expected);
    }

    static Stream<Arguments> encodedTexts() {
        return Stream.of(of("A &amp; B", "A & B"), of("a &lt; b &gt; c", "a < b > c"),
                of("x" + cp(0xB2) + " &#43; y &#61; 1", "x" + cp(0xB2) + " + y = 1"),
                of("&#34;q&#34; &#39;s&#39; &#64; &#96;", "\"q\" 's' @ " + cp(0x60)),
                of("x&#x2260;y", "x" + cp(0x2260) + "y"), of("Emoji &#x1f600;", "Emoji " + cp(0x1F600)),
                of("&#x1f9d1;" + cp(0x200D) + "&#x1f3eb;", cp(0x1F9D1) + cp(0x200D) + cp(0x1F3EB)),
                of("{<!-- -->{x}}", "{{x}}"), of("a{<!-- -->", "a{"), of("&amp;lt;", "&lt;"),
                of("&amp;#x41;", "&#x41;"));
    }

    private static String decodeSection() throws IOException {
        try (var in = Thread.currentThread().getContextClassLoader().getResourceAsStream(MIGRATION)) {
            final var sql = new String(Objects.requireNonNull(in).readAllBytes(), StandardCharsets.UTF_8);
            final int start = sql.indexOf(MARKER);
            assertTrue(start >= 0, "V3 must contain the decode section");
            return sql.substring(start);
        }
    }

    /** A decoded column and the rows it is read from. */
    private enum Target {
        LESSON("lessons", "name"), EXERCISE("exercises", "content"), COMMENT("comments", "content");

        private final String table;
        private final String column;

        Target(final String table, final String column) {
            this.table = table;
            this.column = column;
        }
    }

    private record Stored(String text, @Nullable LocalDateTime lastEdit) {
    }

    /** The rows of one lesson, its exercise and the exercise's comment, keyed by the public IDs they were given. */
    private record Rows(String lesson, String exercise, String comment) {

        String publicId(final Target target) {
            return switch (target) {
                case LESSON -> this.lesson;
                case EXERCISE -> this.exercise;
                case COMMENT -> this.comment;
            };
        }
    }

    /** Inserts a lesson, an exercise under it and a comment on that exercise, all holding the same text. */
    private static Rows insert(final Connection connection, final String text) throws SQLException {
        final var rows = new Rows(UlidUtil.generate(), UlidUtil.generate(), UlidUtil.generate());
        try (var ps = connection.prepareStatement("INSERT INTO lessons (public_id, name) VALUES (?, ?)")) {
            ps.setString(1, rows.lesson());
            ps.setString(2, text);
            ps.executeUpdate();
        }
        try (var ps = connection.prepareStatement("INSERT INTO exercises (public_id, title, content, lesson_id) "
                + "SELECT ?, 'Title', ?, id FROM lessons WHERE public_id = ?")) {
            ps.setString(1, rows.exercise());
            ps.setString(2, text);
            ps.setString(3, rows.lesson());
            ps.executeUpdate();
        }
        try (var ps = connection.prepareStatement("INSERT INTO comments (public_id, content, exercise_id, user_id) "
                + "SELECT ?, ?, e.id, (SELECT MIN(id) FROM users) FROM exercises e WHERE e.public_id = ?")) {
            ps.setString(1, rows.comment());
            ps.setString(2, text);
            ps.setString(3, rows.exercise());
            ps.executeUpdate();
        }
        return rows;
    }

    private static Stored read(final Connection connection, final Target target, final String publicId)
            throws SQLException {
        try (var ps = connection.prepareStatement(
                "SELECT " + target.column + ", last_edit FROM " + target.table + " WHERE public_id = ?")) {
            ps.setString(1, publicId);
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new AssertionError("no " + target.table + " row " + publicId);
                }
                return new Stored(rs.getString(1), rs.getObject(2, LocalDateTime.class));
            }
        }
    }

    private static void runDecode(final Connection connection) throws SQLException, IOException {
        try (var statement = connection.createStatement()) {
            statement.execute(decodeSection());
        }
    }

    @ParameterizedTest
    @MethodSource("encodedTexts")
    @TestTransaction
    @DisplayName("decodes a stored text once, in all three columns")
    void testDecode(final String stored, final String expected) throws SQLException, IOException {
        try (var connection = this.dataSource.getConnection()) {
            final var rows = insert(connection, stored);
            runDecode(connection);
            for (final var target : Target.values()) {
                assertEquals(expected, read(connection, target, rows.publicId(target)).text(), target.name());
            }
        }
    }

    @Test
    @TestTransaction
    @DisplayName("leaves last_edit alone, decoded or not, and the triggers work again afterwards")
    void testLastEditStaysNullAndTriggersAreBack() throws SQLException, IOException {
        try (var connection = this.dataSource.getConnection()) {
            final var plain = insert(connection, "Algebra");
            final var encoded = insert(connection, "A &amp; B");
            runDecode(connection);

            for (final var target : Target.values()) {
                final var untouched = read(connection, target, plain.publicId(target));
                assertEquals("Algebra", untouched.text(), target.name());
                assertNull(untouched.lastEdit(), target.name());

                final var decoded = read(connection, target, encoded.publicId(target));
                assertEquals("A & B", decoded.text(), target.name());
                assertNull(decoded.lastEdit(), "the decode is not an edit: " + target.name());

                try (var ps = connection.prepareStatement(
                        "UPDATE " + target.table + " SET " + target.column + " = ? WHERE public_id = ?")) {
                    ps.setString(1, "Changed");
                    ps.setString(2, plain.publicId(target));
                    ps.executeUpdate();
                }
                assertNotNull(read(connection, target, plain.publicId(target)).lastEdit(),
                        "the last_edit trigger is enabled again: " + target.name());
            }
        }
    }

    @Test
    @TestTransaction
    @DisplayName("the decode section leaves no function behind")
    void testNoFunctionLeft() throws SQLException, IOException {
        try (var connection = this.dataSource.getConnection()) {
            runDecode(connection);
            try (var statement = connection.createStatement();
                    var rs = statement
                            .executeQuery("SELECT count(*) FROM pg_proc WHERE proname = 'decode_sanitized_html'")) {
                if (!rs.next()) {
                    throw new AssertionError("count returned no row");
                }
                assertEquals(0, rs.getInt(1));
            }
        }
    }
}
