package de.vptr.aimathtutor.repository;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.dto.AiConfigDto.ConfigCategory;
import de.vptr.aimathtutor.dto.AiConfigDto.ConfigType;
import de.vptr.aimathtutor.entity.AiConfigEntity;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Integration tests for {@link AiConfigRepository}.
 */
@QuarkusTest
public class AiConfigRepositoryIT {

    @Inject
    AiConfigRepository aiConfigRepository;

    private AiConfigEntity createConfig(final String suffix) {
        final AiConfigEntity config = new AiConfigEntity("test.key." + suffix, "test_value_" + suffix,
                ConfigType.STRING, ConfigCategory.GENERAL, "Test config " + suffix);
        this.aiConfigRepository.persist(config);
        return config;
    }

    @Test
    @TestTransaction
    public void testFindByConfigKey_found() {
        final AiConfigEntity config = this.createConfig("fkey");
        final Optional<AiConfigEntity> found =
                this.aiConfigRepository.findByConfigKey(Objects.requireNonNull(config.configKey));
        Assertions.assertTrue(found.isPresent());
        Assertions.assertEquals(config.configKey, found.get().configKey);
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testFindByConfigKey_notFound() {
        Assertions.assertTrue(this.aiConfigRepository.findByConfigKey("nonexistent.key").isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testFindByConfigKey_null() {
        Assertions.assertTrue(this.aiConfigRepository.findByConfigKey(null).isEmpty());
    }

    @Test
    @TestTransaction
    public void testPersist_config() {
        final AiConfigEntity config = new AiConfigEntity("test.key.persist_" + UUID.randomUUID(), "persist_value",
                ConfigType.INTEGER, ConfigCategory.OLLAMA);
        this.aiConfigRepository.persist(config);
        Assertions.assertNotNull(config.id);
        Assertions.assertNotNull(config.publicId);
    }

    @Test
    @TestTransaction
    public void testUpdate_config() {
        final AiConfigEntity config = this.createConfig("upd");
        config.configValue = "updated_value";
        final Optional<AiConfigEntity> found =
                this.aiConfigRepository.findByConfigKey(Objects.requireNonNull(config.configKey));
        Assertions.assertTrue(found.isPresent());
        Assertions.assertEquals("updated_value", found.get().configValue);
    }
}
