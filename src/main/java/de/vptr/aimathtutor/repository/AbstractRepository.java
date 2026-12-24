package de.vptr.aimathtutor.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;

/**
 * Abstract base class for all repository implementations. Provides common functionality for database access and named
 * query execution.
 */
@ApplicationScoped
public abstract class AbstractRepository {

    @Inject
    protected EntityManager em;

    /**
     * Executes a named query and retrieves all results of the specified type.
     *
     * @param <T>
     *            the type of entities to retrieve
     * @param name
     *            the name of the persistent named query
     * @param type
     *            the entity class type
     * @return a list of all results from the named query
     */
    protected <T> List<T> listNamed(final String name, final Class<T> type) {
        final TypedQuery<T> q = this.em.createNamedQuery(name, type);
        return q.getResultList();
    }

    /**
     * The conditions that keep a timestamp within whole days, both ends included.
     *
     * @param cb
     *            the builder of the query
     * @param column
     *            the timestamp to restrict
     * @param startDate
     *            the first day to include, or null for no lower bound
     * @param endDate
     *            the last day to include, or null for no upper bound
     * @return one predicate per set date
     */
    protected static List<Predicate> dayRange(final CriteriaBuilder cb, final Expression<LocalDateTime> column,
            @Nullable final LocalDate startDate, @Nullable final LocalDate endDate) {
        final var conditions = new ArrayList<Predicate>();
        if (startDate != null) {
            conditions.add(cb.greaterThanOrEqualTo(column, startDate.atStartOfDay()));
        }
        if (endDate != null) {
            conditions.add(cb.lessThan(column, endDate.plusDays(1).atStartOfDay()));
        }
        return conditions;
    }

    /**
     * Flushes the current persistence context to the database.
     */
    public void flush() {
        this.em.flush();
    }

}
