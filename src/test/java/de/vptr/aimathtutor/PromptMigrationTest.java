package de.vptr.aimathtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.service.ai.AiConfigKeys;
import de.vptr.aimathtutor.service.ai.AiConfigService;
import de.vptr.aimathtutor.util.AppConstants;

@DisplayName("V3 rewrites seeded AI settings only while they still hold V1's seed, and deletes only openai.temperature")
class PromptMigrationTest {

    private static final String MIGRATIONS = "src/main/resources/db/migration/";

    // Unrolled and possessive, so a long literal does not recurse once per character
    private static final String SQL_TEXT = "'([^']*+(?:''[^']*+)*+)'";

    private static final Pattern V3_UPDATE = Pattern.compile("UPDATE ai_config\\s+SET config_value = " + SQL_TEXT
            + ", version = version \\+ 1\\s+WHERE config_key = 'ai\\.prompt\\.math\\.tutoring\\.postfix'"
            + "\\s+AND config_value = " + SQL_TEXT + ";");

    private static final Pattern KEYED_UPDATE = Pattern.compile("UPDATE\\s+ai_config\\s+SET\\s+config_value\\s*=\\s*"
            + SQL_TEXT + "\\s*,\\s*version\\s*=\\s*version\\s*\\+\\s*1\\s+WHERE\\s+config_key\\s*=\\s*" + SQL_TEXT
            + "\\s+AND\\s+config_value\\s*=\\s*" + SQL_TEXT + "\\s*;");

    private static final Pattern ANY_UPDATE = Pattern.compile("(?i)\\bUPDATE\\s+ai_config\\b");

    private static final Pattern DELETE = Pattern.compile("(?i)DELETE\\s+FROM\\s+ai_config\\b[^;]*+;");

    private static final String PROMPT_KEY = "ai.prompt.math.tutoring.postfix";

    private static final String V3 = "V3__drop_comment_session_index.sql";

    private static final String V1 = "V1__baseline.sql";

    @Test
    @DisplayName("The UPDATE sets the current default, and matches only V1's seed, so an edited prompt keeps its text")
    void updateSetsTheDefaultOnlyOverTheSeed() throws IOException {
        final var update = find(V3_UPDATE, V3);

        assertEquals(AppConstants.PROMPT_MATH_TUTORING_POSTFIX, unquote(update.group(1)));
        assertEquals(v1Seed(PROMPT_KEY), unquote(update.group(2)));
    }

    @Test
    @DisplayName("The OpenAI UPDATEs set the code's defaults, and match only V1's seeds")
    void openAiUpdatesSetTheDefaultsOnlyOverTheSeeds() throws IOException {
        final var sql = Files.readString(Path.of(MIGRATIONS + V3));
        // The prompt UPDATE and the two OpenAI ones: a statement the patterns miss fails here, not silently
        assertEquals(3, ANY_UPDATE.matcher(sql).results().count());
        final var updates = new HashMap<String, MatchResult>();
        final var matcher = KEYED_UPDATE.matcher(sql);
        while (matcher.find()) {
            assertNull(updates.put(unquote(matcher.group(2)), matcher.toMatchResult()), "a key is updated twice");
        }

        // The prompt UPDATE has the same shape; the first test pins it
        assertNotNull(updates.remove(PROMPT_KEY), "the prompt UPDATE is not matched");
        assertEquals(Set.of(AiConfigKeys.OPENAI_MODEL, AiConfigKeys.OPENAI_MAX_TOKENS), updates.keySet());
        for (final var entry : updates.entrySet()) {
            final var key = entry.getKey();
            assertEquals(AiConfigService.defaultValue(key), unquote(entry.getValue().group(1)), key);
            assertEquals(v1Seed(key), unquote(entry.getValue().group(3)), key);
        }
    }

    @Test
    @DisplayName("The only DELETE in V3 removes the openai.temperature row, and nothing else")
    void onlyTheOpenAiTemperatureIsDeleted() throws IOException {
        final var matcher = DELETE.matcher(Files.readString(Path.of(MIGRATIONS + V3)));
        final var deletes = new ArrayList<String>();
        while (matcher.find()) {
            deletes.add(matcher.group().replaceAll("\\s+", " "));
        }

        assertEquals(List.of("DELETE FROM ai_config WHERE config_key = 'openai.temperature';"), deletes);
    }

    private static String v1Seed(final String key) throws IOException {
        return unquote(find(Pattern.compile("'" + Pattern.quote(key) + "', " + SQL_TEXT), V1).group(1));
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
