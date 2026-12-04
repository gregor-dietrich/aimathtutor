package de.vptr.aimathtutor.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.vptr.aimathtutor.dto.OllamaResponseDto;
import de.vptr.aimathtutor.exception.NonRetryableProviderException;
import de.vptr.aimathtutor.exception.ProviderException;
import de.vptr.aimathtutor.util.RetryAnnotationVerifier;
import de.vptr.aimathtutor.util.TestLogCapture;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class OllamaServiceTest extends AbstractJaxRsAiServiceTest {

    @Inject
    OllamaService ollamaService;

    @Override
    protected void setupClient() {
        when(this.mockBuilder.get()).thenReturn(this.mockResponse);
        this.ollamaService.setClient(this.mockClient);
    }

    private void stubSuccessResponse() {
        when(this.mockResponse.getStatus()).thenReturn(200);

        final var ollamaResponse = new OllamaResponseDto();
        ollamaResponse.response = "Ollama response";
        ollamaResponse.done = true;

        when(this.mockResponse.readEntity(OllamaResponseDto.class)).thenReturn(ollamaResponse);
    }

    @Test
    @DisplayName("generateContent should return content on success")
    void testGenerateContentSuccess() {
        this.stubSuccessResponse();

        final String result = this.ollamaService.generateContent("Test prompt");
        assertEquals("Ollama response", result);
    }

    @Test
    @DisplayName("generateContent should succeed on a bare virtual thread without a request context")
    void testGenerateContentWithoutRequestContext() {
        this.stubSuccessResponse();

        assertEquals("Ollama response",
                callOnBareVirtualThread(() -> this.ollamaService.generateContent("Test prompt")));
    }

    @Test
    @DisplayName("generateContent should throw exception on HTTP error")
    void testGenerateContentHttpError() {
        when(this.mockResponse.getStatus()).thenReturn(500);
        when(this.mockResponse.readEntity(String.class)).thenReturn("Internal Server Error");

        assertThrowsExactly(ProviderException.class, () -> this.ollamaService.generateContent("Test prompt"));
    }

    @ParameterizedTest
    @ValueSource(ints = { 400, 401, 403, 404 })
    @DisplayName("generateContent should preserve permanent HTTP failures")
    void testGenerateContentPermanentHttpError(final int status) {
        this.assertPermanentHttpFailure(status, () -> this.ollamaService.generateContent("Test prompt"));
    }

    @Test
    @DisplayName("Should abort retries for permanent Ollama failures")
    void generateContentShouldHaveRetryAnnotation() throws NoSuchMethodException {
        RetryAnnotationVerifier.verifyRetryAnnotation(OllamaService.class, "generateContent", String.class);
    }

    @Test
    @DisplayName("isAvailable should return true when server responds with 200")
    void testIsAvailableSuccess() {
        when(this.mockResponse.getStatus()).thenReturn(200);
        assertTrue(this.ollamaService.isAvailable());
    }

    @Test
    @DisplayName("Should expose model name from config (default llama3.2:3b)")
    void shouldReturnConfiguredModel() {
        final String model = this.ollamaService.getModel();
        assertNotNull(model);
        assertEquals("llama3.2:3b", model);
    }

    @Test
    @DisplayName("Should report a configuration state via isConfigured")
    void shouldReportConfigurationState() {
        // isConfigured calls isAvailable, which uses mockClient
        when(this.mockResponse.getStatus()).thenReturn(200);
        assertTrue(this.ollamaService.isConfigured());
    }

    @Test
    @DisplayName("cleanup should close client")
    void testCleanup() {
        this.ollamaService.cleanup();
        verify(this.mockClient).close();
        assertNotNull(this.ollamaService.getModel());
    }

    @Test
    @DisplayName("getConfigPrefix returns the Ollama prefix")
    void testGetConfigPrefix() {
        assertEquals("ollama", this.ollamaService.getConfigPrefix());
    }

    @Test
    @DisplayName("getProviderName returns Ollama")
    void testGetProviderName() {
        assertEquals("Ollama", this.ollamaService.getProviderName());
    }

    @Test
    @DisplayName("generateContent should not call the client when the URL is rejected")
    void testGenerateContentRejectedUrl() {
        this.assertRejectedUrlStopsRequest(AiConfigService.ProviderType.OLLAMA,
                () -> this.ollamaService.generateContent("Test prompt"));
    }

    @Test
    @DisplayName("isAvailable should return false without calling the client when the URL is rejected")
    void testIsAvailableRejectedUrl() {
        this.rejectProviderUrl(AiConfigService.ProviderType.OLLAMA);
        assertFalse(this.ollamaService.isAvailable());
        this.assertValidatorRejectedAndClientUnused();
    }

    private void assertValidatorRejectedAndClientUnused() {
        // The rejection, not a blank URL, is what kept the client unused
        verify(this.aiConfigService).validateProviderApiUrl(anyString(), eq(AiConfigService.ProviderType.OLLAMA));
        verify(this.mockClient, never()).target(anyString());
    }

    @Test
    @DisplayName("generateContent should refuse a 200 response with empty content for good")
    void testGenerateContentEmptyContent() {
        when(this.mockResponse.getStatus()).thenReturn(200);

        final var ollamaResponse = new OllamaResponseDto();
        ollamaResponse.response = "";
        ollamaResponse.done = true;
        when(this.mockResponse.readEntity(OllamaResponseDto.class)).thenReturn(ollamaResponse);

        assertThrowsExactly(NonRetryableProviderException.class,
                () -> this.ollamaService.generateContent("Test prompt"));
    }

    private List<String> generateWarnings(@Nullable final String doneReason, final boolean done) {
        when(this.mockResponse.getStatus()).thenReturn(200);
        final var ollamaResponse = new OllamaResponseDto();
        ollamaResponse.response = "Ollama response";
        ollamaResponse.done = done;
        ollamaResponse.doneReason = doneReason;
        when(this.mockResponse.readEntity(OllamaResponseDto.class)).thenReturn(ollamaResponse);

        final var results = new ArrayList<String>();
        final var warnings = TestLogCapture.warnings(OllamaService.class,
                () -> results.add(this.ollamaService.generateContent("Test prompt")));
        assertEquals(List.of("Ollama response"), results);
        return warnings;
    }

    @Test
    @DisplayName("generateContent should return the text and log one warning for done_reason length")
    void testGenerateContentLengthDoneReason() {
        final var warnings = this.generateWarnings("length", true);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("done_reason=length"), warnings.get(0));
    }

    @Test
    @DisplayName("generateContent should return the text and log one warning when the reply is not done")
    void testGenerateContentNotDone() {
        assertEquals(1, this.generateWarnings(null, false).size());
    }

    @Test
    @DisplayName("generateContent should return the text without a warning for done_reason stop")
    void testGenerateContentStopDoneReason() {
        assertTrue(this.generateWarnings("stop", true).isEmpty());
    }

    @Test
    @DisplayName("generateContent should log the truncation, then refuse an empty reply cut at the limit")
    void testGenerateContentLengthDoneReasonEmpty() {
        when(this.mockResponse.getStatus()).thenReturn(200);
        final var ollamaResponse = new OllamaResponseDto();
        ollamaResponse.response = "";
        ollamaResponse.done = true;
        ollamaResponse.doneReason = "length";
        when(this.mockResponse.readEntity(OllamaResponseDto.class)).thenReturn(ollamaResponse);

        final var failure = new AtomicReference<NonRetryableProviderException>();
        final var warnings = TestLogCapture.warnings(OllamaService.class,
                () -> failure.set(assertThrowsExactly(NonRetryableProviderException.class,
                        () -> this.ollamaService.generateContent("Test prompt"))));

        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("done_reason=length"), warnings.get(0));
        assertTrue(
                Objects.requireNonNull(Objects.requireNonNull(failure.get()).getMessage()).contains("Empty response"));
    }
}
