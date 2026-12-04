package de.vptr.aimathtutor.dto;

import java.util.List;
import java.util.Set;

import jakarta.annotation.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Response DTO for OpenAI Chat Completions API Based on OpenAI REST API specification
 */
public class OpenAiResponseDto {

    private static final String FINISH_STOP = "stop";
    private static final String FINISH_LENGTH = "length";
    /** Finish reasons whose text is shown; any other non-null value is refused. */
    private static final Set<String> ACCEPTED_FINISH_REASONS = Set.of(FINISH_STOP, FINISH_LENGTH);

    @Nullable
    public List<Choice> choices;

    /**
     * Represents a choice in the OpenAI response.
     */
    public static class Choice {
        @Nullable
        public Message message;
        @Nullable
        @JsonProperty("finish_reason")
        public String finishReason;
    }

    /**
     * Represents a message in the OpenAI response.
     */
    public static class Message {
        @Nullable
        public String content;
    }

    /**
     * Extract the text content from the first choice
     */
    @Nullable
    public String getTextContent() {
        if (this.choices == null || this.choices.isEmpty()) {
            return null;
        }

        final var choice = this.choices.get(0);
        if (choice.message == null || choice.message.content == null) {
            return null;
        }

        return choice.message.content;
    }

    /**
     * Returns the finish reason of the first choice.
     *
     * @return the finish reason, or {@code null} if there is no choice or it names none.
     */
    @Nullable
    public String getFinishReason() {
        if (this.choices == null || this.choices.isEmpty()) {
            return null;
        }
        return this.choices.get(0).finishReason;
    }

    /** Whether the reply was cut off at the token limit ({@code "length"}). */
    public boolean isTruncated() {
        return FINISH_LENGTH.equals(this.getFinishReason());
    }

    /**
     * Whether the reply stopped for a reason other than {@code "stop"} or {@code "length"}, such as
     * {@code "content_filter"}, {@code "tool_calls"} or a value OpenAI adds later. A missing reason is not refused.
     */
    public boolean isRefused() {
        final var reason = this.getFinishReason();
        return reason != null && !ACCEPTED_FINISH_REASONS.contains(reason);
    }
}
