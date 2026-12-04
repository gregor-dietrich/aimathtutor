package de.vptr.aimathtutor.dto;

import java.util.List;
import java.util.Set;

import jakarta.annotation.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Response DTO for Google AI API Based on Google REST API specification
 */
public class GoogleResponseDto {

    /** Finish reasons whose text is shown; any other non-null value is refused. */
    private static final Set<String> ACCEPTED_FINISH_REASONS =
            Set.of("STOP", "MAX_TOKENS", "CONTINUATION", "FINISH_REASON_UNSPECIFIED");

    @Nullable
    public List<Candidate> candidates;

    /**
     * Represents a candidate in the Google response.
     */
    public static class Candidate {
        @Nullable
        public Content content;
        @Nullable
        @JsonProperty("finishReason")
        public String finishReason;
    }

    /**
     * Represents content in the Google response.
     */
    public static class Content {
        @Nullable
        public List<Part> parts;
    }

    /**
     * Represents a part in the Google response content. Models with thinking mode return parts where
     * {@code thought=true} containing reasoning that should not be shown to users. Only parts where {@code thought} is
     * absent or {@code false} contain the actual response text.
     */
    public static class Part {
        @Nullable
        public String text;
        @Nullable
        public Boolean thought;
    }

    /**
     * Extract the text content from the first candidate, skipping thought/reasoning parts. Models with thinking mode
     * return parts where {@code thought=true} containing internal reasoning that should not be shown to students. Only
     * parts where {@code thought} is absent or {@code false} contain the actual response text.
     */
    @Nullable
    public String getTextContent() {
        if (this.candidates == null || this.candidates.isEmpty()) {
            return null;
        }

        final var candidate = this.candidates.get(0);
        if (candidate == null || candidate.content == null || candidate.content.parts == null) {
            return null;
        }

        for (final var part : candidate.content.parts) {
            if (part != null && isAnswerText(part)) {
                return part.text;
            }
        }

        return null;
    }

    /** Whether the part is not a thought and holds non-blank text. */
    private static boolean isAnswerText(final Part part) {
        return !Boolean.TRUE.equals(part.thought) && part.text != null && !part.text.isBlank();
    }

    /**
     * Whether the reply was cut off at the token limit (Google reports {@code "MAX_TOKENS"}, or {@code "CONTINUATION"}
     * for a reply that stopped at it and can be continued).
     */
    public boolean isTruncated() {
        final var reason = this.getFinishReason();
        return "MAX_TOKENS".equals(reason) || "CONTINUATION".equals(reason);
    }

    /**
     * Whether the reply stopped for a reason other than {@code STOP}, {@code MAX_TOKENS}, {@code CONTINUATION} or
     * {@code FINISH_REASON_UNSPECIFIED}, such as a safety or policy stop or a value Google adds later. A missing reason
     * is not refused.
     */
    public boolean isRefused() {
        final var reason = this.getFinishReason();
        return reason != null && !ACCEPTED_FINISH_REASONS.contains(reason);
    }

    /**
     * Returns the finish reason of the first candidate.
     *
     * @return the finish reason, or {@code null} if there is no candidate or it names none.
     */
    @Nullable
    public String getFinishReason() {
        if (this.candidates == null || this.candidates.isEmpty()) {
            return null;
        }
        return this.candidates.get(0).finishReason;
    }
}
