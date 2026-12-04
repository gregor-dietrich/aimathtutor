package de.vptr.aimathtutor.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import jakarta.annotation.Nullable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("OpenAiResponseDto")
class OpenAiResponseDtoTest {

    private static OpenAiResponseDto withFinishReason(@Nullable final String finishReason) {
        final var choice = new OpenAiResponseDto.Choice();
        choice.finishReason = finishReason;
        final var response = new OpenAiResponseDto();
        response.choices = List.of(choice);
        return response;
    }

    @ParameterizedTest
    @ValueSource(strings = { "stop", "length", "content_filter", "tool_calls", "function_call", "something_new" })
    @DisplayName("isRefused and isTruncated classify each finish reason, an unknown one included")
    void classifiesFinishReason(final String reason) {
        final var response = withFinishReason(reason);
        assertEquals(reason, response.getFinishReason());
        assertEquals(!"stop".equals(reason) && !"length".equals(reason), response.isRefused(), reason);
        assertEquals("length".equals(reason), response.isTruncated(), reason);
    }

    @Test
    @DisplayName("A missing finish reason, no choices or an empty list is neither refused nor truncated")
    void missingFinishReasonPasses() {
        final var emptyList = new OpenAiResponseDto();
        emptyList.choices = List.of();
        for (final var response : List.of(withFinishReason(null), new OpenAiResponseDto(), emptyList)) {
            assertNull(response.getFinishReason());
            assertFalse(response.isRefused());
            assertFalse(response.isTruncated());
        }
    }
}
