package de.vptr.aimathtutor.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import jakarta.annotation.Nullable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("GoogleResponseDto")
class GoogleResponseDtoTest {

    private static GoogleResponseDto.Part part(@Nullable final String text, @Nullable final Boolean thought) {
        final var part = new GoogleResponseDto.Part();
        part.text = text;
        part.thought = thought;
        return part;
    }

    private static GoogleResponseDto responseWith(final List<GoogleResponseDto.Part> parts) {
        final var content = new GoogleResponseDto.Content();
        content.parts = parts;
        final var candidate = new GoogleResponseDto.Candidate();
        candidate.content = content;
        final var response = new GoogleResponseDto();
        response.candidates = List.of(candidate);
        return response;
    }

    @Test
    @DisplayName("getTextContent skips a thought part in favour of a later answer part")
    void getTextContentSkipsThoughtPart() {
        final var response = responseWith(List.of(part("reasoning", true), part("answer", null)));
        assertEquals("answer", response.getTextContent());
    }

    @Test
    @DisplayName("getTextContent returns the text of a part whose thought flag is false")
    void getTextContentKeepsExplicitNonThought() {
        assertEquals("answer", responseWith(List.of(part("answer", false))).getTextContent());
    }

    @Test
    @DisplayName("getTextContent skips null parts and parts with null or blank text")
    void getTextContentSkipsNullAndBlankParts() {
        final var parts = new ArrayList<GoogleResponseDto.Part>();
        parts.add(null);
        parts.add(part(null, null));
        parts.add(part("   ", null));
        parts.add(part("answer", null));
        assertEquals("answer", responseWith(parts).getTextContent());
    }

    @Test
    @DisplayName("getTextContent returns null when only thought or blank parts exist")
    void getTextContentReturnsNullWithoutAnswerPart() {
        assertNull(responseWith(List.of(part("reasoning", true), part(" ", null))).getTextContent());
    }

    @Test
    @DisplayName("getTextContent returns null for an empty parts list and for missing levels")
    void getTextContentReturnsNullForMissingLevels() {
        assertNull(responseWith(List.of()).getTextContent());
        assertNull(new GoogleResponseDto().getTextContent());

        final var response = new GoogleResponseDto();
        response.candidates = List.of();
        assertNull(response.getTextContent());

        final var noContent = new GoogleResponseDto();
        noContent.candidates = List.of(new GoogleResponseDto.Candidate());
        assertNull(noContent.getTextContent());

        final var noParts = new GoogleResponseDto();
        final var candidate = new GoogleResponseDto.Candidate();
        candidate.content = new GoogleResponseDto.Content();
        noParts.candidates = List.of(candidate);
        assertNull(noParts.getTextContent());
    }

    private static GoogleResponseDto withFinishReason(@Nullable final String finishReason) {
        final var candidate = new GoogleResponseDto.Candidate();
        candidate.finishReason = finishReason;
        final var response = new GoogleResponseDto();
        response.candidates = List.of(candidate);
        return response;
    }

    @ParameterizedTest
    @ValueSource(strings = { "FINISH_REASON_UNSPECIFIED", "STOP", "MAX_TOKENS", "SAFETY", "RECITATION", "LANGUAGE",
            "OTHER", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII", "MALFORMED_FUNCTION_CALL", "IMAGE_SAFETY",
            "IMAGE_PROHIBITED_CONTENT", "IMAGE_OTHER", "NO_IMAGE", "IMAGE_RECITATION", "UNEXPECTED_TOOL_CALL",
            "TOO_MANY_TOOL_CALLS", "MISSING_THOUGHT_SIGNATURE", "MALFORMED_RESPONSE", "ESCALATION",
            "PUP_LIMITED_DISABLED", "CONTINUATION", "SOMETHING_NEW" })
    @DisplayName("isRefused and isTruncated classify each finish reason, an unknown one included")
    void classifiesFinishReason(final String reason) {
        final var shown = Set.of("FINISH_REASON_UNSPECIFIED", "STOP", "MAX_TOKENS", "CONTINUATION");
        final var response = withFinishReason(reason);
        assertEquals(reason, response.getFinishReason());
        assertEquals(!shown.contains(reason), response.isRefused(), reason);
        assertEquals(Set.of("MAX_TOKENS", "CONTINUATION").contains(reason), response.isTruncated(), reason);
    }

    @Test
    @DisplayName("A missing finish reason, or no candidate, is neither refused nor truncated")
    void missingFinishReasonPasses() {
        final var noCandidates = new GoogleResponseDto();
        noCandidates.candidates = List.of();
        for (final var response : List.of(withFinishReason(null), new GoogleResponseDto(), noCandidates)) {
            assertNull(response.getFinishReason());
            assertFalse(response.isRefused());
            assertFalse(response.isTruncated());
        }
    }
}
