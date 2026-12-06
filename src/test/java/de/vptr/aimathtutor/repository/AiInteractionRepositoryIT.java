package de.vptr.aimathtutor.repository;

import java.util.List;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.entity.AiInteractionEntity;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Integration tests for {@link AiInteractionRepository}.
 */
@QuarkusTest
public class AiInteractionRepositoryIT extends AbstractRepositoryIT {

    @Inject
    AiInteractionRepository aiInteractionRepository;

    @Inject
    EntityManager em;

    private AiInteractionEntity createInteraction(final String sessionId, final String suffix) {
        final AiInteractionEntity interaction = new AiInteractionEntity();
        interaction.sessionId = sessionId;
        interaction.eventType = "simplify_" + suffix;
        interaction.feedbackType = "POSITIVE";
        interaction.actionCorrect = true;
        this.aiInteractionRepository.persist(interaction);
        return interaction;
    }

    private static List<String> eventTypes(final List<AiInteractionEntity> interactions) {
        return interactions.stream().map(r -> r.eventType).toList();
    }

    @Test
    @TestTransaction
    public void testFindBySessionId_found() {
        final String sessionId = "sess-found-" + UUID.randomUUID();
        this.createInteraction(sessionId, "fsess");
        final List<AiInteractionEntity> result = this.aiInteractionRepository.findBySessionId(sessionId, 0, 50);
        Assertions.assertFalse(result.isEmpty());
        Assertions.assertTrue(result.stream().anyMatch(r -> sessionId.equals(r.sessionId)));
    }

    @Test
    @TestTransaction
    public void testFindBySessionId_orderedByCreatedThenId() {
        final String sessionId = "sess-order-" + UUID.randomUUID();
        final var first = this.createInteraction(sessionId, "a");
        this.createInteraction(sessionId, "b");
        final var third = this.createInteraction(sessionId, "c");
        // Rows of one transaction share `created`, so ties fall back to the id; the oldest row is made the last id
        this.em.flush();
        this.em.createNativeQuery("UPDATE ai_interactions SET created = created + interval '1 hour' WHERE id = :i")
                .setParameter("i", first.id).executeUpdate();
        this.em.createNativeQuery("UPDATE ai_interactions SET created = created - interval '1 hour' WHERE id = :i")
                .setParameter("i", third.id).executeUpdate();
        this.em.clear();

        final var result = this.aiInteractionRepository.findBySessionId(sessionId, 0, 50);

        Assertions.assertEquals(List.of("simplify_c", "simplify_b", "simplify_a"), eventTypes(result));
    }

    @Test
    @TestTransaction
    public void testFindBySessionId_sameCreatedOrderedById() {
        final String sessionId = "sess-ties-" + UUID.randomUUID();
        for (var i = 0; i < 5; i++) {
            this.createInteraction(sessionId, String.valueOf(i));
        }

        final var result = this.aiInteractionRepository.findBySessionId(sessionId, 0, 50);

        Assertions.assertEquals(List.of("simplify_0", "simplify_1", "simplify_2", "simplify_3", "simplify_4"),
                eventTypes(result));
    }

    @Test
    @TestTransaction
    public void testFindBySessionId_pageBoundaries() {
        final String sessionId = "sess-pages-" + UUID.randomUUID();
        // More than twice the page size in rows of one `created`: without the id tie-break PostgreSQL returned the
        // first page as simplify_1, simplify_0
        for (var i = 0; i < 5; i++) {
            this.createInteraction(sessionId, String.valueOf(i));
        }

        Assertions.assertEquals(List.of("simplify_0", "simplify_1"),
                eventTypes(this.aiInteractionRepository.findBySessionId(sessionId, 0, 2)));
        Assertions.assertEquals(List.of("simplify_2", "simplify_3"),
                eventTypes(this.aiInteractionRepository.findBySessionId(sessionId, 1, 2)));
        Assertions.assertEquals(List.of("simplify_4"),
                eventTypes(this.aiInteractionRepository.findBySessionId(sessionId, 2, 2)));
        Assertions.assertTrue(this.aiInteractionRepository.findBySessionId(sessionId, 3, 2).isEmpty());
    }

    @Test
    @TestTransaction
    public void testFindBySessionId_excludesOtherSessions() {
        final String sessionId = "sess-mine-" + UUID.randomUUID();
        this.createInteraction(sessionId, "mine");
        this.createInteraction("sess-other-" + UUID.randomUUID(), "other");

        final var result = this.aiInteractionRepository.findBySessionId(sessionId, 0, 50);

        Assertions.assertEquals(List.of("simplify_mine"), eventTypes(result));
    }

    @SuppressWarnings("NullAway")
    @Test
    @TestTransaction
    public void testFindBySessionId_null() {
        final List<AiInteractionEntity> result = this.aiInteractionRepository.findBySessionId(null, 0, 50);
        Assertions.assertNotNull(result);
        Assertions.assertTrue(result.isEmpty());
    }

    @Test
    @TestTransaction
    public void testPersist_setsIdAndPublicId() {
        final AiInteractionEntity interaction = new AiInteractionEntity();
        interaction.sessionId = "sess-persist";
        interaction.eventType = "expand";
        interaction.feedbackType = "HINT";
        this.aiInteractionRepository.persist(interaction);
        Assertions.assertNotNull(interaction.id);
        Assertions.assertNotNull(interaction.publicId);
    }
}
