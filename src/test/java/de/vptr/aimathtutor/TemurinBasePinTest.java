package de.vptr.aimathtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Reads a Dockerfile as {@code scripts/check_base_images.py} does: only tab, LF and printable ASCII after an optional
 * BOM, no {@code #!} line or parser directive first, and one FROM that is the first instruction.
 */
@DisplayName("Dockerfiles pin the same Temurin 25 version, each by digest")
class TemurinBasePinTest {

    private static final Path ALPINE = Path.of("src/main/docker/Dockerfile.alpine");

    private static final Path UBUNTU = Path.of("src/main/docker/Dockerfile.ubuntu");

    private static final String DIGEST = "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private static final String GOOD_FROM = "FROM eclipse-temurin:25.0.1_9-jre-alpine@" + DIGEST;

    private static final Pattern SHEBANG_OR_DIRECTIVE =
            Pattern.compile("^[ \\t]*#(?:!|[ \\t]*[A-Za-z][A-Za-z0-9_-]*[ \\t]*=).*");

    private static final Pattern FROM_LINE = Pattern.compile("(?i)^[ \\t]*FROM\\b.*");

    private static final Pattern FROM_FORM =
            Pattern.compile("(?i:FROM)[ \\t]+(?<reference>\\S+)(?:[ \\t]+(?i:AS)[ \\t]+\\S+)?");

    private static final Pattern TEMURIN_REFERENCE =
            Pattern.compile("eclipse-temurin:(25(?:\\.\\d+)*_\\d+)-jre-[a-z]+@sha256:[a-f0-9]{64}");

    @Test
    @DisplayName("Both Dockerfiles use the same Temurin version")
    void testTemurinBasePinsMatch() throws IOException {
        assertEquals(version(ALPINE.toString(), Files.readAllBytes(ALPINE)),
                version(UBUNTU.toString(), Files.readAllBytes(UBUNTU)),
                "Both Dockerfiles must use the same Temurin version");
    }

    @Test
    @DisplayName("A pinned FROM is accepted, with a byte order mark before it")
    void testVersion_acceptsGoodFrom() {
        assertEquals("25.0.1_9", version("Dockerfile", bytes("####\n" + GOOD_FROM + "\nRUN true\n")));
        assertEquals("25.0.1_9", version("Dockerfile", bytes("\uFEFF" + GOOD_FROM + "\n")));
    }

    @ParameterizedTest
    @ValueSource(strings = { "from eclipse-temurin:25.0.1_9-jre-alpine@" + DIGEST + " as base",
            "FROM\teclipse-temurin:25.0.1_9-jre-alpine@" + DIGEST + "\tAS\tbase" })
    @DisplayName("AS <name> is accepted, with any keyword case and tab separators")
    void testVersion_acceptsStageName(final String from) {
        assertEquals("25.0.1_9", version("Dockerfile", bytes(from + "\n")));
    }

    /** Code points 0x0C, 0x0B, 0x85, 0x2028 and 0x2029, each with the lead byte of its UTF-8 form. */
    @ParameterizedTest
    @CsvSource({ "12, 0c", "11, 0b", "133, c2", "8232, e2", "8233, e2" })
    @DisplayName("A second FROM behind a whitespace BuildKit trims is refused as a byte")
    void testVersion_refusesHiddenFrom(final int codePoint, final String lead) {
        final var space = Character.toString(codePoint);
        final var message = refusal(bytes(GOOD_FROM + "\n" + space + "FROM busybox:1.36\n"));
        assertTrue(message.contains("Dockerfile") && message.contains("byte 0x" + lead) && message.contains("line 2"),
                message);
    }

    @Test
    @DisplayName("A carriage return is refused with its hex value and line")
    void testVersion_refusesCarriageReturn() {
        final var message = refusal(bytes(GOOD_FROM + "\r\n"));
        assertTrue(message.contains("0x0d") && message.contains("line 1"), message);
    }

    @Test
    @DisplayName("A second byte order mark is refused as the byte 0xef")
    void testVersion_refusesSecondByteOrderMark() {
        final var message = refusal(bytes("\uFEFF\uFEFF" + GOOD_FROM + "\n"));
        assertTrue(message.contains("byte 0xef") && message.contains("line 1"), message);
    }

    @ParameterizedTest
    @ValueSource(strings = { "# syntax=docker/dockerfile:1@" + DIGEST + "\n",
            "\uFEFF# syntax=docker/dockerfile:1@" + DIGEST + "\n", "#escape=`\n", "  # check=skip=all\n",
            "#syntax = x\n" })
    @DisplayName("A parser directive on the first line is refused")
    void testVersion_refusesDirective(final String directive) {
        final var message = refusal(bytes(directive + GOOD_FROM + "\n"));
        assertTrue(message.contains("parser directive"), message);
    }

    @ParameterizedTest
    @ValueSource(strings = { "#!x\n# syntax=docker/dockerfile:1@" + DIGEST + "\n", "#!x\n# escape=`\n", "#!x\n",
            "\uFEFF#!x\n" })
    @DisplayName("A #! first line is refused, as BuildKit reads directives after it")
    void testVersion_refusesShebangLine(final String first) {
        final var message = refusal(bytes(first + GOOD_FROM + "\n"));
        assertTrue(message.contains("#! line or parser directive"), message);
    }

    @Test
    @DisplayName("An instruction before the FROM is refused")
    void testVersion_refusesInstructionBeforeFrom() {
        final var message = refusal(bytes("ARG X=1\n" + GOOD_FROM + "\n"));
        assertTrue(message.contains("first instruction"), message);
    }

    @Test
    @DisplayName("A first line that is neither a directive nor an instruction is refused")
    void testVersion_refusesSlashSlashSyntaxLine() {
        final var message = refusal(bytes("// syntax=docker/dockerfile:1\n" + GOOD_FROM + "\n"));
        assertTrue(message.contains("first instruction"), message);
    }

    @Test
    @DisplayName("Two FROMs are refused, a tab-led one included")
    void testVersion_refusesTwoFroms() {
        final var message = refusal(bytes(GOOD_FROM + "\n" + GOOD_FROM + "\n"));
        assertTrue(message.contains("exactly one FROM"), message);
        final var tabbed = refusal(bytes(GOOD_FROM + "\n\t" + GOOD_FROM + "\n"));
        assertTrue(tabbed.contains("exactly one FROM"), tabbed);
    }

    @Test
    @DisplayName("A FROM whose image is on a continued line after the pinned one is refused as a second FROM")
    void testVersion_refusesContinuedFromAfterPinnedFrom() {
        final var message = refusal(bytes(GOOD_FROM + "\nFROM\\\n busybox:1.36\n"));
        assertTrue(message.contains("exactly one FROM"), message);
    }

    @Test
    @DisplayName("An empty file is refused for lacking a FROM")
    void testVersion_refusesEmptyFile() {
        final var message = refusal(new byte[0]);
        assertTrue(message.contains("exactly one FROM"), message);
    }

    @ParameterizedTest
    @ValueSource(strings = { "FROM", "FROM --platform=linux/amd64 eclipse-temurin:25.0.1_9-jre-alpine@" + DIGEST,
            GOOD_FROM + " AS a b" })
    @DisplayName("A FROM that is not FROM <reference> [AS <name>] is refused")
    void testVersion_refusesOtherFromForm(final String from) {
        final var message = refusal(bytes(from + "\n"));
        assertTrue(message.contains("FROM <reference> [AS <name>]"), message);
    }

    @Test
    @DisplayName("A FROM that is not a Java 25 Temurin pin is refused")
    void testVersion_refusesOtherReference() {
        final var message = refusal(bytes("FROM eclipse-temurin:21.0.1_9-jre-alpine@" + DIGEST + "\n"));
        assertTrue(message.contains("Dependabot"), message);
    }

    private static byte[] bytes(final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String refusal(final byte[] content) {
        final var message = assertThrows(AssertionError.class, () -> version("Dockerfile", content)).getMessage();
        return message == null ? "" : message;
    }

    /** Returns the file's lines once its bytes pass: one optional BOM stripped, then tab, LF and printable ASCII. */
    private static String[] asciiLines(final String name, final byte[] content) {
        final var bom = content.length >= 3 && content[0] == (byte) 0xEF && content[1] == (byte) 0xBB
                && content[2] == (byte) 0xBF;
        final var start = bom ? 3 : 0;
        var line = 1;
        for (var i = start; i < content.length; i++) {
            final var b = content[i] & 0xFF;
            if (b != '\t' && b != '\n' && (b < 0x20 || b > 0x7E)) {
                throw new AssertionError(String.format(Locale.ROOT,
                        "%s has byte 0x%02x on line %d: only tab, LF and printable ASCII are allowed", name, b, line));
            }
            line += b == '\n' ? 1 : 0;
        }
        return new String(content, start, content.length - start, StandardCharsets.US_ASCII).split("\n", -1);
    }

    /** Returns the pinned Temurin version, or throws an {@link AssertionError} saying which rule the file breaks. */
    private static String version(final String name, final byte[] content) {
        final var lines = asciiLines(name, content);
        assertFalse(SHEBANG_OR_DIRECTIVE.matcher(lines[0]).matches(),
                name + " must not start with a #! line or parser directive: " + lines[0].strip());
        final var froms = Arrays.stream(lines).filter(l -> FROM_LINE.matcher(l).matches()).map(String::strip).toList();
        assertEquals(1, froms.size(), name + " must have exactly one FROM instruction");
        final var first = Arrays.stream(lines).map(String::strip).filter(l -> !l.isEmpty() && l.charAt(0) != '#')
                .findFirst().orElse("");
        assertEquals(froms.get(0), first, name + " FROM must be the first instruction");
        final var form = FROM_FORM.matcher(froms.get(0));
        assertTrue(form.matches(), name + " FROM must be FROM <reference> [AS <name>]: " + froms.get(0));
        final var pin = TEMURIN_REFERENCE.matcher(form.group("reference"));
        assertTrue(pin.matches(),
                name + " FROM must be exactly eclipse-temurin:<Java 25 version>_<build>-jre-<distro>"
                        + "@sha256:<64 hex digits>,"
                        + " <distro> in letters only: Dependabot reads a release number there as a build number");
        return pin.group(1);
    }
}
