package de.vptr.aimathtutor.service.ai;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.annotation.Nullable;
import jakarta.persistence.EntityManager;

import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.repository.AiConfigRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;

/** Shared helpers of the AI-config tests. */
final class AiConfigTestSupport {

    private AiConfigTestSupport() {
    }

    /** Deletes a committed key, if present, in a short transaction of its own. */
    static void deleteCommittedKey(final AiConfigRepository repository, final EntityManager entityManager,
            final String key) {
        QuarkusTransaction.requiringNew().run(() -> repository.findByConfigKey(key).ifPresent(entityManager::remove));
    }

    /** The built-in defaults by key. */
    static Map<String, String> defaults() {
        return AiConfigService.defaultUpdates().stream()
                .collect(Collectors.toMap(update -> update.configKey, update -> update.configValue));
    }

    /** A default key's row as found: its value and the id of the user who last updated it, either possibly null. */
    record StoredRow(@Nullable String value, @Nullable Long updatedById) {
    }

    /** The committed rows of the default keys by key; a key without a row is absent. */
    static Map<String, StoredRow> snapshotDefaultRows(final AiConfigRepository repository) {
        return QuarkusTransaction.requiringNew().call(() -> {
            final var rows = new HashMap<String, StoredRow>();
            defaults().keySet().forEach(key -> repository.findByConfigKey(key).ifPresent(entity -> rows.put(key,
                    new StoredRow(entity.configValue, entity.lastUpdatedBy == null ? null : entity.lastUpdatedBy.id))));
            return Map.copyOf(rows);
        });
    }

    /**
     * Puts the committed rows of the default keys back as {@link #snapshotDefaultRows} found them: the value and the
     * user who last updated each row that existed, and no row for a key that had none. A row the test deleted is not
     * created again, and {@code version} and {@code last_edit} are not restored, as the database sets them on every
     * write.
     */
    static void restoreDefaultRows(final AiConfigRepository repository, final EntityManager entityManager,
            final Map<String, StoredRow> original) {
        QuarkusTransaction.requiringNew().run(() -> defaults().keySet().forEach(key -> {
            final var row = repository.findByConfigKey(key);
            final var stored = original.get(key);
            if (stored == null) {
                row.ifPresent(entityManager::remove);
            } else {
                row.ifPresent(entity -> {
                    entity.configValue = stored.value();
                    entity.lastUpdatedBy = stored.updatedById() == null ? null
                            : entityManager.getReference(UserEntity.class, stored.updatedById());
                });
            }
        }));
    }

    /** Sets the value of an existing row through the repository. */
    static void setStoredValue(final AiConfigRepository repository, final String key, final String value) {
        final var entity = repository.findByConfigKey(key).orElseThrow();
        entity.configValue = value;
        repository.update(entity);
    }
}
