package de.vptr.aimathtutor.service.ai;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Objects;

import jakarta.inject.Inject;
import jakarta.validation.ValidationException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.vptr.aimathtutor.dto.AiConfigDto.ConfigCategory;
import de.vptr.aimathtutor.dto.AiConfigDto.ConfigType;
import de.vptr.aimathtutor.dto.AiConfigUpdateDto;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.entity.AiConfigEntity;
import de.vptr.aimathtutor.repository.AiConfigRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.TestSessionCredentials;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

/** The type checks {@link AiConfigService} runs on a saved value: what it accepts and the message of each refusal. */
@QuarkusTest
@DisplayName("AiConfigService value type checks")
class AiConfigValueTypeTest {

    private static final String KEY = "test.typed";

    @Inject
    AiConfigService aiConfigService;

    @Inject
    AiConfigRepository aiConfigRepository;

    @Inject
    UserRepository userRepository;

    private SessionCredentials credentials;

    @BeforeEach
    void setUp() {
        this.aiConfigService.clearCache();
        // The seeded admin, so the session credentials' stamp matches its stored password hash
        this.credentials = TestSessionCredentials
                .of(Objects.requireNonNull(this.userRepository.findByUsername("admin"), "Seeded admin should exist"));
    }

    @AfterEach
    void tearDown() {
        this.aiConfigService.clearCache();
    }

    private void persistTypedConfig(final ConfigType type) {
        final var entity = new AiConfigEntity(KEY, "1", type, ConfigCategory.GENERAL);
        this.aiConfigRepository.persist(entity);
    }

    @ParameterizedTest(name = "\"{0}\" is accepted")
    @ValueSource(strings = { "TRUE", " true ", "False", " 1 " })
    @DisplayName("a BOOLEAN setting accepts any case and surrounding whitespace")
    @TestTransaction
    void testBooleanIgnoresCaseAndWhitespace(final String value) {
        this.persistTypedConfig(ConfigType.BOOLEAN);

        assertDoesNotThrow(() -> this.aiConfigService.updateMultipleConfigs(List.of(new AiConfigUpdateDto(KEY, value)),
                this.credentials));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|',
            value = { "INTEGER|not_a_number|Value must be a valid integer for key 'test.typed', got: not_a_number",
                    "DOUBLE|not_a_double|Value must be a valid decimal for key 'test.typed', got: not_a_double",
                    "BOOLEAN|Maybe|Value must be boolean (true/false/1/0) for key 'test.typed', got: Maybe" })
    @DisplayName("a refused value names the key and the offending value")
    @TestTransaction
    void testRefusalMessages(final ConfigType type, final String value, final String expectedMessage) {
        this.persistTypedConfig(type);

        final var ex = assertThrows(ValidationException.class, () -> this.aiConfigService
                .updateMultipleConfigs(List.of(new AiConfigUpdateDto(KEY, value)), this.credentials));
        assertEquals(expectedMessage, ex.getMessage());
    }

    @Test
    @DisplayName("a saved value holding U+0000 is refused with the NUL message and nothing is stored")
    @TestTransaction
    void testNulCharacterRefused() {
        this.persistTypedConfig(ConfigType.STRING);

        final var ex = assertThrows(ValidationException.class, () -> this.aiConfigService.updateMultipleConfigs(
                List.of(new AiConfigUpdateDto(KEY, "a" + Character.toString(0) + "b")), this.credentials));

        assertEquals(AppConstants.NUL_CHARACTER_MESSAGE, ex.getMessage());
        assertEquals("1", this.aiConfigRepository.findByConfigKey(KEY).orElseThrow().configValue);
    }
}
