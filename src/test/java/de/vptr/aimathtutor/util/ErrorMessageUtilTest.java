package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class ErrorMessageUtilTest {

    @Mock
    private Response response;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    @DisplayName("Should extract error message from structured JSON response")
    void shouldExtractErrorMessageFromStructuredResponse() {
        // Given
        final String jsonResponse = "{\"message\":\"User not found\",\"status\":404}";
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(404);
        when(response.readEntity(String.class)).thenReturn(jsonResponse);

        // When
        final String result = ErrorMessageUtil.extractErrorMessage(response);

        // Then
        assertEquals("User not found", result);
    }

    @Test
    @DisplayName("Should extract error message from JSON with nested message")
    void shouldExtractErrorMessageFromNestedJson() {
        // Given
        final String jsonResponse = "{\"error\":{\"message\":\"Invalid credentials\"},\"code\":401}";
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(401);
        when(response.readEntity(String.class)).thenReturn(jsonResponse);

        // When
        final String result = ErrorMessageUtil.extractErrorMessage(response);

        // Then
        assertEquals("Invalid credentials", result);
    }

    @Test
    @DisplayName("Should return plain text response when no JSON structure found")
    void shouldReturnPlainTextResponse() {
        // Given
        final String plainTextResponse = "Internal Server Error";
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(500);
        when(response.readEntity(String.class)).thenReturn(plainTextResponse);

        // When
        final String result = ErrorMessageUtil.extractErrorMessage(response);

        // Then
        assertEquals("Internal Server Error", result);
    }

    @Test
    @DisplayName("Should return HTTP status when response has no entity")
    void shouldReturnHttpStatusWhenNoEntity() {
        // Given
        when(response.hasEntity()).thenReturn(false);
        when(response.getStatus()).thenReturn(404);

        // When
        final String result = ErrorMessageUtil.extractErrorMessage(response);

        // Then
        assertEquals("HTTP 404", result);
    }

    @Test
    @DisplayName("Should return HTTP status when response body is empty")
    void shouldReturnHttpStatusWhenEmptyBody() {
        // Given
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(400);
        when(response.readEntity(String.class)).thenReturn("");

        // When
        final String result = ErrorMessageUtil.extractErrorMessage(response);

        // Then
        assertEquals("HTTP 400", result);
    }

    @Test
    @DisplayName("Should return HTTP status when response body is whitespace only")
    void shouldReturnHttpStatusWhenWhitespaceOnly() {
        // Given
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(400);
        when(response.readEntity(String.class)).thenReturn("   \n\t   ");

        // When
        final String result = ErrorMessageUtil.extractErrorMessage(response);

        // Then
        assertEquals("HTTP 400", result);
    }

    @Test
    @DisplayName("Should handle JSON with message containing quotes")
    void shouldHandleMessageWithQuotes() {
        // Given
        final String jsonResponse = "{\"message\":\"Error: \\\"field\\\" is required\"}";
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(400);
        when(response.readEntity(String.class)).thenReturn(jsonResponse);

        // When
        final String result = ErrorMessageUtil.extractErrorMessage(response);

        // Then
        assertEquals("Error: \"field\" is required", result);
    }

    @Test
    @DisplayName("Should return HTTP status when exception occurs during parsing")
    void shouldReturnHttpStatusWhenExceptionOccurs() {
        // Given
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(500);
        when(response.readEntity(String.class)).thenThrow(new RuntimeException("Parse error"));

        // When
        final String result = ErrorMessageUtil.extractErrorMessage(response);

        // Then
        assertEquals("HTTP 500", result);
    }

    @Test
    @DisplayName("Should handle non-error status codes")
    void shouldHandleNonErrorStatusCodes() {
        // Given
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(200);

        // When
        final String result = ErrorMessageUtil.extractErrorMessage(response);

        // Then
        assertEquals("HTTP 200", result);
    }

    @Test
    @DisplayName("Should handle malformed JSON")
    void shouldHandleMalformedJson() {
        // Given
        final String malformedJson = "{\"message\":\"Error message\" invalid json";
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(400);
        when(response.readEntity(String.class)).thenReturn(malformedJson);

        // When
        final String result = ErrorMessageUtil.extractErrorMessage(response);

        // Then
        assertEquals("Error message", result); // The parser extracts the message despite malformed JSON
    }

    @Test
    @DisplayName("Should extract first message when multiple message fields exist")
    void shouldExtractFirstMessageWhenMultipleExist() {
        // Given
        final String jsonResponse = "{\"message\":\"First error\",\"details\":{\"message\":\"Second error\"}}";
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(400);
        when(response.readEntity(String.class)).thenReturn(jsonResponse);

        // When
        final String result = ErrorMessageUtil.extractErrorMessage(response);

        // Then
        assertEquals("First error", result);
    }

    @Test
    @DisplayName("Should handle JSON with message field but no value")
    void shouldHandleMessageFieldWithNoValue() {
        // Given
        final String jsonResponse = "{\"message\":\"\",\"status\":400}";
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(400);
        when(response.readEntity(String.class)).thenReturn(jsonResponse);

        // When
        final String result = ErrorMessageUtil.extractErrorMessage(response);

        // Then
        assertEquals("{\"message\":\"\",\"status\":400}", result);
    }

    @Test
    @DisplayName("Should trim whitespace from extracted message")
    void shouldTrimWhitespaceFromMessage() {
        // Given
        final String jsonResponse = "{\"message\":\"  Error with spaces  \"}";
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(400);
        when(response.readEntity(String.class)).thenReturn(jsonResponse);

        // When
        final String result = ErrorMessageUtil.extractErrorMessage(response);

        // Then
        assertEquals("Error with spaces", result);
    }

    @Test
    @DisplayName("Should return HTTP -1 when response is null")
    void shouldReturnHttpMinusOneWhenResponseIsNull() {
        final String result = ErrorMessageUtil.extractErrorMessage(null);
        assertEquals("HTTP -1", result);
    }

    @Test
    @DisplayName("Should return trimmed body when JSON has no message field")
    void shouldReturnTrimmedBodyWhenJsonHasNoMessageField() {
        final String jsonResponse = "{\"error\":\"bad request\",\"code\":400}";
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(400);
        when(response.readEntity(String.class)).thenReturn(jsonResponse);

        final String result = ErrorMessageUtil.extractErrorMessage(response);

        assertEquals(jsonResponse, result);
    }

    @Test
    @DisplayName("Should return body when nested error object has no message sub-field")
    void shouldReturnBodyWhenNestedErrorHasNoMessageSubField() {
        final String jsonResponse = "{\"error\":{\"code\":404},\"status\":404}";
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(404);
        when(response.readEntity(String.class)).thenReturn(jsonResponse);

        final String result = ErrorMessageUtil.extractErrorMessage(response);

        assertEquals(jsonResponse, result);
    }

    @Test
    @DisplayName("Should return body when nested error.message is non-textual value")
    void shouldReturnBodyWhenNestedErrorMessageIsNonTextual() {
        final String jsonResponse = "{\"error\":{\"message\":123}}";
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(500);
        when(response.readEntity(String.class)).thenReturn(jsonResponse);

        final String result = ErrorMessageUtil.extractErrorMessage(response);

        assertEquals(jsonResponse, result);
    }

    @Test
    @DisplayName("Should return body when JSON parse fails and string is unterminated")
    void shouldReturnBodyWhenStringIsUnterminated() {
        final String malformedJson = "{\"message\": \"unterminated";
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(400);
        when(response.readEntity(String.class)).thenReturn(malformedJson);

        final String result = ErrorMessageUtil.extractErrorMessage(response);

        assertEquals(malformedJson, result);
    }

    @Test
    @DisplayName("Should return body when message value is a non-string JSON literal")
    void shouldReturnBodyWhenMessageValueIsNonStringLiteral() {
        final String jsonResponse = "{\"message\":null}";
        when(response.hasEntity()).thenReturn(true);
        when(response.getStatus()).thenReturn(500);
        when(response.readEntity(String.class)).thenReturn(jsonResponse);

        final String result = ErrorMessageUtil.extractErrorMessage(response);

        assertEquals(jsonResponse, result);
    }
}
