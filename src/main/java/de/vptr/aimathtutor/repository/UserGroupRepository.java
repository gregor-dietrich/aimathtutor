package de.vptr.aimathtutor.repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.criteria.Predicate;
import jakarta.transaction.Transactional;

import de.vptr.aimathtutor.dto.UserGroupFilter;
import de.vptr.aimathtutor.entity.UserGroupEntity;
import de.vptr.aimathtutor.entity.UserGroupMetaEntity;
import de.vptr.aimathtutor.util.SearchPatternUtil;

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
     * Retrieves the user groups that meet all conditions of the filter, newest first (ties: higher id first).
     *
     * @param filter
     *            the conditions; see {@link UserGroupFilter}
     * @return the matching groups, each once
     */
    public List<UserGroupEntity> findFiltered(final UserGroupFilter filter) {
        final var cb = this.em.getCriteriaBuilder();
        final var query = cb.createQuery(UserGroupEntity.class);
        final var root = query.from(UserGroupEntity.class);
        final var conditions = new ArrayList<Predicate>();

        final var pattern = cb.parameter(String.class);
        final var name = filter.name();
        if (name != null) {
            conditions.add(cb.like(cb.lower(root.get("name")), cb.lower(pattern), SearchPatternUtil.ESCAPE_CHAR));
        }
        final var userPublicId = filter.userPublicId();
        if (userPublicId != null) {
            // A subquery, not a join, so that a group appears once
            final var memberOf = query.subquery(Long.class);
            final var meta = memberOf.from(UserGroupMetaEntity.class);
            memberOf.select(meta.get("group").get("id"))
                    .where(cb.equal(meta.get("user").get("publicId"), userPublicId));
            conditions.add(root.get("id").in(memberOf));
        }

        final var typed = this.em.createQuery(query.select(root).where(conditions.toArray(Predicate[]::new))
                .orderBy(cb.desc(root.get("created")), cb.desc(root.get("id"))));
        if (name != null) {
            typed.setParameter(pattern, SearchPatternUtil.containsPattern(name));
        }
        return typed.getResultList();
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
     *            the user group to persist
     */
    @Transactional
    public void persist(final UserGroupEntity group) {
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
