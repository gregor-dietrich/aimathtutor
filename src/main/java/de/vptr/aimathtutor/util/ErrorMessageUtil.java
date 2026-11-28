package de.vptr.aimathtutor.util;

import jakarta.annotation.Nullable;
import jakarta.ws.rs.core.Response;

import org.jboss.logging.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Utility class for extracting error messages from HTTP responses.
 */
public final class ErrorMessageUtil {

    private ErrorMessageUtil() {
    }

    private static final Logger LOG = Logger.getLogger(ErrorMessageUtil.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /**
     * Extracts error message from HTTP response body. Attempts to parse structured error response, falls back to status
     * text.
     */
    public static String extractErrorMessage(@Nullable final Response response) {
        final int status = response != null ? response.getStatus() : -1;
        try {
            if (response == null) {
                return "HTTP " + status;
            }
            if (response.hasEntity() && status >= 400) {
                final String responseBody = response.readEntity(String.class);
                if (responseBody != null && !responseBody.isBlank()) {
                    return messageFromBody(responseBody.trim());
                }
            }
        } catch (final Exception e) {
            LOG.warnf(e, "Failed to extract error message from HTTP %s response", status);
        }

        return "HTTP " + status;
    }

    /** The message of a JSON error body, found by parsing it or else by regex; any other body is returned as is. */
    private static String messageFromBody(final String trimmed) {
        if (!trimmed.startsWith("{")) {
            return trimmed;
        }
        JsonNode root = null;
        try {
            root = OBJECT_MAPPER.readTree(trimmed);
            final String msg = findMessageNode(root);
            if (msg != null && !msg.isEmpty()) {
                return msg;
            }
        } catch (final Exception e) {
            LOG.debugf(e, "JSON parse failed for error response, trying regex fallback");
        }
        final String regexMsg = extractMessageWithRegex(trimmed, root);
        return regexMsg != null ? regexMsg : trimmed;
    }

    @Nullable
    private static String findMessageNode(final JsonNode root) {
        if (root == null) {
            return null;
        }
        // Check top-level message
        if (root.has("message") && root.get("message").isTextual()) {
            return root.get("message").asText().trim();
        }
        // Check nested error.message
        if (root.has("error") && root.get("error").isObject() && root.get("error").has("message")
                && root.get("error").get("message").isTextual()) {
            return root.get("error").get("message").asText().trim();
        }
        return null;
    }

    @Nullable
    private static String extractMessageWithRegex(final String responseBody, @Nullable final JsonNode alreadyParsed) {
        final String parsedMsg =
                alreadyParsed != null ? findMessageNode(alreadyParsed) : parseAndFindMessage(responseBody);
        if (parsedMsg != null && !parsedMsg.isEmpty()) {
            return parsedMsg;
        }
        return scanMessageField(responseBody);
    }

    @Nullable
    private static String parseAndFindMessage(final String responseBody) {
        try {
            return findMessageNode(OBJECT_MAPPER.readTree(responseBody));
        } catch (final Exception ignored) {
            // Not valid JSON, fall through to regex
            return null;
        }
    }

    /** Reads the string value that follows the first {@code "message"} key, without parsing the rest of the body. */
    @Nullable
    private static String scanMessageField(final String responseBody) {
        final int keyStart = responseBody.indexOf("\"message\"");
        if (keyStart == -1) {
            return null;
        }
        final int colonPos = responseBody.indexOf(":", keyStart);
        if (colonPos == -1) {
            return null;
        }
        var messageStart = colonPos + 1;
        while (messageStart < responseBody.length() && Character.isWhitespace(responseBody.charAt(messageStart))) {
            messageStart++;
        }
        if (messageStart >= responseBody.length() || responseBody.charAt(messageStart) != '"') {
            return null;
        }
        final int messageEnd = closingQuoteIndex(responseBody, messageStart + 1);
        if (messageEnd >= responseBody.length()) {
            return null;
        }
        final String trimmed = responseBody.substring(messageStart + 1, messageEnd).trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** Index of the first unescaped quote at or after {@code from}, or the body's length when there is none. */
    private static int closingQuoteIndex(final String responseBody, final int from) {
        int index = from;
        boolean escaped = false;
        while (index < responseBody.length()) {
            final char ch = responseBody.charAt(index);
            if (ch == '"' && !escaped) {
                break;
            }
            escaped = ch == '\\' && !escaped;
            index++;
        }
        return index;
    }
}
