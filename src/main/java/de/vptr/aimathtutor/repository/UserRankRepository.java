package de.vptr.aimathtutor.repository;

import java.util.List;
import java.util.Optional;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import de.vptr.aimathtutor.entity.UserRankEntity;

/**
 * Repository for managing user rank entities. Provides database access and query operations for user ranks including
 * find, search, persist, and delete operations.
 */
@ApplicationScoped
public class UserRankRepository extends AbstractRepository {

    /**
     * Retrieves every user rank, newest first.
     *
     * @return all {@link UserRankEntity} objects
     */
    public List<UserRankEntity> findAll() {
        return this.em.createNamedQuery("UserRank.findAll", UserRankEntity.class).getResultList();
    }

    /**
     * Retrieves a user rank by its public identifier.
     *
     * @param publicId
     *            the public ID of the rank
     * @return an {@link Optional} containing the rank if found, empty otherwise
     */
    public Optional<UserRankEntity> findByPublicId(@Nullable final String publicId) {
        if (publicId == null) {
            return Optional.empty();
        }
        final var q = this.em.createNamedQuery("UserRank.findByPublicId", UserRankEntity.class);
        q.setParameter("p", publicId);
        q.setMaxResults(1);
        return q.getResultStream().findFirst();
    }

    /**
     * Retrieves a user rank by its exact name, as the unique constraint compares it (case-sensitive).
     *
     * @param name
     *            the rank name
     * @return an {@link Optional} containing the rank if found, empty otherwise
     */
    public Optional<UserRankEntity> findByName(final String name) {
        final var q = this.em.createNamedQuery("UserRank.findByName", UserRankEntity.class);
        q.setParameter("n", name);
        q.setMaxResults(1);
        return q.getResultStream().findFirst();
    }

    /**
     * Searches user ranks whose name matches a {@code LIKE} pattern, case-insensitively (PostgreSQL lowers both),
     * newest first.
     *
     * @param pattern
     *            a {@code LIKE} pattern with {@code !} as its escape character, as
     *            {@code SearchPatternUtil.containsPattern} builds it
     * @return the matching ranks
     */
    public List<UserRankEntity> search(final String pattern) {
        final var q = this.em.createNamedQuery("UserRank.searchByName", UserRankEntity.class);
        q.setParameter("s", pattern);
        return q.getResultList();
    }

    /**
     * Persists a user rank entity to the database.
     *
     * @param rank
     *            the user rank to persist; null values are ignored
     */
    @Transactional
    public void persist(final UserRankEntity rank) {
        if (rank == null) {
            return;
        }
        this.em.persist(rank);
    }

    /**
     * Deletes a user rank by its public identifier.
     *
     * @param publicId
     *            the public ID of the user rank to delete
     * @return true if the rank was successfully deleted, false if not found
     */
    @Transactional
    public boolean deleteByPublicId(final String publicId) {
        final UserRankEntity e = this.findByPublicId(publicId).orElse(null);
        if (e == null) {
            return false;
        }
        this.em.remove(e);
        return true;
    }
}
