package de.vptr.aimathtutor.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import de.vptr.aimathtutor.dto.OpenAiResponseDto;
import de.vptr.aimathtutor.exception.NonRetryableProviderException;
import de.vptr.aimathtutor.exception.ProviderException;
import de.vptr.aimathtutor.util.RetryAnnotationVerifier;
import de.vptr.aimathtutor.util.TestLogCapture;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class OpenAiServiceTest extends AbstractJaxRsAiServiceTest {

    @Inject
    OpenAiService openAiService;

    @Inject
    ObjectMapper objectMapper;

    @Override
    protected void setupClient() {
        when(this.mockBuilder.header(anyString(), any())).thenReturn(this.mockBuilder);
        this.openAiService.setClient(this.mockClient);
    }

    private void stubSuccessResponse() {
        when(this.mockResponse.getStatus()).thenReturn(200);

        final var openAiResponse = new OpenAiResponseDto();
        final var choice = new OpenAiResponseDto.Choice();
        final var message = new OpenAiResponseDto.Message();
        message.content = "Test response";
        choice.message = message;
        openAiResponse.choices = List.of(choice);

        when(this.mockResponse.readEntity(OpenAiResponseDto.class)).thenReturn(openAiResponse);
    }

    @Test
    @DisplayName("generateContent should return content on success")
    void testGenerateContentSuccess() {
        this.stubSuccessResponse();

        final String result = this.openAiService.generateContent("Test prompt");
        assertEquals("Test response", result);
    }

    @Test
    @DisplayName("generateContent should succeed on a bare virtual thread without a request context")
    void testGenerateContentWithoutRequestContext() {
        this.stubSuccessResponse();

        assertEquals("Test response", callOnBareVirtualThread(() -> this.openAiService.generateContent("Test prompt")));
    }

    @Test
    @DisplayName("generateContent should throw exception on HTTP error")
    void testGenerateContentHttpError() {
        when(this.mockResponse.getStatus()).thenReturn(500);
        when(this.mockResponse.readEntity(String.class)).thenReturn("Internal Server Error");

        assertThrowsExactly(ProviderException.class, () -> this.openAiService.generateContent("Test prompt"));
    }

    @ParameterizedTest
    @ValueSource(ints = { 400, 401, 403, 404 })
    @DisplayName("generateContent should preserve permanent HTTP failures")
    void testGenerateContentPermanentHttpError(final int status) {
        this.assertPermanentHttpFailure(status, () -> this.openAiService.generateContent("Test prompt"));
    }

    @ParameterizedTest
    @ValueSource(ints = { 400, 401, 403, 404 })
    @DisplayName("generateJsonContent should preserve permanent HTTP failures")
    void testGenerateJsonContentPermanentHttpError(final int status) {
        this.assertPermanentHttpFailure(status, () -> this.openAiService.generateJsonContent("Test prompt"));
    }

    @Test
    @DisplayName("generateJsonContent should preserve retryable HTTP failures")
    void testGenerateJsonContentHttpError() {
        when(this.mockResponse.getStatus()).thenReturn(500);
        when(this.mockResponse.readEntity(String.class)).thenReturn("Internal Server Error");

        assertThrowsExactly(ProviderException.class, () -> this.openAiService.generateJsonContent("Test prompt"));
    }

    @Test
    @DisplayName("generateJsonContent should work similarly")
    void testGenerateJsonContentSuccess() {
        when(this.mockResponse.getStatus()).thenReturn(200);

        final var openAiResponse = new OpenAiResponseDto();
        final var choice = new OpenAiResponseDto.Choice();
        final var message = new OpenAiResponseDto.Message();
        message.content = "{\"answer\": 42}";
        choice.message = message;
        openAiResponse.choices = List.of(choice);

        when(this.mockResponse.readEntity(OpenAiResponseDto.class)).thenReturn(openAiResponse);

        final String result = this.openAiService.generateJsonContent("Test prompt");
        assertEquals("{\"answer\": 42}", result);
    }

    private JsonNode capturePostedRequest(final boolean jsonMode) {
        final int limit = Integer.parseInt(AiConfigService.defaultValue(AiConfigKeys.OPENAI_MAX_TOKENS));
        when(this.aiConfigService.getClampedTokens(AiConfigKeys.OPENAI_MAX_TOKENS)).thenReturn(limit);
        this.stubSuccessResponse();

        if (jsonMode) {
            this.openAiService.generateJsonContent("Test prompt");
        } else {
            this.openAiService.generateContent("Test prompt");
        }

        final var captor = ArgumentCaptor.forClass(Entity.class);
        verify(this.mockBuilder).post(captor.capture());
        return this.objectMapper.valueToTree(captor.getValue().getEntity());
    }

    @Test
    @DisplayName("A chat request sends max_completion_tokens and no max_tokens, temperature or response_format")
    void testChatRequestJson() {
        final var json = this.capturePostedRequest(false);

        assertEquals(8192, json.get("max_completion_tokens").asInt());
        assertFalse(json.has("max_tokens"));
        assertFalse(json.has("temperature"));
        assertFalse(json.has("response_format"));
    }

    @Test
    @DisplayName("A JSON-mode request asks for a json_object response format and sends no temperature")
    void testJsonRequestJson() {
        final var json = this.capturePostedRequest(true);

        assertEquals("json_object", json.get("response_format").get("type").asText());
        assertEquals(8192, json.get("max_completion_tokens").asInt());
        assertFalse(json.has("temperature"));
    }

    @Test
    @DisplayName("Should expose model name from config (default gpt-6-luna)")
    void shouldReturnConfiguredModel() {
        assertEquals(AiConfigService.defaultValue(AiConfigKeys.OPENAI_MODEL), this.openAiService.getModel());
    }

    @Test
    @DisplayName("Should report a stable configuration state via isConfigured")
    void shouldReportConfigurationState() {
        final boolean configured = this.openAiService.isConfigured();
        assertEquals(configured, this.openAiService.isConfigured());
    }

    @Test
    @DisplayName("Should annotate generateContent with @Retry using AppConstants values")
    void generateContentShouldHaveRetryAnnotation() throws NoSuchMethodException {
        RetryAnnotationVerifier.verifyRetryAnnotation(OpenAiService.class, "generateContent", String.class);
    }

    @Test
    @DisplayName("Should annotate generateJsonContent with @Retry using AppConstants values")
    void generateJsonContentShouldHaveRetryAnnotation() throws NoSuchMethodException {
        RetryAnnotationVerifier.verifyRetryAnnotation(OpenAiService.class, "generateJsonContent", String.class);
    }

    @Test
    @DisplayName("cleanup should complete without exception and leave getters working")
    void testCleanup() {
        this.openAiService.cleanup();
        this.openAiService.cleanup();
        assertNotNull(this.openAiService.getModel());
    }

    @Test
    @DisplayName("getConfigPrefix returns the OpenAI prefix")
    void testGetConfigPrefix() {
        assertEquals("openai", this.openAiService.getConfigPrefix());
    }

    @Test
    @DisplayName("getProviderName returns OpenAI")
    void testGetProviderName() {
        assertEquals("OpenAI", this.openAiService.getProviderName());
    }

    @Test
    @DisplayName("generateContent should not call the client when the URL is rejected")
    void testGenerateContentRejectedUrl() {
        this.assertRejectedUrlStopsRequest(AiConfigService.ProviderType.OPENAI,
                () -> this.openAiService.generateContent("Test prompt"));
    }

    @Test
    @DisplayName("generateJsonContent should not call the client when the URL is rejected")
    void testGenerateJsonContentRejectedUrl() {
        this.assertRejectedUrlStopsRequest(AiConfigService.ProviderType.OPENAI,
                () -> this.openAiService.generateJsonContent("Test prompt"));
    }

    @Test
    @DisplayName("generateContent should refuse a 200 response with empty content for good")
    void testGenerateContentEmptyContent() {
        when(this.mockResponse.getStatus()).thenReturn(200);

        final var choice = new OpenAiResponseDto.Choice();
        final var message = new OpenAiResponseDto.Message();
        message.content = "";
        choice.message = message;
        final var openAiResponse = new OpenAiResponseDto();
        openAiResponse.choices = List.of(choice);
        when(this.mockResponse.readEntity(OpenAiResponseDto.class)).thenReturn(openAiResponse);

        assertThrowsExactly(NonRetryableProviderException.class,
                () -> this.openAiService.generateContent("Test prompt"));
    }

    private static final String SPEC_REPLY = """
            {"id":"chatcmpl-1","object":"chat.completion","created":1,"model":"gpt-6-luna",
             "choices":[{"index":0,"message":{"role":"assistant","content":"Spec answer"},
                         "logprobs":null,"finish_reason":"length"}],
             "usage":{"prompt_tokens":1,"completion_tokens":2,"total_tokens":3}}
            """;

    private void stubReply(@Nullable final String content, @Nullable final String finishReason) {
        when(this.mockResponse.getStatus()).thenReturn(200);
        final var message = new OpenAiResponseDto.Message();
        message.content = content;
        final var choice = new OpenAiResponseDto.Choice();
        choice.message = message;
        choice.finishReason = finishReason;
        final var openAiResponse = new OpenAiResponseDto();
        openAiResponse.choices = List.of(choice);
        when(this.mockResponse.readEntity(OpenAiResponseDto.class)).thenReturn(openAiResponse);
    }

    private List<String> generateWarnings(final List<String> results) {
        return TestLogCapture.warnings(OpenAiService.class,
                () -> results.add(this.openAiService.generateContent("Test prompt")));
    }

    @Test
    @DisplayName("A spec-shaped reply binds finish_reason through Jackson and its text is shown with one warning")
    void testReplyBinding() throws JsonProcessingException {
        when(this.mockResponse.getStatus()).thenReturn(200);
        when(this.mockResponse.readEntity(OpenAiResponseDto.class))
                .thenReturn(this.objectMapper.readValue(SPEC_REPLY, OpenAiResponseDto.class));

        final var results = new ArrayList<String>();
        final var warnings = this.generateWarnings(results);

        assertEquals(List.of("Spec answer"), results);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("finish_reason=length"), warnings.get(0));
    }

    @ParameterizedTest
    @ValueSource(strings = { "content_filter", "tool_calls", "function_call", "something_new" })
    @DisplayName("generateContent should refuse a reply stopped for an unexpected reason for good, even with text")
    void testRefusedFinishReason(final String finishReason) {
        this.stubReply("Partial answer", finishReason);

        final var failure = assertThrowsExactly(NonRetryableProviderException.class,
                () -> this.openAiService.generateContent("Test prompt"));
        assertTrue(Objects.requireNonNull(failure.getMessage()).contains(finishReason), failure.getMessage());
    }

    @Test
    @DisplayName("generateContent should return the text and log one warning for finish_reason length")
    void testTruncatedReply() {
        this.stubReply("Partial answer", "length");

        final var results = new ArrayList<String>();
        final var warnings = this.generateWarnings(results);

        assertEquals(List.of("Partial answer"), results);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("truncated"), warnings.get(0));
    }

    @Test
    @DisplayName("generateContent should log the truncation, then refuse an empty reply cut at the limit")
    void testTruncatedEmptyReply() {
        this.stubReply("", "length");

        final var failure = new AtomicReference<NonRetryableProviderException>();
        final var warnings = TestLogCapture.warnings(OpenAiService.class,
                () -> failure.set(assertThrowsExactly(NonRetryableProviderException.class,
                        () -> this.openAiService.generateContent("Test prompt"))));

        assertTrue(
                Objects.requireNonNull(Objects.requireNonNull(failure.get()).getMessage()).contains("Empty response"));
        assertTrue(warnings.get(0).contains("truncated"), warnings.toString());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "stop" })
    @DisplayName("generateContent should return the text without a warning for stop and a missing reason")
    void testNormalStop(@Nullable final String finishReason) {
        this.stubReply("Answer", finishReason);

        final var results = new ArrayList<String>();
        assertTrue(this.generateWarnings(results).isEmpty());
        assertEquals(List.of("Answer"), results);
    }
}
