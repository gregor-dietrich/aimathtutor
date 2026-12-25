package de.vptr.aimathtutor.service.ai;

import static de.vptr.aimathtutor.service.ai.AiConfigTestSupport.defaults;
import static de.vptr.aimathtutor.service.ai.AiConfigTestSupport.deleteCommittedKey;
import static de.vptr.aimathtutor.service.ai.AiConfigTestSupport.restoreDefaultRows;
import static de.vptr.aimathtutor.service.ai.AiConfigTestSupport.setStoredValue;
import static de.vptr.aimathtutor.service.ai.AiConfigTestSupport.snapshotDefaultRows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;
import static org.mockito.Mockito.doAnswer;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.RollbackException;
import jakarta.validation.ValidationException;

import org.hibernate.HibernateException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.vptr.aimathtutor.dto.AiConfigDto.ConfigCategory;
import de.vptr.aimathtutor.dto.AiConfigDto.ConfigType;
import de.vptr.aimathtutor.dto.AiConfigUpdateDto;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.entity.AiConfigEntity;
import de.vptr.aimathtutor.repository.AiConfigRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.service.ai.AiConfigTestSupport.StoredRow;
import de.vptr.aimathtutor.util.TestSessionCredentials;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;

/**
 * A save carrying the values its page loaded is refused as a whole when one of those settings has changed since. The
 * tests that commit restore the stored values.
 */
@QuarkusTest
@DisplayName("AiConfigService stale save")
class AiConfigStaleSaveTest {

    private static final String MODEL_KEY = AiConfigKeys.GOOGLE_MODEL;
    private static final String OTHER_KEY = AiConfigKeys.OPENAI_MODEL;
    private static final String TEMPERATURE_KEY = AiConfigKeys.GOOGLE_TEMPERATURE;
    private static final String PARKED_KEY = "test.parked-" + UUID.randomUUID();
    private static final String LOADED = "loaded-model";
    private static final String THEIRS = "their-model";
    private static final String MINE = "my-model";

    @Inject
    AiConfigService aiConfigService;

    @InjectSpy
    AiConfigRepository aiConfigRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    EntityManager entityManager;

    private Map<String, StoredRow> original = Map.of();

    private SessionCredentials credentials;

    @BeforeEach
    void snapshot() {
        this.original = snapshotDefaultRows(this.aiConfigRepository);
        this.credentials = QuarkusTransaction.requiringNew().call(() -> TestSessionCredentials
                .of(Objects.requireNonNull(this.userRepository.findByUsername("admin"), "Seeded admin")));
        this.aiConfigService.clearCache();
    }

    @AfterEach
    void restore() {
        restoreDefaultRows(this.aiConfigRepository, this.entityManager, this.original);
        this.aiConfigService.clearCache();
    }

    /** Commits a value without the service, so nothing is evicted. */
    private void commit(final String key, final String value) {
        QuarkusTransaction.requiringNew().run(() -> setStoredValue(this.aiConfigRepository, key, value));
    }

    private String stored(final String key) {
        return QuarkusTransaction.requiringNew()
                .call(() -> this.aiConfigRepository.findByConfigKey(key).orElseThrow().configValue);
    }

    private void save(final AiConfigUpdateDto... updates) {
        this.aiConfigService.updateMultipleConfigs(List.of(updates), this.credentials);
    }

    private void assertRefused(final String keys, final AiConfigUpdateDto... updates) {
        final var refusal = assertThrowsExactly(ValidationException.class, () -> this.save(updates));
        assertEquals(
                "Nothing was saved. Changed since this page was loaded: " + keys
                        + ". Reload the page and edit again; copy your text first if you want to keep it.",
                refusal.getMessage());
    }

    @Test
    @DisplayName("One stale setting refuses the whole save and is the only one named")
    void oneStaleSettingRefusesTheWholeSave() {
        this.commit(MODEL_KEY, THEIRS);
        this.commit(OTHER_KEY, LOADED);

        this.assertRefused("'google.model'", new AiConfigUpdateDto(OTHER_KEY, MINE, LOADED),
                new AiConfigUpdateDto(MODEL_KEY, MINE, LOADED));

        assertEquals(THEIRS, this.stored(MODEL_KEY));
        assertEquals(LOADED, this.stored(OTHER_KEY));
    }

    @Test
    @DisplayName("Every stale setting is named, in the order of the updates")
    void everyStaleSettingIsNamed() {
        this.commit(TEMPERATURE_KEY, "1.1");
        this.commit(MODEL_KEY, THEIRS);

        this.assertRefused("'google.temperature', 'google.model'", new AiConfigUpdateDto(TEMPERATURE_KEY, "0.3", "0.9"),
                new AiConfigUpdateDto(MODEL_KEY, MINE, LOADED));
    }

    @Test
    @DisplayName("A change of another setting neither refuses the save nor is undone by it")
    void otherSettingChangedMeanwhileIsKept() {
        this.commit(MODEL_KEY, LOADED);
        this.commit(OTHER_KEY, THEIRS);

        this.save(new AiConfigUpdateDto(MODEL_KEY, MINE, LOADED));

        assertEquals(MINE, this.stored(MODEL_KEY));
        assertEquals(THEIRS, this.stored(OTHER_KEY));
    }

    @Test
    @DisplayName("A setting that already holds the new value does not refuse the save")
    void alreadyStoredValueIsAccepted() {
        this.commit(MODEL_KEY, MINE);
        this.commit(OTHER_KEY, LOADED);

        this.save(new AiConfigUpdateDto(MODEL_KEY, MINE, LOADED), new AiConfigUpdateDto(OTHER_KEY, MINE, LOADED));

        assertEquals(MINE, this.stored(MODEL_KEY));
        assertEquals(MINE, this.stored(OTHER_KEY));
    }

    @Test
    @DisplayName("A setting that already holds the new value does not let a stale one through, and is not named")
    void alreadyStoredValueExcusesNoStaleOne() {
        this.commit(MODEL_KEY, MINE);
        this.commit(OTHER_KEY, THEIRS);

        this.assertRefused("'openai.model'", new AiConfigUpdateDto(MODEL_KEY, MINE, LOADED),
                new AiConfigUpdateDto(OTHER_KEY, MINE, LOADED));

        assertEquals(THEIRS, this.stored(OTHER_KEY));
    }

    @Test
    @DisplayName("The default loaded for a missing row is not stale")
    @TestTransaction
    void defaultOfMissingRowIsNotStale() {
        this.entityManager.remove(this.aiConfigRepository.findByConfigKey(MODEL_KEY).orElseThrow());
        this.entityManager.flush();

        this.save(new AiConfigUpdateDto(MODEL_KEY, MINE, defaults().get(MODEL_KEY)));

        assertEquals(MINE, this.aiConfigRepository.findByConfigKey(MODEL_KEY).orElseThrow().configValue);
    }

    @ParameterizedTest
    @ValueSource(strings = { "1", "TRUE" })
    @DisplayName("A row spelled otherwise than the page shows it is not stale")
    void normalisedTutorSwitchIsNotStale(final String spelling) {
        this.commit(AiConfigKeys.AI_TUTOR_ENABLED, spelling);

        this.save(new AiConfigUpdateDto(AiConfigKeys.AI_TUTOR_ENABLED, "false", "true"));

        assertEquals("false", this.stored(AiConfigKeys.AI_TUTOR_ENABLED));
    }

    @Test
    @DisplayName("A refusal evicts a value cached before a row changed behind the service's back")
    void refusalEvictsTheCachedValue() {
        this.commit(MODEL_KEY, LOADED);
        assertEquals(LOADED, this.aiConfigService.getEffectiveConfig().get(MODEL_KEY));
        this.commit(MODEL_KEY, THEIRS);
        assertEquals(LOADED, this.aiConfigService.getEffectiveConfig().get(MODEL_KEY), "The old value is cached");

        this.assertRefused("'google.model'", new AiConfigUpdateDto(MODEL_KEY, MINE, LOADED));

        assertEquals(THEIRS, this.aiConfigService.getEffectiveConfig().get(MODEL_KEY));
    }

    @Test
    @DisplayName("Of two overlapping saves that both pass the stale check, the later one fails and overwrites nothing")
    void overlappingSaveFailsOnTheVersion() {
        this.commit(MODEL_KEY, LOADED);
        final var overtaken = new AtomicBoolean();
        // The other write commits right after the stale check's read of the row
        doAnswer(invocation -> {
            final var row = invocation.callRealMethod();
            if (overtaken.compareAndSet(false, true)) {
                this.commit(MODEL_KEY, THEIRS);
            }
            return row;
        }).when(this.aiConfigRepository).findByConfigKey(MODEL_KEY);
        final var updates = List.of(new AiConfigUpdateDto(MODEL_KEY, MINE, LOADED));

        // Not a refusal: the flush of the outdated row fails the commit, which the caller gets as an unexpected error
        final RuntimeException failure;
        try {
            failure = assertThrows(RuntimeException.class,
                    () -> this.aiConfigService.persistMultipleConfigUpdates(updates, this.credentials));
        } finally {
            // The clean-up reads through the stub, which must not write the row again
            overtaken.set(true);
        }

        // The version check: with a write in between that leaves the version alone, the commit succeeds
        final var rollback = assertInstanceOf(RollbackException.class, failure.getCause());
        assertInstanceOf(HibernateException.class, rollback.getCause());
        assertEquals(THEIRS, this.stored(MODEL_KEY));
    }

    @Test
    @DisplayName("A row another save inserts after the stale check found none is not overwritten")
    void rowInsertedMeanwhileIsNotOverwritten() {
        final var inserted = new AtomicBoolean();
        this.renameKey(MODEL_KEY, PARKED_KEY);
        try {
            doAnswer(invocation -> {
                final var row = invocation.callRealMethod();
                if (inserted.compareAndSet(false, true)) {
                    QuarkusTransaction.requiringNew().run(() -> this.aiConfigRepository
                            .persist(new AiConfigEntity(MODEL_KEY, THEIRS, ConfigType.STRING, ConfigCategory.GOOGLE)));
                }
                return row;
            }).when(this.aiConfigRepository).findByConfigKey(MODEL_KEY);
            final var updates = List.of(new AiConfigUpdateDto(MODEL_KEY, MINE, defaults().get(MODEL_KEY)));

            assertThrows(RuntimeException.class,
                    () -> this.aiConfigService.persistMultipleConfigUpdates(updates, this.credentials));

            assertEquals(THEIRS, this.stored(MODEL_KEY));
        } finally {
            // The clean-up reads through the stub, which must not insert the row again
            inserted.set(true);
            deleteCommittedKey(this.aiConfigRepository, this.entityManager, MODEL_KEY);
            this.renameKey(PARKED_KEY, MODEL_KEY);
        }
    }

    /** Commits a new key for a row, so that the test finds none under the old one and the row survives it. */
    private void renameKey(final String from, final String to) {
        QuarkusTransaction.requiringNew()
                .run(() -> this.aiConfigRepository.findByConfigKey(from).orElseThrow().configKey = to);
    }
}
