package de.vptr.aimathtutor.repository;

import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import de.vptr.aimathtutor.entity.AiInteractionEntity;

/**
 * Repository for managing AI interaction entities. Provides database access and query operations for AI interactions
 * including find by session ID.
 */
@ApplicationScoped
public class AiInteractionRepository extends AbstractRepository {

    /**
     * Retrieves one page of the AI interactions of a student session, oldest first (by creation time, then ID).
     *
     * @param sessionId
     *            the session ID to filter by; null values return empty list
     * @param page
     *            the page number (0-indexed)
     * @param pageSize
     *            the number of interactions per page
     * @return a list of {@link AiInteractionEntity} objects for the session; empty past the last page
     */
    public List<AiInteractionEntity> findBySessionId(final String sessionId, final int page, final int pageSize) {
        if (sessionId == null) {
            return List.of();
        }
        final var q = this.em.createNamedQuery("AiInteraction.findBySessionId", AiInteractionEntity.class);
        q.setParameter("s", sessionId);
        q.setFirstResult(page * pageSize);
        q.setMaxResults(pageSize);
        return q.getResultList();
    }

    /**
     * Persists an AI interaction entity to the database.
     *
     * @param interaction
     *            the AI interaction to persist
     */
    @Transactional
    public void persist(final AiInteractionEntity interaction) {
        this.em.persist(interaction);
    }
}
