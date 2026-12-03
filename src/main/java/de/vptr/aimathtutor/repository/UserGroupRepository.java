package de.vptr.aimathtutor.repository;

import java.util.List;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import de.vptr.aimathtutor.entity.UserGroupEntity;

/**
 * Repository for managing user group entities. Provides database access and query operations for user groups including
 * find, search, persist, and delete operations.
 */
@ApplicationScoped
public class UserGroupRepository extends AbstractRepository {

    /**
     * Retrieves all user groups from the database.
     *
     * @return a list of all {@link UserGroupEntity} objects
     */
    public List<UserGroupEntity> findAll() {
        return this.listNamed("UserGroup.findAll", UserGroupEntity.class);
    }

    /**
     * Retrieves a user group by its public identifier.
     *
     * @param publicId
     *            the public ID of the group
     * @return an {@link Optional} containing the group if found, empty otherwise
     */
    public Optional<UserGroupEntity> findByPublicId(final String publicId) {
        if (publicId == null) {
            return Optional.empty();
        }
        final var q = this.em.createNamedQuery("UserGroup.findByPublicId", UserGroupEntity.class);
        q.setParameter("p", publicId);
        q.setMaxResults(1);
        return q.getResultStream().findFirst();
    }

    /**
     * Searches user groups whose name matches a {@code LIKE} pattern, case-insensitively (PostgreSQL lowers both),
     * newest first.
     *
     * @param pattern
     *            a {@code LIKE} pattern with {@code !} as its escape character, as
     *            {@code SearchPatternUtil.containsPattern} builds it
     * @return the matching groups
     */
    public List<UserGroupEntity> search(final String pattern) {
        final var q = this.em.createNamedQuery("UserGroup.searchByName", UserGroupEntity.class);
        q.setParameter("s", pattern);
        return q.getResultList();
    }

    /**
     * Persists a user group entity to the database.
     *
     * @param group
     *            the user group to persist; null values are ignored
     */
    @Transactional
    public void persist(final UserGroupEntity group) {
        if (group == null) {
            return;
        }
        this.em.persist(group);
    }

    /**
     * Deletes a user group by its public identifier.
     *
     * @param publicId
     *            the public ID of the user group to delete
     * @return true if the user group was successfully deleted, false if not found
     */
    @Transactional
    public boolean deleteByPublicId(final String publicId) {
        final UserGroupEntity e = this.findByPublicId(publicId).orElse(null);
        if (e == null) {
            return false;
        }
        this.em.remove(e);
        return true;
    }
}
