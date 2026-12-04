package de.vptr.aimathtutor.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;
import static org.junit.jupiter.api.Assertions.assertTrue;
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

import de.vptr.aimathtutor.dto.GoogleResponseDto;
import de.vptr.aimathtutor.exception.NonRetryableProviderException;
import de.vptr.aimathtutor.exception.ProviderException;
import de.vptr.aimathtutor.util.RetryAnnotationVerifier;
import de.vptr.aimathtutor.util.TestLogCapture;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class GoogleServiceTest extends AbstractJaxRsAiServiceTest {

    @Inject
    GoogleService googleService;

    @Override
    protected void setupClient() {
        this.googleService.setClient(this.mockClient);
    }

    @Test
    @DisplayName("generateContent should return content on success")
    void testGenerateContentSuccess() {
        this.stubReply("Google response", null);

        final String result = this.googleService.generateContent("Test prompt");
        assertEquals("Google response", result);
    }

    @Test
    @DisplayName("generateContent should succeed on a bare virtual thread without a request context")
    void testGenerateContentWithoutRequestContext() {
        this.stubReply("Google response", null);

        assertEquals("Google response",
                callOnBareVirtualThread(() -> this.googleService.generateContent("Test prompt")));
    }

    @Test
    @DisplayName("generateContent should throw exception on HTTP error")
    void testGenerateContentHttpError() {
        when(this.mockResponse.getStatus()).thenReturn(500);
        when(this.mockResponse.readEntity(String.class)).thenReturn("Internal Server Error");

        assertThrowsExactly(ProviderException.class, () -> this.googleService.generateContent("Test prompt"));
    }

    @ParameterizedTest
    @ValueSource(ints = { 400, 401, 403, 404 })
    @DisplayName("generateContent should preserve permanent HTTP failures")
    void testGenerateContentPermanentHttpError(final int status) {
        this.assertPermanentHttpFailure(status, () -> this.googleService.generateContent("Test prompt"));
    }

    @Test
    @DisplayName("Should abort retries for permanent Google failures")
    void generateContentShouldHaveRetryAnnotation() throws NoSuchMethodException {
        RetryAnnotationVerifier.verifyRetryAnnotation(GoogleService.class, "generateContent", String.class);
    }

    @Test
    @DisplayName("Should expose model name from config (default gemini-3.1-flash-lite)")
    void shouldReturnConfiguredModel() {
        assertEquals(AiConfigService.defaultValue(AiConfigKeys.GOOGLE_MODEL), this.googleService.getModel());
    }

    @Test
    @DisplayName("Should report a stable configuration state via isConfigured")
    void shouldReportConfigurationState() {
        final boolean configured = this.googleService.isConfigured();
        assertEquals(configured, this.googleService.isConfigured());
    }

    @Test
    @DisplayName("generateContent should not call the client when the URL is rejected")
    void testGenerateContentRejectedUrl() {
        this.assertRejectedUrlStopsRequest(AiConfigService.ProviderType.GOOGLE,
                () -> this.googleService.generateContent("Test prompt"));
    }

    @Test
    @DisplayName("generateContent should refuse a safety-blocked response for good, not as a transport failure")
    void testGenerateContentBlockedResponse() {
        when(this.mockResponse.getStatus()).thenReturn(200);

        final var candidate = new GoogleResponseDto.Candidate();
        candidate.finishReason = "SAFETY";
        final var googleResponse = new GoogleResponseDto();
        googleResponse.candidates = List.of(candidate);
        when(this.mockResponse.readEntity(GoogleResponseDto.class)).thenReturn(googleResponse);

        final var failure = assertThrowsExactly(NonRetryableProviderException.class,
                () -> this.googleService.generateContent("Test prompt"));
        assertTrue(Objects.requireNonNull(failure.getMessage()).contains("SAFETY"), failure.getMessage());
    }

    @Test
    @DisplayName("generateContent should refuse for good a response whose parts hold no answer text")
    void testGenerateContentEmptyContent() {
        this.stubReply("  ", null);

        assertThrowsExactly(NonRetryableProviderException.class,
                () -> this.googleService.generateContent("Test prompt"));
    }

    private void stubReply(@Nullable final String text, @Nullable final String finishReason) {
        when(this.mockResponse.getStatus()).thenReturn(200);
        final var part = new GoogleResponseDto.Part();
        part.text = text;
        final var content = new GoogleResponseDto.Content();
        content.parts = List.of(part);
        final var candidate = new GoogleResponseDto.Candidate();
        candidate.content = content;
        candidate.finishReason = finishReason;
        final var googleResponse = new GoogleResponseDto();
        googleResponse.candidates = List.of(candidate);
        when(this.mockResponse.readEntity(GoogleResponseDto.class)).thenReturn(googleResponse);
    }

    @ParameterizedTest
    @ValueSource(strings = { "MAX_TOKENS", "CONTINUATION" })
    @DisplayName("generateContent should return the text and log one warning for a token-limit stop")
    void testGenerateContentTokenLimit(final String finishReason) {
        this.stubReply("Partial answer", finishReason);

        final var results = new ArrayList<String>();
        final var warnings = TestLogCapture.warnings(GoogleService.class,
                () -> results.add(this.googleService.generateContent("Test prompt")));
        assertEquals(List.of("Partial answer"), results);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains(finishReason), warnings.get(0));
    }

    @Test
    @DisplayName("generateContent should return the text without a warning for STOP")
    void testGenerateContentStop() {
        this.stubReply("Answer", "STOP");

        final var warnings = TestLogCapture.warnings(GoogleService.class,
                () -> assertEquals("Answer", this.googleService.generateContent("Test prompt")));
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    @Test
    @DisplayName("generateContent should refuse a reply stopped as OTHER for good, even with text")
    void testGenerateContentOtherRefused() {
        this.stubReply("Partial answer", "OTHER");

        final var failure = assertThrowsExactly(NonRetryableProviderException.class,
                () -> this.googleService.generateContent("Test prompt"));
        assertTrue(Objects.requireNonNull(failure.getMessage()).contains("OTHER"), failure.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "  " })
    @DisplayName("generateContent should log the token-limit warning, then refuse a blank reply cut at the limit")
    void testGenerateContentTokenLimitBlank(final String text) {
        this.stubReply(text, "MAX_TOKENS");

        this.assertTokenLimitThenEmpty();
    }

    @Test
    @DisplayName("generateContent should log the token-limit warning, then refuse a reply cut while thinking")
    void testGenerateContentTokenLimitThoughtOnly() {
        when(this.mockResponse.getStatus()).thenReturn(200);
        final var part = new GoogleResponseDto.Part();
        part.text = "Reasoning only";
        part.thought = true;
        final var content = new GoogleResponseDto.Content();
        content.parts = List.of(part);
        final var candidate = new GoogleResponseDto.Candidate();
        candidate.content = content;
        candidate.finishReason = "MAX_TOKENS";
        final var googleResponse = new GoogleResponseDto();
        googleResponse.candidates = List.of(candidate);
        when(this.mockResponse.readEntity(GoogleResponseDto.class)).thenReturn(googleResponse);

        this.assertTokenLimitThenEmpty();
    }

    private void assertTokenLimitThenEmpty() {
        final var failure = new AtomicReference<NonRetryableProviderException>();
        final var warnings = TestLogCapture.warnings(GoogleService.class,
                () -> failure.set(assertThrowsExactly(NonRetryableProviderException.class,
                        () -> this.googleService.generateContent("Test prompt"))));

        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("MAX_TOKENS"), warnings.get(0));
        assertTrue(
                Objects.requireNonNull(Objects.requireNonNull(failure.get()).getMessage()).contains("Empty response"));
    }
}
