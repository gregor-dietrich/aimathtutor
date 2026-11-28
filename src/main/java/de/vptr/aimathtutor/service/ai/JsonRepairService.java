package de.vptr.aimathtutor.service.ai;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Locale;
import java.util.regex.Pattern;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;

import de.vptr.aimathtutor.dto.AiFeedbackDto;
import de.vptr.aimathtutor.util.LogUtil;

/**
 * Service for parsing, repairing, and sanitizing AI provider JSON responses.
 */
@ApplicationScoped
public class JsonRepairService {

    private static final Logger LOG = Logger.getLogger(JsonRepairService.class);

    // Smart quote characters for stripping from AI responses
    // Using constants avoids checkstyle's AvoidEscapedUnicodeCharacters warning
    private static final String LEFT_DOUBLE_QUOTE = "\u201C"; // "
    private static final String RIGHT_DOUBLE_QUOTE = "\u201D"; // "
    private static final String LEFT_SINGLE_QUOTE = "\u2018"; // '
    private static final String RIGHT_SINGLE_QUOTE = "\u2019"; // '

    @Inject
    ObjectMapper objectMapper;

    /**
     * Parses AI provider's JSON response into AIFeedbackDto. Falls back to extracting message if JSON parsing fails.
     *
     * @param jsonResponse
     *            the raw JSON response from the AI provider
     * @return parsed feedback DTO
     */
    public AiFeedbackDto parseFeedbackFromJson(final String jsonResponse) {
        if (jsonResponse == null) {
            throw new IllegalArgumentException("jsonResponse cannot be null");
        }
        try {
            // Try to extract JSON from response (AI provider might wrap it in markdown)
            // and to repair truncated JSON (missing closing braces/brackets)
            final var json = this.repairTruncatedJson(stripMarkdownFence(jsonResponse.trim()));

            // Parse JSON to AIFeedbackDto
            final var feedback = this.objectMapper.readValue(json, AiFeedbackDto.class);
            feedback.clampConfidence();

            // Set timestamp
            feedback.timestamp = LocalDateTime.now(ZoneId.systemDefault());

            LOG.debug("Successfully parsed AI provider response as JSON");
            return feedback;

        } catch (final IOException e) {
            if (looksLikeTruncatedFeedback(jsonResponse.trim())) {
                LOG.warn("Failed to parse AI provider response as JSON, creating simple feedback", e);

                // Fallback: try to extract the message field from truncated JSON
                final var feedback = this.extractFeedbackFromTruncatedResponse(jsonResponse);
                feedback.confidence = 0.7;
                return feedback;
            } else {
                final int length = jsonResponse.length();
                final String hash = Integer.toHexString(jsonResponse.hashCode());
                LOG.warnf("Malformed AI response from provider. length=%d, hash=%s", length, hash);
                return AiFeedbackDto.error("The AI provider returned an invalid response. Please try again.");
            }
        }
    }

    /** Removes a leading {@code ```json} or {@code ```} marker and a trailing {@code ```} marker, then trims. */
    private static String stripMarkdownFence(final String trimmedResponse) {
        var json = trimmedResponse;
        if (json.startsWith("```json")) {
            json = json.substring(7);
        }
        if (json.startsWith("```")) {
            json = json.substring(3);
        }
        if (json.endsWith("```")) {
            json = json.substring(0, json.length() - 3);
        }
        return json.trim();
    }

    private static boolean looksLikeTruncatedFeedback(final String trimmed) {
        return trimmed.startsWith("{") && !trimmed.contains("<")
                && (trimmed.contains("\"message\"") || trimmed.endsWith(","));
    }

    /**
     * Attempts to repair truncated JSON by adding missing closing braces and brackets. This handles cases where Ollama
     * runs out of tokens mid-response.
     *
     * @param json
     *            the potentially truncated JSON string
     * @return repaired JSON string
     */
    public String repairTruncatedJson(final String json) {
        if (json == null || json.isEmpty()) {
            return json;
        }

        // Count opening and closing braces/brackets
        final var scan = new BracketScan();
        for (int i = 0; i < json.length(); ++i) {
            scan.accept(json.charAt(i));
        }
        final int openBraces = scan.openBraces;
        final int openBrackets = scan.openBrackets;

        // If unbalanced, try to repair
        if (openBraces > 0 || openBrackets > 0) {
            LOG.debugf("Attempting to repair truncated JSON: %s open braces, %s open brackets", openBraces,
                    openBrackets);

            final var repaired = new StringBuilder(json);

            // Close any open string
            if (scan.inString) {
                repaired.append('"');
            }

            // Close open brackets first (they're usually inside braces)
            for (int i = 0; i < openBrackets; ++i) {
                repaired.append(']');
            }

            // Then close open braces
            for (int i = 0; i < openBraces; ++i) {
                repaired.append('}');
            }

            return repaired.toString();
        }

        return json;
    }

    /** Running count of unclosed braces and brackets outside strings, as {@link #repairTruncatedJson} scans. */
    private static final class BracketScan {
        private int openBraces;
        private int openBrackets;
        private boolean inString;
        // Whether the previous character is an unescaped backslash. This correctly handles consecutive
        // backslashes (e.g., \\" is escaped backslash + quote)
        private boolean prevCharIsEscape;

        void accept(final char c) {
            // Track string state (ignore escaped quotes)
            if (c == '"' && !this.prevCharIsEscape) {
                this.inString = !this.inString;
            } else if (!this.inString) {
                this.countBracket(c);
            }
            // A backslash is only an escape if it's not itself escaped
            this.prevCharIsEscape = c == '\\' && !this.prevCharIsEscape;
        }

        private void countBracket(final char c) {
            switch (c) {
                case '{' -> this.openBraces++;
                case '}' -> this.openBraces--;
                case '[' -> this.openBrackets++;
                case ']' -> this.openBrackets--;
                default -> {
                    // not a bracket
                }
            }
        }
    }

    /**
     * Extracts feedback from a truncated or malformed AI response. Tries to salvage the message field if present.
     *
     * @param response
     *            the raw AI response string
     * @return feedback DTO extracted from the response
     */
    public AiFeedbackDto extractFeedbackFromTruncatedResponse(final String response) {
        if (response == null || response.isEmpty()) {
            return AiFeedbackDto.hint("I'm having trouble analyzing that step. Try another action!");
        }

        // Try to extract the "message" field using regex
        // Pattern handles escaped quotes within the value: matches
        // non-quote/non-backslash chars OR escape sequences
        final var messagePattern =
                Pattern.compile("\"message\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"", Pattern.CASE_INSENSITIVE);
        final var matcher = messagePattern.matcher(response);

        if (matcher.find()) {
            final String extractedMessage = this.unescapeJsonString(matcher.group(1));
            LOG.debugf("Extracted message from truncated response: %s", LogUtil.safe(extractedMessage));

            // Try to determine the type
            // Pattern handles escaped quotes within the value: matches
            // non-quote/non-backslash chars OR escape sequences
            final var typePattern =
                    Pattern.compile("\"type\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"", Pattern.CASE_INSENSITIVE);
            final var typeMatcher = typePattern.matcher(response);

            final AiFeedbackDto feedback;
            if (typeMatcher.find()) {
                final String type = typeMatcher.group(1).toUpperCase(Locale.ROOT);
                feedback = switch (type) {
                    case "CORRECTIVE" -> AiFeedbackDto.corrective(extractedMessage);
                    case "HINT" -> AiFeedbackDto.hint(extractedMessage);
                    case "SUGGESTION" -> AiFeedbackDto.suggestion(extractedMessage);
                    default -> AiFeedbackDto.positive(extractedMessage);
                };
            } else {
                feedback = AiFeedbackDto.positive(extractedMessage);
            }

            return feedback;
        }

        // If we can't extract anything useful, return a generic response
        LOG.debug("Could not extract message from response, using generic feedback");
        return AiFeedbackDto.hint("Keep going! Try your next step.");
    }

    /**
     * Unescapes common JSON string escape sequences.
     *
     * @param text
     *            The JSON-escaped text
     * @return The text with escape sequences replaced by actual characters
     */
    @Nullable
    private String unescapeJsonString(final String text) {
        if (text == null) {
            return null;
        }
        return text.replace("\\\"", "\"").replace("\\\\", "\\").replace("\\n", "\n").replace("\\r", "\r").replace("\\t",
                "\t");
    }

    /**
     * Strips matching leading and trailing quotation marks from a string. Only removes quotes if they wrap the entire
     * string (both start and end match). Handles both double quotes (") and smart quotes.
     *
     * @param input
     *            The text to process
     * @return The text with quotation marks removed, or the original text if null
     */
    public String stripQuotationMarks(final String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }

        var text = input.trim();

        // Remove matching quotation marks (only if both start and end match)
        // Handles: "text", "text" (smart double), 'text' (smart single)
        // Length check (> 1) prevents StringIndexOutOfBoundsException for single-char
        // strings
        while (text.length() > 1 && isWrappedInQuotes(text)) {
            text = text.substring(1, text.length() - 1).trim();
        }

        return text;
    }

    private static boolean isWrappedInQuotes(final String text) {
        return (text.startsWith("\"") && text.endsWith("\""))
                || (text.startsWith(LEFT_DOUBLE_QUOTE) && text.endsWith(RIGHT_DOUBLE_QUOTE))
                || (text.startsWith(LEFT_SINGLE_QUOTE) && text.endsWith(RIGHT_SINGLE_QUOTE));
    }
}
