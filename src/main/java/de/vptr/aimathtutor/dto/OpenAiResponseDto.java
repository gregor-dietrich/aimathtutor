package de.vptr.aimathtutor.dto;

import java.util.List;

import jakarta.annotation.Nullable;

/**
 * Response DTO for OpenAI Chat Completions API Based on OpenAI REST API specification
 */
public class OpenAiResponseDto {

    @Nullable
    public List<Choice> choices;

    /**
     * Represents a choice in the OpenAI response.
     */
    public static class Choice {
        @Nullable
        public Message message;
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
}
