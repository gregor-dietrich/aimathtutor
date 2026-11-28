package de.vptr.aimathtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Reads a Dockerfile the way {@code scripts/check_base_images.py} does: only bytes BuildKit and the script cannot read
 * differently, one FROM that is the first instruction, and no parser directive.
 */
@DisplayName("Dockerfiles pin the same Temurin 25 version, each by digest")
class TemurinBasePinTest {

    private static final Path ALPINE = Path.of("src/main/docker/Dockerfile.alpine");

    private static final Path UBUNTU = Path.of("src/main/docker/Dockerfile.ubuntu");

    private static final String DIGEST = "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private static final String GOOD_FROM = "FROM eclipse-temurin:25.0.1_9-jre-alpine@" + DIGEST;

    private static final Pattern DIRECTIVE = Pattern.compile("^[ \\t]*#[ \\t]*[A-Za-z][A-Za-z0-9_-]*[ \\t]*=.*");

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

    @ParameterizedTest
    @ValueSource(ints = { 0x0C, 0x0B, 0x85, 0x2028, 0x2029 })
    @DisplayName("A second FROM behind a whitespace BuildKit trims is refused as a byte")
    void testVersion_refusesHiddenFrom(final int codePoint) {
        final var space = Character.toString(codePoint);
        final var message = refusal(bytes(GOOD_FROM + "\n" + space + "FROM busybox:1.36\n"));
        assertTrue(message.contains("Dockerfile") && message.contains("line 2"), message);
    }

    @Test
    @DisplayName("A carriage return is refused with its hex value and line")
    void testVersion_refusesCarriageReturn() {
        final var message = refusal(bytes(GOOD_FROM + "\r\n"));
        assertTrue(message.contains("0x0d") && message.contains("line 1"), message);
    }

    @ParameterizedTest
    @ValueSource(strings = { "# syntax=docker/dockerfile:1@" + DIGEST + "\n",
            "\uFEFF# syntax=docker/dockerfile:1@" + DIGEST + "\n", "#escape=`\n", "  # check=skip=all\n" })
    @DisplayName("A parser directive on the first line is refused")
    void testVersion_refusesDirective(final String directive) {
        assertTrue(refusal(bytes(directive + GOOD_FROM + "\n")).contains("parser directive"));
    }

    @Test
    @DisplayName("An instruction before the FROM is refused")
    void testVersion_refusesInstructionBeforeFrom() {
        assertTrue(refusal(bytes("ARG X=1\n" + GOOD_FROM + "\n")).contains("first instruction"));
    }

    @Test
    @DisplayName("Two FROMs are refused")
    void testVersion_refusesTwoFroms() {
        assertTrue(refusal(bytes(GOOD_FROM + "\n" + GOOD_FROM + "\n")).contains("exactly one FROM"));
    }

    @Test
    @DisplayName("A FROM that is not a Java 25 Temurin pin is refused")
    void testVersion_refusesOtherReference() {
        assertTrue(refusal(bytes("FROM eclipse-temurin:21.0.1_9-jre-alpine@" + DIGEST + "\n")).contains("Dependabot"));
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
                throw new AssertionError(String.format(
                        "%s has byte 0x%02x on line %d: only tab, LF and printable ASCII are allowed", name, b, line));
            }
            line += b == '\n' ? 1 : 0;
        }
        return new String(content, start, content.length - start, StandardCharsets.US_ASCII).split("\n", -1);
    }

    /** Returns the pinned Temurin version, or throws an {@link AssertionError} saying which rule the file breaks. */
    private static String version(final String name, final byte[] content) {
        final var lines = asciiLines(name, content);
        if (DIRECTIVE.matcher(lines[0]).matches()) {
            throw new AssertionError(name + " must not start with a parser directive: " + lines[0].strip());
        }
        final var froms = Arrays.stream(lines).filter(l -> FROM_LINE.matcher(l).matches()).map(String::strip).toList();
        assertEquals(1, froms.size(), name + " must have exactly one FROM instruction");
        final var first = Arrays.stream(lines).map(String::strip).filter(l -> !l.isEmpty() && l.charAt(0) != '#')
                .findFirst().orElse("");
        assertEquals(froms.get(0), first, name + " FROM must be the first instruction");
        final var form = FROM_FORM.matcher(froms.get(0));
        if (!form.matches()) {
            throw new AssertionError(name + " FROM must be FROM <reference> [AS <name>]: " + froms.get(0));
        }
        final var pin = TEMURIN_REFERENCE.matcher(form.group("reference"));
        if (!pin.matches()) {
            throw new AssertionError(
                    name + " FROM must be exactly eclipse-temurin:<Java 25 version>_<build>-jre-<distro>"
                            + "@sha256:<64 hex digits>,"
                            + " <distro> in letters only: Dependabot reads a release number there as a build number");
        }
        return pin.group(1);
    }
}
