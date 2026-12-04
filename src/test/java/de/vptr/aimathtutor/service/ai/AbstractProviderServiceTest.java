package de.vptr.aimathtutor.service.ai;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.SimpleFormatter;

import jakarta.inject.Inject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.exception.NonRetryableProviderException;
import de.vptr.aimathtutor.util.TestLogCapture;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class AbstractProviderServiceTest {

    @Inject
    GoogleService googleService;

    // Minimal concrete subclass to test protected instance methods directly.
    // Not a CDI bean — aiConfigService will be null, but none of the tested
    // methods use it.
    private static final class TestProvider extends AbstractProviderService {
        @Override
        protected String getConfigPrefix() {
            return "test";
        }

        @Override
        protected String getProviderName() {
            return "Test Provider";
        }

        @Override
        public boolean isConfigured() {
            return false;
        }

        private void callRequireApiKey(final String key, final String envVar) {
            this.requireApiKey(key, envVar);
        }

        private String callRequireNonEmptyContent(final String content) {
            return this.requireNonEmptyContent(content);
        }

        private NonRetryableProviderException callRefusedFinish(final String reason) {
            return this.refusedFinish(reason);
        }

        private void callRequireConfigured(final String value, final String desc) {
            this.requireConfigured(value, desc);
        }
    }

    private static final TestProvider PROVIDER = new TestProvider();

    private static void assertOneWarning(final List<LogRecord> records, final String... expectedParts) {
        assertEquals(1, records.size());
        final var record = records.get(0);
        assertEquals(Level.WARNING, record.getLevel());
        final var text = new SimpleFormatter().formatMessage(record);
        for (final var part : expectedParts) {
            assertTrue(text.contains(part), text);
        }
    }

    @Test
    @DisplayName("isApiKeyConfigured returns false for null")
    void testIsApiKeyConfigured_null() {
        assertFalse(AbstractProviderService.isApiKeyConfigured(null));
    }

    @Test
    @DisplayName("isApiKeyConfigured returns false for blank string")
    void testIsApiKeyConfigured_blank() {
        assertFalse(AbstractProviderService.isApiKeyConfigured("   "));
    }

    @Test
    @DisplayName("isApiKeyConfigured returns false for unresolved placeholder")
    void testIsApiKeyConfigured_placeholder() {
        assertFalse(AbstractProviderService.isApiKeyConfigured("${app.google.api.key}"));
    }

    @Test
    @DisplayName("isApiKeyConfigured returns false for the shipped not-configured placeholder")
    void testIsApiKeyConfigured_notConfiguredPlaceholder() {
        assertFalse(AbstractProviderService.isApiKeyConfigured("not-configured"));
    }

    @Test
    @DisplayName("isApiKeyConfigured returns true for valid non-placeholder key")
    void testIsApiKeyConfigured_validKey() {
        assertTrue(AbstractProviderService.isApiKeyConfigured("sk-abc123"));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("requireApiKey throws NonRetryableProviderException for null key")
    void testRequireApiKey_throwsWhenKeyNull() {
        assertThrows(NonRetryableProviderException.class, () -> PROVIDER.callRequireApiKey(null, "app.test.api.key"));
    }

    @Test
    @DisplayName("requireApiKey throws NonRetryableProviderException for placeholder key")
    void testRequireApiKey_throwsWhenKeyPlaceholder() {
        assertThrows(NonRetryableProviderException.class,
                () -> PROVIDER.callRequireApiKey("${TEST_KEY}", "app.test.api.key"));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("requireNonEmptyContent throws NonRetryableProviderException for null content")
    void testRequireNonEmptyContent_throwsWhenNull() {
        assertThrows(NonRetryableProviderException.class, () -> PROVIDER.callRequireNonEmptyContent(null));
    }

    @Test
    @DisplayName("requireNonEmptyContent throws NonRetryableProviderException for blank content")
    void testRequireNonEmptyContent_throwsWhenBlank() {
        assertThrows(NonRetryableProviderException.class, () -> PROVIDER.callRequireNonEmptyContent("   "));
    }

    @Test
    @DisplayName("requireNonEmptyContent returns content unchanged when non-empty")
    void testRequireNonEmptyContent_returnsWhenValid() {
        final String content = PROVIDER.callRequireNonEmptyContent("valid content");
        assertEquals("valid content", content);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("requireConfigured throws NonRetryableProviderException for null value")
    void testRequireConfigured_throwsWhenNull() {
        assertThrows(NonRetryableProviderException.class, () -> PROVIDER.callRequireConfigured(null, "model setting"));
    }

    @Test
    @DisplayName("requireConfigured throws NonRetryableProviderException for blank value")
    void testRequireConfigured_throwsWhenBlank() {
        assertThrows(NonRetryableProviderException.class, () -> PROVIDER.callRequireConfigured("", "model setting"));
    }

    @Test
    @DisplayName("requireApiKey logs one warning naming the provider and the property, never the key")
    void testRequireApiKey_logsWarning() {
        final var records = TestLogCapture.capture(AbstractProviderService.class,
                () -> assertThrows(NonRetryableProviderException.class,
                        () -> PROVIDER.callRequireApiKey("${SECRET_KEY_VALUE}", "app.test.api.key")));
        assertOneWarning(records, "Test Provider", "API key not configured", "app.test.api.key");
        final var text = new SimpleFormatter().formatMessage(records.get(0));
        assertFalse(text.contains("SECRET_KEY_VALUE"), text);
    }

    @Test
    @DisplayName("requireNonEmptyContent logs one warning naming the provider")
    void testRequireNonEmptyContent_logsWarning() {
        final var records = TestLogCapture.capture(AbstractProviderService.class,
                () -> assertThrows(NonRetryableProviderException.class,
                        () -> PROVIDER.callRequireNonEmptyContent(" ")));
        assertOneWarning(records, "Test Provider", "Empty response");
    }

    @Test
    @DisplayName("refusedFinish logs one warning naming the provider and the reason, and returns the refusal")
    void testRefusedFinish_logsWarning() {
        final var refusals = new ArrayList<NonRetryableProviderException>();
        final var records = TestLogCapture.capture(AbstractProviderService.class,
                () -> refusals.add(PROVIDER.callRefusedFinish("content_filter")));
        assertOneWarning(records, "Test Provider", "content_filter");
        assertEquals(1, refusals.size());
        assertTrue(Objects.requireNonNull(refusals.get(0).getMessage()).contains("content_filter"));
    }

    @Test
    @DisplayName("refusedFinish escapes line breaks in the provider's reason in the log")
    void testRefusedFinish_escapesReason() {
        final var records =
                TestLogCapture.capture(AbstractProviderService.class, () -> PROVIDER.callRefusedFinish("bad\nreason"));
        assertOneWarning(records, "bad\\nreason");
    }

    @Test
    @DisplayName("refusedFinish quotes at most the first 64 code points of a longer reason")
    void testRefusedFinish_capsReason() {
        final var kept = Character.toString(0x1F600).repeat(64);
        final var refusals = new ArrayList<NonRetryableProviderException>();
        final var records = TestLogCapture.capture(AbstractProviderService.class,
                () -> refusals.add(PROVIDER.callRefusedFinish(kept + "TAIL")));
        assertOneWarning(records, kept + "...)");
        final var message = Objects.requireNonNull(refusals.get(0).getMessage());
        assertTrue(message.endsWith("(finish reason: " + kept + "...)"), message);
    }

    @Test
    @DisplayName("refusedFinish quotes a reason of exactly 64 code points whole, with no cut mark")
    void testRefusedFinish_atCap() {
        final var whole = Character.toString(0x1F600).repeat(64);
        final var refusals = new ArrayList<NonRetryableProviderException>();
        final var records = TestLogCapture.capture(AbstractProviderService.class,
                () -> refusals.add(PROVIDER.callRefusedFinish(whole)));
        assertOneWarning(records, whole + ")");
        final var message = Objects.requireNonNull(refusals.get(0).getMessage());
        assertTrue(message.endsWith("(finish reason: " + whole + ")"), message);
    }

    @Test
    @DisplayName("requireConfigured logs one warning naming the provider and the setting")
    void testRequireConfigured_logsWarning() {
        final var records = TestLogCapture.capture(AbstractProviderService.class,
                () -> assertThrows(NonRetryableProviderException.class,
                        () -> PROVIDER.callRequireConfigured("", "model setting")));
        assertOneWarning(records, "Test Provider", "model setting not configured");
    }

    @Test
    @DisplayName("requireSafeProviderUrl logs one warning naming the provider, the host and the validator's message")
    void testRequireSafeProviderUrl_logsWarning() {
        final var url = "http://example.invalid/v1";
        final var records = TestLogCapture.capture(AbstractProviderService.class,
                () -> assertThrows(NonRetryableProviderException.class,
                        () -> this.googleService.requireSafeProviderUrl(url, AiConfigService.ProviderType.GOOGLE)));
        assertOneWarning(records, "Google", "SSRF guard", "example.invalid");
    }

    @Test
    @DisplayName("getModel returns non-null string via GoogleService")
    void testGetModel_returnsNonNull() {
        assertNotNull(this.googleService.getModel());
    }

    @Test
    @DisplayName("isConfigured is callable and returns a boolean")
    void testIsConfigured_returnsBoolean() {
        assertDoesNotThrow(() -> this.googleService.isConfigured(), "isConfigured must be callable without throwing");
    }
}
