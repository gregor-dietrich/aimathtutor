package de.vptr.aimathtutor.repository;

import java.util.Optional;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import de.vptr.aimathtutor.entity.AiConfigEntity;

/**
 * Repository for managing AI configuration entities. Provides database access and query operations for AI configuration
 * settings.
 */
@ApplicationScoped
public class AiConfigRepository extends AbstractRepository {

    /**
     * Retrieves a configuration entry by its key.
     *
     * @param configKey
     *            the configuration key to search for
     * @return an Optional containing the entity if found, empty otherwise
     */
    @Transactional
    public Optional<AiConfigEntity> findByConfigKey(@Nullable final String configKey) {
        if (configKey == null) {
            return Optional.empty();
        }
        final var q = this.em.createNamedQuery("AiConfig.findByKey", AiConfigEntity.class);
        q.setParameter("key", configKey);
        final var results = q.getResultList();
        return results.isEmpty() ? Optional.empty() : Optional.of(results.get(0));
    }

    /**
     * Persists a new AI configuration entity or updates an existing one.
     *
     * @param entity
     *            the entity to persist or update
     */
    @Transactional
    public void persist(final AiConfigEntity entity) {
        this.em.persist(entity);
    }

    /**
     * Updates an existing AI configuration entity.
     *
     * @param entity
     *            the entity to update
     * @return the merged entity
     */
    @Transactional
    public AiConfigEntity update(final AiConfigEntity entity) {
        return this.em.merge(entity);
    }
}
