package de.vptr.aimathtutor.service.ai;

import static de.vptr.aimathtutor.service.ai.AiConfigTestSupport.defaults;
import static de.vptr.aimathtutor.service.ai.AiConfigTestSupport.setStoredValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.vptr.aimathtutor.repository.AiConfigRepository;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;

/** The settings snapshot the AI settings page loads: stored values, defaults for what is missing or malformed. */
@QuarkusTest
@DisplayName("AiConfigService effective config")
class AiConfigEffectiveConfigTest {

    @Inject
    AiConfigService aiConfigService;

    @InjectSpy
    AiConfigRepository aiConfigRepository;

    @Inject
    EntityManager entityManager;

    @BeforeEach
    @AfterEach
    void clearCache() {
        this.aiConfigService.clearCache();
    }

    @Test
    @DisplayName("The map holds exactly the keys of the built-in defaults")
    void keysAreTheDefaultKeys() {
        assertEquals(defaults().keySet(), this.aiConfigService.getEffectiveConfig().keySet());
    }

    @Test
    @DisplayName("A row missing from ai_config yields its default")
    @TestTransaction
    void missingRowYieldsDefault() {
        setStoredValue(this.aiConfigRepository, AiConfigKeys.OLLAMA_MODEL, "stored-model");
        this.entityManager.flush();
        assertEquals("stored-model", this.aiConfigService.getEffectiveConfig().get(AiConfigKeys.OLLAMA_MODEL));

        this.entityManager.remove(this.aiConfigRepository.findByConfigKey(AiConfigKeys.OLLAMA_MODEL).orElseThrow());
        this.entityManager.flush();

        assertTrue(this.aiConfigRepository.findByConfigKey(AiConfigKeys.OLLAMA_MODEL).isEmpty());
        assertEquals(defaults().get(AiConfigKeys.OLLAMA_MODEL),
                this.aiConfigService.getEffectiveConfig().get(AiConfigKeys.OLLAMA_MODEL));
    }

    @Test
    @DisplayName("A stored value is returned, a malformed or NaN temperature or token limit becomes its default")
    @TestTransaction
    void storedValueIsReturnedAndMalformedNumbersFallBack() {
        setStoredValue(this.aiConfigRepository, AiConfigKeys.OPENAI_MODEL, "stored-model");
        setStoredValue(this.aiConfigRepository, AiConfigKeys.GOOGLE_TEMPERATURE, "warm");
        setStoredValue(this.aiConfigRepository, AiConfigKeys.GOOGLE_MAX_TOKENS, "many");
        setStoredValue(this.aiConfigRepository, AiConfigKeys.OLLAMA_TEMPERATURE, "NaN");
        this.entityManager.flush();

        final var config = this.aiConfigService.getEffectiveConfig();

        assertEquals("stored-model", config.get(AiConfigKeys.OPENAI_MODEL));
        assertEquals(defaults().get(AiConfigKeys.GOOGLE_TEMPERATURE), config.get(AiConfigKeys.GOOGLE_TEMPERATURE));
        assertEquals(defaults().get(AiConfigKeys.GOOGLE_MAX_TOKENS), config.get(AiConfigKeys.GOOGLE_MAX_TOKENS));
        assertEquals(defaults().get(AiConfigKeys.OLLAMA_TEMPERATURE), config.get(AiConfigKeys.OLLAMA_TEMPERATURE));
    }

    @ParameterizedTest
    @CsvSource({ "ai.tutor.enabled, 1, true", "ai.tutor.enabled, TRUE, true", "ai.tutor.enabled, ' True ', true",
            "ai.tutor.enabled, 0, false", "ai.tutor.enabled, FALSE, false", "ai.tutor.enabled, maybe, true",
            "google.temperature, 1, 1.0", "google.max-tokens, +500, 500" })
    @DisplayName("A switch or number is returned as the page's field gives it back, however the row spells it")
    @TestTransaction
    void spellingIsNormalised(final String key, final String stored, final String expected) {
        setStoredValue(this.aiConfigRepository, key, stored);
        this.entityManager.flush();

        assertEquals(expected, this.aiConfigService.getEffectiveConfig().get(key));
    }

    @Test
    @DisplayName("Without a transaction the first call fills the cache, so a second reads no row")
    void secondCallReadsNoRow() {
        final var first = this.aiConfigService.getEffectiveConfig();
        clearInvocations(this.aiConfigRepository);

        final var second = this.aiConfigService.getEffectiveConfig();

        assertEquals(first, second);
        verify(this.aiConfigRepository, never()).findByConfigKey(anyString());
    }

    @Test
    @DisplayName("Without a transaction, after clearCache the next call reads every row again")
    void clearCacheMakesTheNextCallReadEveryRow() {
        this.aiConfigService.getEffectiveConfig();
        this.aiConfigService.clearCache();
        clearInvocations(this.aiConfigRepository);

        this.aiConfigService.getEffectiveConfig();

        for (final var key : defaults().keySet()) {
            verify(this.aiConfigRepository, atLeastOnce()).findByConfigKey(key);
        }
    }
}
