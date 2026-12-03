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
 * Runs the lesson-name decode section of V3 over rows holding what the HTML sanitizer used to store, and reads the
 * names back.
 */
@QuarkusTest
@DisplayName("V3 lesson name decode")
class LessonNameDecodeMigrationTest {

    private static final String MIGRATION = "db/migration/V3__drop_comment_session_index.sql";
    private static final String MARKER = "-- Lesson names: decode the HTML encoding the lesson service stored them in.";

    @Inject
    DataSource dataSource;

    private static String cp(final int codePoint) {
        return Character.toString(codePoint);
    }

    private static Arguments of(final String stored, final String expected) {
        return Arguments.of(stored, expected);
    }

    static Stream<Arguments> encodedNames() {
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

    private record Stored(String name, @Nullable LocalDateTime lastEdit) {
    }

    private static void insert(final Connection connection, final String publicId, final String name)
            throws SQLException {
        try (var ps = connection.prepareStatement("INSERT INTO lessons (public_id, name) VALUES (?, ?)")) {
            ps.setString(1, publicId);
            ps.setString(2, name);
            ps.executeUpdate();
        }
    }

    private static Stored read(final Connection connection, final String publicId) throws SQLException {
        try (var ps = connection.prepareStatement("SELECT name, last_edit FROM lessons WHERE public_id = ?")) {
            ps.setString(1, publicId);
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new AssertionError("no lesson " + publicId);
                }
                return new Stored(rs.getString(1), rs.getObject(2, LocalDateTime.class));
            }
        }
    }

    private void runDecode(final Connection connection) throws SQLException, IOException {
        try (var statement = connection.createStatement()) {
            statement.execute(decodeSection());
        }
    }

    @ParameterizedTest
    @MethodSource("encodedNames")
    @TestTransaction
    @DisplayName("decodes a stored name once")
    void testDecode(final String stored, final String expected) throws SQLException, IOException {
        final var publicId = UlidUtil.generate();
        try (var connection = this.dataSource.getConnection()) {
            insert(connection, publicId, stored);
            runDecode(connection);
            assertEquals(expected, read(connection, publicId).name());
        }
    }

    @Test
    @TestTransaction
    @DisplayName("leaves a name without an entity and its last_edit alone")
    void testUntouchedNameKeepsLastEdit() throws SQLException, IOException {
        final var publicId = UlidUtil.generate();
        final var encodedId = UlidUtil.generate();
        try (var connection = this.dataSource.getConnection()) {
            insert(connection, publicId, "Algebra");
            insert(connection, encodedId, "A &amp; B");
            runDecode(connection);

            final var untouched = read(connection, publicId);
            assertEquals("Algebra", untouched.name());
            assertNull(untouched.lastEdit());

            final var changed = read(connection, encodedId);
            assertEquals("A & B", changed.name());
            assertNotNull(changed.lastEdit(), "a decoded row is stamped by the last_edit trigger");
        }
    }
}
