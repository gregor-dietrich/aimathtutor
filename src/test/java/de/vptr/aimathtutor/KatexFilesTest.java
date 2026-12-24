package de.vptr.aimathtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks that the application holds every file {@code js/katex-init.js} makes the browser load: a missing one would
 * only show in the browser, as formulas left as plain text or drawn in the wrong font.
 */
@DisplayName("KaTeX files served by the application")
class KatexFilesTest {

    private static final Pattern COMMENT = Pattern.compile("(?s)/\\*.*?\\*/");
    private static final Pattern VERSION = Pattern.compile("KATEX_VERSION = \"([^\"]+)\"");
    private static final Pattern LOADED_FILE = Pattern.compile("BASE \\+ \"([^\"]+)\"");
    private static final Pattern FONT = Pattern.compile("url\\(([^)]+\\.woff2)\\)");

    private static String read(final String path) throws IOException {
        try (var in = KatexFilesTest.class.getResourceAsStream("/META-INF/resources" + path)) {
            assertNotNull(in, path + " must be on the classpath");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<String> matches(final Pattern pattern, final String text) {
        return pattern.matcher(text).results().map(match -> match.group(1)).toList();
    }

    @Test
    @DisplayName("the script loads KaTeX from the application, and every file and font it needs is there")
    void testLoadedFilesExist() throws IOException {
        final var script = COMMENT.matcher(read("/js/katex-init.js")).replaceAll("");
        assertFalse(script.contains("//cdn.") || script.contains("https:"), "KaTeX must not come from another site");
        final var versions = matches(VERSION, script);
        assertEquals(1, versions.size(), "exactly one KATEX_VERSION expected: " + versions);
        final var base = "/js/katex/" + versions.getFirst() + "/";
        assertTrue(script.contains("BASE = \"/js/katex/\" + KATEX_VERSION + \"/\""), "unexpected BASE");

        final var files = matches(LOADED_FILE, script);
        assertEquals(List.of("katex.min.css", "katex.min.js", "contrib/auto-render.min.js"), files);
        for (final var file : files) {
            assertFalse(read(base + file).isBlank(), file + " must not be empty");
        }

        final var fonts = matches(FONT, read(base + "katex.min.css"));
        assertEquals(20, fonts.size(), "fonts named by the stylesheet");
        for (final var font : fonts) {
            assertFalse(read(base + font).isBlank(), font + " must not be empty");
        }
    }
}
