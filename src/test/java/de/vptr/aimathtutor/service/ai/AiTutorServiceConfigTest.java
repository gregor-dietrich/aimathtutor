package de.vptr.aimathtutor.service.ai;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.control.ActivateRequestContext;
import jakarta.inject.Inject;
import jakarta.transaction.Status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.invocation.InvocationOnMock;

import de.vptr.aimathtutor.dto.AiFeedbackDto;
import de.vptr.aimathtutor.dto.ChatMessageDto;
import de.vptr.aimathtutor.dto.ConversationContextDto;
import de.vptr.aimathtutor.dto.ExerciseDto.DifficultyLevel;
import de.vptr.aimathtutor.dto.GraspableEventDto;
import de.vptr.aimathtutor.dto.GraspableProblemDto;
import de.vptr.aimathtutor.exception.NonRetryableProviderException;
import de.vptr.aimathtutor.service.ProblemGeneratorService;
import de.vptr.aimathtutor.service.ai.provider.GoogleProvider;
import de.vptr.aimathtutor.service.ai.provider.OllamaProvider;
import de.vptr.aimathtutor.service.ai.provider.OpenAiProvider;
import de.vptr.aimathtutor.service.security.RateLimitService;
import de.vptr.aimathtutor.util.TestLogCapture;
import io.quarkus.arc.Arc;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class AiTutorServiceConfigTest {

    @Inject
    AiTutorService aiTutorService;

    @Nullable
    @InjectMock
    AiConfigService aiConfigService;

    @Nullable
    @InjectMock
    GoogleProvider googleAiProvider;

    @Nullable
    @InjectMock
    OpenAiProvider openAiProvider;

    @Nullable
    @InjectMock
    OllamaProvider ollamaAiProvider;

    @Nullable
    @InjectMock
    RateLimitService rateLimitService;

    @Nullable
    @InjectMock
    ProblemGeneratorService problemGeneratorService;

    @Nullable
    @InjectMock
    AiInteractionLogger aiInteractionLogger;

    private static boolean inTransaction() {
        return QuarkusTransaction.getStatus() != Status.STATUS_NO_TRANSACTION;
    }

    private record Seen(Thread thread, boolean requestContextActive, boolean transactionActive) {
        static Seen capture() {
            return new Seen(Thread.currentThread(), Arc.container().requestContext().isActive(), inTransaction());
        }
    }

    @SuppressWarnings("NullAway")
    @BeforeEach
    void setUp() {
        when(this.aiConfigService.getConfigValueAsBoolean(AiConfigKeys.AI_TUTOR_ENABLED, true)).thenReturn(true);
        when(this.aiConfigService.getConfigValue(AiConfigKeys.AI_TUTOR_PROVIDER)).thenReturn("mock");
        when(this.rateLimitService.tryConsume(any())).thenReturn(true);
    }

    private GraspableEventDto buildSignificantEvent() {
        final var event = new GraspableEventDto();
        event.eventType = "simplify";
        event.expressionBefore = "2x + 3x";
        event.expressionAfter = "5x";
        event.correct = true;
        return event;
    }

    @SuppressWarnings("NullAway")
    private void configureProvider(final String provider, final boolean rateLimitAllows) {
        when(this.aiConfigService.getConfigValue(AiConfigKeys.AI_TUTOR_PROVIDER)).thenReturn(provider);
        when(this.rateLimitService.tryConsume(any())).thenReturn(rateLimitAllows);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction returns null when AI is disabled")
    void analyzeMathAction_returnsNullWhenAiDisabled() {
        when(this.aiConfigService.getConfigValueAsBoolean(AiConfigKeys.AI_TUTOR_ENABLED, true)).thenReturn(false);
        final var result =
                this.aiTutorService.analyzeMathAction(this.buildSignificantEvent(), new ConversationContextDto(), "u1");
        assertNull(result);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("answerQuestion returns offline message when AI is disabled")
    void answerQuestion_returnsOfflineMessageWhenAiDisabled() {
        when(this.aiConfigService.getConfigValueAsBoolean(AiConfigKeys.AI_TUTOR_ENABLED, true)).thenReturn(false);
        final var result = this.aiTutorService.answerQuestion("What is x?", null, null, null, "sid",
                new ConversationContextDto(), "u1");
        assertNotNull(result);
        assertNotNull(result.message);
    }

    @Test
    @DisplayName("analyzeMathAction returns rate limit hint when rate limit exceeded")
    void analyzeMathAction_returnsRateLimitHintWhenExceeded() {
        configureProvider("google", false);
        final var event = this.buildSignificantEvent();
        final var results = new ArrayList<AiFeedbackDto>();
        final var lines = TestLogCapture.infoOrAbove(AiTutorService.class,
                () -> results.add(this.aiTutorService.analyzeMathAction(event, new ConversationContextDto(), "u1")));
        assertTrue(lines.isEmpty(), () -> "Unexpected log lines: " + lines);
        final var result = results.getFirst();
        verify(this.rateLimitService).tryConsume("u1");
        verifyNoInteractions(this.googleAiProvider);
        assertNotNull(result);
        assertTrue(result.message.contains("requests") || result.message.contains("wait"));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("answerQuestion returns rate limit message when rate limit exceeded")
    void answerQuestion_returnsRateLimitMessageWhenExceeded() {
        configureProvider("google", false);
        final var result = this.aiTutorService.answerQuestion("What is x?", null, null, null, "sid",
                new ConversationContextDto(), "u1");
        verify(this.rateLimitService).tryConsume("u1");
        verifyNoInteractions(this.googleAiProvider);
        assertNotNull(result);
        assertTrue(result.message.contains("requests") || result.message.contains("wait"));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction delegates to Google provider when configured and available")
    void analyzeMathAction_usesGoogleProvider() {
        configureProvider("google", true);
        when(this.googleAiProvider.isAvailable()).thenReturn(true);
        when(this.googleAiProvider.analyzeMathAction(any(), any())).thenReturn(AiFeedbackDto.positive("Google ok"));

        final var event = this.buildSignificantEvent();
        final var context = new ConversationContextDto();
        final var result = this.aiTutorService.analyzeMathAction(event, context, "u1");

        assertNotNull(result);
        verify(this.googleAiProvider).analyzeMathAction(event, context);
        verifyNoInteractions(this.openAiProvider, this.ollamaAiProvider);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction delegates to OpenAI provider when configured and available")
    void analyzeMathAction_usesOpenAiProvider() {
        configureProvider("openai", true);
        when(this.openAiProvider.isAvailable()).thenReturn(true);
        when(this.openAiProvider.analyzeMathAction(any(), any())).thenReturn(AiFeedbackDto.positive("OpenAI ok"));

        final var event = this.buildSignificantEvent();
        final var context = new ConversationContextDto();
        final var result = this.aiTutorService.analyzeMathAction(event, context, "u1");

        assertNotNull(result);
        verify(this.openAiProvider).analyzeMathAction(event, context);
        verifyNoInteractions(this.googleAiProvider, this.ollamaAiProvider);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction delegates to Ollama provider when configured and available")
    void analyzeMathAction_usesOllamaProvider() {
        configureProvider("ollama", true);
        when(this.ollamaAiProvider.isAvailable()).thenReturn(true);
        when(this.ollamaAiProvider.analyzeMathAction(any(), any())).thenReturn(AiFeedbackDto.positive("Ollama ok"));

        final var event = this.buildSignificantEvent();
        final var context = new ConversationContextDto();
        final var result = this.aiTutorService.analyzeMathAction(event, context, "u1");

        assertNotNull(result);
        verify(this.ollamaAiProvider).analyzeMathAction(event, context);
        verifyNoInteractions(this.googleAiProvider, this.openAiProvider);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction falls back to mock when Google provider is unavailable")
    void analyzeMathAction_fallsBackToMockWhenProviderUnavailable() {
        configureProvider("google", true);
        when(this.googleAiProvider.isAvailable()).thenReturn(false);
        final var result =
                this.aiTutorService.analyzeMathAction(this.buildSignificantEvent(), new ConversationContextDto(), "u1");
        assertNotNull(result);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction rethrows NonRetryableProviderException from provider")
    void analyzeMathAction_rethrowsNonRetryableException() {
        configureProvider("google", true);
        when(this.googleAiProvider.isAvailable()).thenReturn(true);
        when(this.googleAiProvider.analyzeMathAction(any(), any()))
                .thenThrow(new NonRetryableProviderException("google", "invalid API key"));
        assertThrows(NonRetryableProviderException.class, () -> this.aiTutorService
                .analyzeMathAction(this.buildSignificantEvent(), new ConversationContextDto(), "u1"));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathAction falls back to mock on transient RuntimeException from provider")
    void analyzeMathAction_fallsBackToMockOnRuntimeException() {
        configureProvider("google", true);
        when(this.googleAiProvider.isAvailable()).thenReturn(true);
        when(this.googleAiProvider.analyzeMathAction(any(), any()))
                .thenThrow(new RuntimeException("transient failure"));
        final var result =
                this.aiTutorService.analyzeMathAction(this.buildSignificantEvent(), new ConversationContextDto(), "u1");
        assertNotNull(result);
    }

    @Test
    @DisplayName("analyzeMathAction returns null for autosimp (insignificant) action")
    void analyzeMathAction_returnsNullForAutosimpAction() {
        final var event = new GraspableEventDto();
        event.eventType = "autosimp";
        event.expressionBefore = "x + 0";
        event.expressionAfter = "x";
        assertNull(this.aiTutorService.analyzeMathAction(event, new ConversationContextDto(), "u1"));
    }

    @Test
    @DisplayName("analyzeMathAction returns non-null feedback for simplify (significant) action via mock provider")
    void analyzeMathAction_returnsNonNullForSignificantAction() {
        final var result =
                this.aiTutorService.analyzeMathAction(this.buildSignificantEvent(), new ConversationContextDto(), "u1");
        assertNotNull(result);
    }

    static Stream<Arguments> actionKeywords() {
        final var significant = Stream.of("addsubinvert", "muldivinvert", "fractioncancel", "distribute", "factor",
                "collect", "commute", "associate", "simplify", "expand", "solve", "combine", "isolate", "substitute");
        final var automatic = Stream.of("postinteraction_change", "addsubnumbers_change", "autosimp_change");
        return Stream.concat(significant.map(keyword -> Arguments.of(keyword, true)),
                automatic.map(keyword -> Arguments.of(keyword, false)));
    }

    static Stream<String> significantAndAutomaticEventTypes() {
        return Stream.of("autosimplify", "addsubnumbers_collect", "postinteraction_factor");
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @MethodSource("actionKeywords")
    @DisplayName("analyzeMathAction analyses every significant keyword and skips every automatic one")
    void analyzeMathAction_significanceByKeyword(final String keyword, final boolean analysed) {
        configureProvider("google", true);
        when(this.googleAiProvider.isAvailable()).thenReturn(true);
        final var event = new GraspableEventDto();
        event.eventType = "Pre" + keyword.toUpperCase(Locale.ROOT) + "Action";
        event.expressionBefore = "x+1";
        event.expressionAfter = "x+2";
        final var context = new ConversationContextDto();

        this.aiTutorService.analyzeMathAction(event, context, "u1");

        if (analysed) {
            verify(this.googleAiProvider).analyzeMathAction(event, context);
        } else {
            verifyNoInteractions(this.googleAiProvider);
        }
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @MethodSource("significantAndAutomaticEventTypes")
    @DisplayName("analyzeMathAction counts an event type matching significant and automatic keywords as significant")
    void analyzeMathAction_significantKeywordWinsOverAutomatic(final String eventType) {
        configureProvider("google", true);
        when(this.googleAiProvider.isAvailable()).thenReturn(true);
        final var event = new GraspableEventDto();
        event.eventType = eventType;
        final var context = new ConversationContextDto();

        this.aiTutorService.analyzeMathAction(event, context, "u1");

        verify(this.googleAiProvider).analyzeMathAction(event, context);
    }

    private void assertDetached(final AtomicReference<Seen> captured) {
        final var seen = Objects.requireNonNull(captured.get());
        assertAll(() -> assertFalse(seen.requestContextActive(), "request context"),
                () -> assertFalse(seen.transactionActive(), "transaction"),
                () -> assertTrue(seen.thread().isVirtual(), "virtual"),
                () -> assertTrue(seen.thread().getName().startsWith("ai-call-"), seen.thread().getName()));
    }

    @SuppressWarnings("NullAway")
    private AtomicReference<Seen> captureProviderThread() {
        configureProvider("google", true);
        when(this.googleAiProvider.isAvailable()).thenReturn(true);
        final var seen = new AtomicReference<Seen>();
        when(this.googleAiProvider.answerQuestion(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            seen.set(Seen.capture());
            return "answer";
        });
        when(this.googleAiProvider.analyzeMathAction(any(), any())).thenAnswer(invocation -> {
            seen.set(Seen.capture());
            return AiFeedbackDto.positive("ok");
        });
        return seen;
    }

    private CompletableFuture<?> submitAnswer() {
        return this.aiTutorService.answerQuestionAsync("What is x?", null, null, null, "sid",
                new ConversationContextDto(), "u1");
    }

    private CompletableFuture<?> submitAnalysis() {
        return this.aiTutorService.analyzeMathActionAndLogAsync(this.buildSignificantEvent(),
                new ConversationContextDto(), "u1");
    }

    /**
     * Starts the async call with a context holding one question and one action, clears that context before the provider
     * reads it, and checks that the provider still saw both: the call copied the context when it started.
     */
    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @ValueSource(strings = { "answerQuestionAsync", "answerQuestionAndLogAsync", "analyzeMathActionAndLogAsync" })
    @DisplayName("Each async AI call hands the provider the context as it was when the call started")
    void asyncCall_snapshotsContext(final String method) throws Exception {
        configureProvider("google", true);
        when(this.googleAiProvider.isAvailable()).thenReturn(true);
        final var release = new CountDownLatch(1);
        final var seenItems = new AtomicReference<Integer>();
        final BiConsumer<InvocationOnMock, Integer> recordAfterRelease = (invocation, index) -> {
            assertDoesNotThrow(() -> assertTrue(release.await(10, TimeUnit.SECONDS)));
            final ConversationContextDto seen = invocation.getArgument(index);
            seenItems.set(seen.getRecentQuestions().size() + seen.getRecentActions().size());
        };
        when(this.googleAiProvider.answerQuestion(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            recordAfterRelease.accept(invocation, 4);
            return "answer";
        });
        when(this.googleAiProvider.analyzeMathAction(any(), any())).thenAnswer(invocation -> {
            recordAfterRelease.accept(invocation, 1);
            return AiFeedbackDto.positive("ok");
        });
        final var context = new ConversationContextDto();
        context.addQuestion(ChatMessageDto.userQuestion("What is x?"));
        context.addAction(this.buildSignificantEvent());

        final CompletableFuture<?> future = switch (method) {
            case "answerQuestionAsync" ->
                this.aiTutorService.answerQuestionAsync("What is x?", null, null, null, "sid", context, "u1");
            case "answerQuestionAndLogAsync" ->
                this.aiTutorService.answerQuestionAndLogAsync("What is x?", null, null, null, "sid", context, 7L, 9L);
            case "analyzeMathActionAndLogAsync" ->
                this.aiTutorService.analyzeMathActionAndLogAsync(this.buildSignificantEvent(), context, "u1");
            default -> throw new IllegalArgumentException(method);
        };
        context.clear();
        release.countDown();
        future.get(10, TimeUnit.SECONDS);

        assertEquals(2, seenItems.get());
    }

    @Test
    @ActivateRequestContext
    @DisplayName("answerQuestionAsync runs on an ai-call virtual thread without the submitter's request context")
    void answerQuestionAsync_carriesNoRequestContext() {
        final var seen = this.captureProviderThread();
        assertTrue(Arc.container().requestContext().isActive());
        this.submitAnswer().join();
        this.assertDetached(seen);
    }

    @Test
    @ActivateRequestContext
    @DisplayName("analyzeMathActionAndLogAsync runs on an ai-call thread without the submitter's request context")
    void analyzeMathActionAndLogAsync_carriesNoRequestContext() {
        final var seen = this.captureProviderThread();
        assertTrue(Arc.container().requestContext().isActive());
        this.submitAnalysis().join();
        this.assertDetached(seen);
    }

    @Test
    @DisplayName("answerQuestionAsync runs without the submitter's transaction")
    void answerQuestionAsync_carriesNoTransaction() {
        final var seen = this.captureProviderThread();
        QuarkusTransaction.requiringNew().run(() -> {
            assertTrue(inTransaction());
            this.submitAnswer().join();
        });
        this.assertDetached(seen);
    }

    @Test
    @DisplayName("analyzeMathActionAndLogAsync runs without the submitter's transaction")
    void analyzeMathActionAndLogAsync_carriesNoTransaction() {
        final var seen = this.captureProviderThread();
        QuarkusTransaction.requiringNew().run(() -> {
            assertTrue(inTransaction());
            this.submitAnalysis().join();
        });
        this.assertDetached(seen);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("generateProblemAsync runs the generator on an ai-call virtual thread and returns its problem")
    void generateProblemAsync_runsOnAiCallThread() {
        final var thread = new AtomicReference<Thread>();
        final var problem = new GraspableProblemDto();
        when(this.problemGeneratorService.generateProblem(DifficultyLevel.INTERMEDIATE,
                GraspableProblemDto.ProblemCategory.LINEAR_EQUATIONS)).thenAnswer(invocation -> {
                    thread.set(Thread.currentThread());
                    return problem;
                });
        final var result = this.aiTutorService.generateProblemAsync(DifficultyLevel.INTERMEDIATE,
                GraspableProblemDto.ProblemCategory.LINEAR_EQUATIONS).join();
        assertSame(problem, result);
        final var generator = Objects.requireNonNull(thread.get());
        assertTrue(generator.isVirtual());
        assertTrue(generator.getName().startsWith("ai-call-"), generator.getName());
    }

    private AtomicReference<Seen> captureLoggerThread() {
        final var seen = new AtomicReference<Seen>();
        doAnswer(invocation -> {
            seen.set(Seen.capture());
            return null;
        }).when(this.aiInteractionLogger).logInteraction(any(), any());
        doAnswer(invocation -> {
            seen.set(Seen.capture());
            return null;
        }).when(this.aiInteractionLogger).logQuestionInteraction(any(), any(), any(), any(), any());
        return seen;
    }

    private CompletableFuture<ChatMessageDto> submitAnswerAndLog() {
        return this.aiTutorService.answerQuestionAndLogAsync("What is x?", null, null, null, "sid",
                new ConversationContextDto(), 7L, 9L);
    }

    @Test
    @ActivateRequestContext
    @DisplayName("analyzeMathActionAndLogAsync logs the feedback on an ai-call thread without the request context")
    void analyzeMathActionAndLogAsync_logsFeedbackDetached() {
        final var seen = this.captureLoggerThread();
        assertTrue(Arc.container().requestContext().isActive());
        final var event = this.buildSignificantEvent();
        final var feedback =
                this.aiTutorService.analyzeMathActionAndLogAsync(event, new ConversationContextDto(), "u1").join();
        assertNotNull(feedback);
        verify(this.aiInteractionLogger).logInteraction(event, feedback);
        this.assertDetached(seen);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("analyzeMathActionAndLogAsync logs nothing for a null feedback")
    void analyzeMathActionAndLogAsync_logsNothingForNullFeedback() {
        when(this.aiConfigService.getConfigValueAsBoolean(AiConfigKeys.AI_TUTOR_ENABLED, true)).thenReturn(false);
        assertNull(this.submitAnalysis().join());
        verifyNoInteractions(this.aiInteractionLogger);
    }

    @Test
    @ActivateRequestContext
    @DisplayName("answerQuestionAndLogAsync logs the question and answer on an ai-call thread without request context")
    void answerQuestionAndLogAsync_logsQuestionDetached() {
        final var seen = this.captureLoggerThread();
        assertTrue(Arc.container().requestContext().isActive());
        final var answer = this.submitAnswerAndLog().join();
        assertNotNull(answer);
        verify(this.aiInteractionLogger).logQuestionInteraction("sid", 7L, 9L, "What is x?",
                Objects.requireNonNull(answer.message));
        this.assertDetached(seen);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("answerQuestionAndLogAsync logs an empty answer when the provider returns none")
    void answerQuestionAndLogAsync_logsEmptyForNullAnswer() {
        configureProvider("google", true);
        when(this.googleAiProvider.isAvailable()).thenReturn(true);
        when(this.googleAiProvider.answerQuestion(any(), any(), any(), any(), any())).thenReturn(null);
        assertEquals("", this.submitAnswerAndLog().join().message);
        verify(this.aiInteractionLogger).logQuestionInteraction("sid", 7L, 9L, "What is x?", "");
    }

    @Test
    @DisplayName("answerQuestionAsync logs nothing")
    void answerQuestionAsync_logsNothing() {
        this.submitAnswer().join();
        verifyNoInteractions(this.aiInteractionLogger);
    }

    @Test
    @DisplayName("a failing log does not fail the feedback or the answer")
    void failingLogDoesNotFailFutures() {
        doThrow(new IllegalStateException("commit failed")).when(this.aiInteractionLogger).logInteraction(any(), any());
        doThrow(new IllegalStateException("commit failed")).when(this.aiInteractionLogger).logQuestionInteraction(any(),
                any(), any(), any(), any());
        assertNotNull(this.submitAnalysis().join());
        assertNotNull(this.submitAnswerAndLog().join());
    }

    @Test
    @DisplayName("a checked exception from the log does not fail the feedback")
    void checkedLogExceptionDoesNotFailFeedback() {
        doAnswer(invocation -> {
            throw new IOException("checked");
        }).when(this.aiInteractionLogger).logInteraction(any(), any());
        assertNotNull(assertDoesNotThrow(() -> this.submitAnalysis().join()));
        verify(this.aiInteractionLogger).logInteraction(any(), any());
    }
}
