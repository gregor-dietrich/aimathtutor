package de.vptr.aimathtutor.service.ai;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.validation.ValidationException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.dto.AiConfigUpdateDto;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.repository.AiConfigRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.TestSessionCredentials;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class AiConfigServiceIntegrationTest {

    @Inject
    AiConfigService aiConfigService;

    @Inject
    UserRepository userRepository;

    @Inject
    AiConfigRepository aiConfigRepository;

    private static final String ADMIN_USERNAME = "admin";

    @SuppressWarnings("NullAway")
    private SessionCredentials credentialsFor(final String username) {
        return TestSessionCredentials.of(this.userRepository.findByUsername(username));
    }

    @BeforeEach
    void setUp() {
        this.aiConfigService.clearCache();

        // Ensure admin user exists (seeded by V1__baseline.sql)
        final UserEntity admin = this.userRepository.findByUsername(ADMIN_USERNAME);
        assertNotNull(admin, "Admin user should exist in test database");
    }

    @AfterEach
    void tearDown() {
        this.aiConfigService.clearCache();
    }

    @Test
    @DisplayName("Read seeded integer config value")
    @TestTransaction
    void testGetConfigValueAsIntFromSeed() {
        final Integer value = this.aiConfigService.getConfigValueAsInt("google.max-tokens", 0);
        assertEquals(2000, value);
    }

    @Test
    @DisplayName("Read seeded double config value")
    @TestTransaction
    void testGetConfigValueAsDoubleFromSeed() {
        final Double value = this.aiConfigService.getConfigValueAsDouble("google.temperature", 0.0);
        assertEquals(0.7, value);
    }

    @Test
    @DisplayName("Read seeded boolean config value")
    @TestTransaction
    void testGetConfigValueAsBooleanFromSeed() {
        final Boolean value = this.aiConfigService.getConfigValueAsBoolean("ai.tutor.enabled", false);
        assertTrue(value);
    }

    @Test
    @DisplayName("Read seeded math tutoring postfix prompt, rewritten by V3 to the default")
    @TestTransaction
    void testSeededMathTutoringPostfixMatchesDefault() {
        final var stored =
                this.aiConfigRepository.findByConfigKey(AiConfigKeys.PROMPT_TUTORING_POSTFIX).orElseThrow().configValue;
        assertEquals(AppConstants.PROMPT_MATH_TUTORING_POSTFIX, stored);
        assertFalse(AppConstants.PROMPT_MATH_TUTORING_POSTFIX.contains("suggestedNextSteps"));
    }

    @Test
    @DisplayName("V3 seeds OpenAI's model and token limit at their defaults and removes the OpenAI temperature")
    @TestTransaction
    void testSeededOpenAiSettingsMatchDefaults() {
        for (final var key : List.of(AiConfigKeys.OPENAI_MODEL, AiConfigKeys.OPENAI_MAX_TOKENS)) {
            assertEquals(AiConfigService.defaultValue(key),
                    this.aiConfigRepository.findByConfigKey(key).orElseThrow().configValue, key);
        }
        assertTrue(this.aiConfigRepository.findByConfigKey("openai.temperature").isEmpty());
    }

    @Test
    @DisplayName("Reset to defaults restores seeded values")
    @TestTransaction
    void testResetToDefaults() {
        // Change a seeded value away from default
        this.aiConfigService.updateMultipleConfigs(List.of(new AiConfigUpdateDto("google.temperature", "1.5")),
                this.credentialsFor(ADMIN_USERNAME));
        assertEquals("1.5", this.aiConfigService.getConfigValue("google.temperature", ""));

        // Reset all to defaults
        this.aiConfigService.resetToDefaults(this.credentialsFor(ADMIN_USERNAME));

        // Verify restored
        final String restored = this.aiConfigService.getConfigValue("google.temperature", "");
        assertEquals("0.7", restored);
    }

    @Test
    @DisplayName("Validation rejects out-of-range max-tokens")
    @TestTransaction
    void testValidationRejectsOutOfRangeMaxTokens() {
        assertThrows(ValidationException.class,
                () -> this.aiConfigService.updateMultipleConfigs(
                        List.of(new AiConfigUpdateDto("google.max-tokens", "99999")),
                        this.credentialsFor(ADMIN_USERNAME)));
    }

    @Test
    @DisplayName("Validation failure is a ValidationException that keeps the validation message")
    @TestTransaction
    void testValidationFailureKeepsMessage() {
        final var ex = assertThrows(ValidationException.class,
                () -> this.aiConfigService.updateMultipleConfigs(
                        List.of(new AiConfigUpdateDto("google.temperature", "5.0")),
                        this.credentialsFor(ADMIN_USERNAME)));
        assertNotNull(ex.getMessage());
        assertInstanceOf(IllegalArgumentException.class, ex.getCause());
        assertEquals(ex.getCause().getMessage(), ex.getMessage());
    }

    @Test
    @DisplayName("Validation accepts in-range temperature")
    @TestTransaction
    void testValidationAcceptsInRangeTemperature() {
        assertDoesNotThrow(() -> this.aiConfigService.updateMultipleConfigs(
                List.of(new AiConfigUpdateDto("google.temperature", "1.2")), this.credentialsFor(ADMIN_USERNAME)));
    }

    @Test
    @DisplayName("Permission check rejects non-admin user")
    @TestTransaction
    void testPermissionCheckRejectsNonAdmin() {
        // student1 has rank Student (no exercise/lesson permissions)
        final var studentUsername = "student1";
        final var student = this.userRepository.findByUsername(studentUsername);
        assertNotNull(student, "Student user should exist");

        assertThrows(PermissionDeniedException.class,
                () -> this.aiConfigService.updateMultipleConfigs(
                        List.of(new AiConfigUpdateDto("google.temperature", "0.5")),
                        this.credentialsFor(studentUsername)));
    }
}
