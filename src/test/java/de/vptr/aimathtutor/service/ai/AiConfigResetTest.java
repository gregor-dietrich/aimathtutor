package de.vptr.aimathtutor.service.ai;

import static de.vptr.aimathtutor.service.ai.AiConfigTestSupport.defaults;
import static de.vptr.aimathtutor.service.ai.AiConfigTestSupport.restoreDefaultRows;
import static de.vptr.aimathtutor.service.ai.AiConfigTestSupport.setStoredValue;
import static de.vptr.aimathtutor.service.ai.AiConfigTestSupport.snapshotDefaultRows;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.repository.AiConfigRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.service.ai.AiConfigTestSupport.StoredRow;
import de.vptr.aimathtutor.util.TestSessionCredentials;
import io.quarkus.arc.ClientProxy;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.InjectMock;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

/**
 * "Reset to Defaults" writes the built-in defaults without validating them, so it needs no DNS lookup, and a test
 * proves that the constants pass a normal save's validation. The tests that commit restore the stored values.
 */
@QuarkusTest
@DisplayName("AiConfigService reset to defaults")
class AiConfigResetTest {

    private static final String TEMPERATURE_KEY = AiConfigKeys.GOOGLE_TEMPERATURE;
    private static final String SEEDED_VALUE = "1.7";

    @Inject
    AiConfigService aiConfigService;

    @Inject
    AiConfigRepository aiConfigRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    EntityManager entityManager;

    @InjectMock
    HostResolver hostResolver;

    /** The committed rows of the default keys before the test. */
    private Map<String, StoredRow> original = Map.of();

    @BeforeEach
    void snapshot() {
        this.original = snapshotDefaultRows(this.aiConfigRepository);
        this.aiConfigService.clearCache();
    }

    @AfterEach
    void restore() {
        restoreDefaultRows(this.aiConfigRepository, this.entityManager, this.original);
        this.aiConfigService.clearCache();
    }

    private SessionCredentials credentialsOf(final String username) {
        return TestSessionCredentials
                .of(Objects.requireNonNull(this.userRepository.findByUsername(username), "Seeded user"));
    }

    private void assertTemperatureUnchanged() {
        this.entityManager.flush();
        this.entityManager.clear();
        final var stored = this.aiConfigRepository.findByConfigKey(TEMPERATURE_KEY).map(entity -> entity.configValue);
        assertEquals(SEEDED_VALUE, stored.orElseThrow());
    }

    @Test
    @DisplayName("Reset commits every default where no host resolves, and resolves nothing")
    void resetWithoutDnsRestoresAllDefaults() throws UnknownHostException {
        when(this.hostResolver.resolveAll(anyString())).thenThrow(new UnknownHostException("no DNS"));
        final var credentials = QuarkusTransaction.requiringNew().call(() -> {
            setStoredValue(this.aiConfigRepository, TEMPERATURE_KEY, SEEDED_VALUE);
            setStoredValue(this.aiConfigRepository, AiConfigKeys.OPENAI_API_BASE_URL, "https://api.openai.com/v1/beta");
            setStoredValue(this.aiConfigRepository, AiConfigKeys.PROMPT_TUTORING_PREFIX,
                    "changed " + UUID.randomUUID());
            return this.credentialsOf("admin");
        });
        this.aiConfigService.clearCache();

        this.aiConfigService.resetToDefaults(credentials);

        this.aiConfigService.clearCache();
        assertEquals(defaults(), this.aiConfigService.getEffectiveConfig());
        verifyNoInteractions(this.hostResolver);
    }

    @Test
    @DisplayName("Reset writes the default URL although the Google allow-list no longer holds its host")
    void resetIgnoresNarrowedAllowList() {
        final var credentials = QuarkusTransaction.requiringNew().call(() -> {
            setStoredValue(this.aiConfigRepository, AiConfigKeys.GOOGLE_API_BASE_URL, "https://gateway.example");
            return this.credentialsOf("admin");
        });
        final var bean = ClientProxy.unwrap(this.aiConfigService);
        final var previous = bean.allowedGoogleHosts;
        bean.allowedGoogleHosts = Set.of("gateway.example");
        try {
            // The narrowing takes effect: a normal save of the default URL is refused
            assertThrows(IllegalArgumentException.class,
                    () -> this.aiConfigService.validateProviderApiUrl(defaults().get(AiConfigKeys.GOOGLE_API_BASE_URL),
                            AiConfigService.ProviderType.GOOGLE));

            this.aiConfigService.resetToDefaults(credentials);
        } finally {
            bean.allowedGoogleHosts = previous;
        }

        verifyNoInteractions(this.hostResolver);
        this.aiConfigService.clearCache();
        assertEquals(defaults().get(AiConfigKeys.GOOGLE_API_BASE_URL),
                this.aiConfigService.getConfigValue(AiConfigKeys.GOOGLE_API_BASE_URL, null));
    }

    @Test
    @DisplayName("Reset by a user without the AI-config permission is refused and changes nothing")
    @TestTransaction
    void resetWithoutPermissionIsRefused() {
        setStoredValue(this.aiConfigRepository, TEMPERATURE_KEY, SEEDED_VALUE);
        final var student = this.credentialsOf("student1");

        assertThrows(PermissionDeniedException.class, () -> this.aiConfigService.resetToDefaults(student));

        this.assertTemperatureUnchanged();
    }

    @Test
    @DisplayName("Every default passes the full validation of a normal save")
    @TestTransaction
    void defaultsPassSaveValidation() throws UnknownHostException {
        when(this.hostResolver.resolveAll(anyString()))
                .thenReturn(new InetAddress[] { InetAddress.ofLiteral(TestHostResolver.PUBLIC_ADDRESS) });
        final var credentials = this.credentialsOf("admin");

        assertDoesNotThrow(
                () -> this.aiConfigService.updateMultipleConfigs(AiConfigService.defaultUpdates(), credentials));
    }
}
