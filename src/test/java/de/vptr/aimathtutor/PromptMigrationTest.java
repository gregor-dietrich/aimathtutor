package de.vptr.aimathtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.util.AppConstants;

@DisplayName("V3 rewrites the seeded math-tutoring prompt only while it still holds the seed")
class PromptMigrationTest {

    private static final String MIGRATIONS = "src/main/resources/db/migration/";

    // Unrolled and possessive, so a long literal does not recurse once per character
    private static final String SQL_TEXT = "'([^']*+(?:''[^']*+)*+)'";

    private static final Pattern V3_UPDATE = Pattern.compile("UPDATE ai_config\\s+SET config_value = " + SQL_TEXT
            + ", version = version \\+ 1\\s+WHERE config_key = 'ai\\.prompt\\.math\\.tutoring\\.postfix'"
            + "\\s+AND config_value = " + SQL_TEXT + ";");

    private static final Pattern V1_SEED = Pattern.compile("'ai\\.prompt\\.math\\.tutoring\\.postfix', " + SQL_TEXT);

    @Test
    @DisplayName("The UPDATE sets the current default, and matches only V1's seed, so an edited prompt keeps its text")
    void updateSetsTheDefaultOnlyOverTheSeed() throws IOException {
        final var update = find(V3_UPDATE, "V3__drop_comment_session_index.sql");

        assertEquals(AppConstants.PROMPT_MATH_TUTORING_POSTFIX, unquote(update.group(1)));
        assertEquals(unquote(find(V1_SEED, "V1__baseline.sql").group(1)), unquote(update.group(2)));
    }

    private static MatchResult find(final Pattern statement, final String migration) throws IOException {
        final var matcher = statement.matcher(Files.readString(Path.of(MIGRATIONS + migration)));
        assertTrue(matcher.find(), migration + " has no statement matching " + statement);
        return matcher.toMatchResult();
    }

    private static String unquote(final String sqlText) {
        return sqlText.replace("''", "'");
    }
}
