package de.vptr.aimathtutor.repository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.transaction.Transactional;

import de.vptr.aimathtutor.dto.ActivityFilter;
import de.vptr.aimathtutor.entity.StudentSessionEntity;
import de.vptr.aimathtutor.util.SearchPatternUtil;

/**
 * Repository for StudentSessionEntity access. Provides common queries used by the admin and analytics services.
 * Null-safe and returns empty lists when parameters are missing.
 */
@ApplicationScoped
public class StudentSessionRepository extends AbstractRepository {

    /**
     * Find the sessions that meet all conditions of the filter, with user and exercise loaded, newest start first
     * (ties: higher public ID first).
     *
     * @param filter
     *            the conditions; a set text must occur in the student's username or in the exercise title, ignoring
     *            case
     * @return the matching sessions
     */
    public List<StudentSessionEntity> findFiltered(final ActivityFilter filter) {
        final var cb = this.em.getCriteriaBuilder();
        final var query = cb.createQuery(StudentSessionEntity.class);
        final var root = query.from(StudentSessionEntity.class);
        root.fetch("user", JoinType.LEFT);
        root.fetch("exercise", JoinType.LEFT);

        final var pattern = cb.parameter(String.class);
        final var javaPattern = cb.parameter(String.class);
        final var typed = this.em.createQuery(
                query.select(root).where(conditions(cb, root, filter, pattern, javaPattern).toArray(Predicate[]::new))
                        .orderBy(cb.desc(root.get("startTime")), cb.desc(root.get("publicId"))));
        final var text = filter.text();
        if (text != null) {
            typed.setParameter(pattern, SearchPatternUtil.containsPattern(text));
            // Usernames are also matched in Java's lower case, as UserRepository.search explains
            typed.setParameter(javaPattern, SearchPatternUtil.containsPattern(text.toLowerCase(Locale.ROOT)));
        }
        return typed.getResultList();
    }

    /** One predicate per set component of the filter; a set text is matched against the two patterns. */
    private static List<Predicate> conditions(final CriteriaBuilder cb, final Root<StudentSessionEntity> root,
            final ActivityFilter filter, final Expression<String> pattern, final Expression<String> javaPattern) {
        final var conditions = new ArrayList<Predicate>();
        if (filter.text() != null) {
            // Explicit left joins: navigating the path would join inner and drop rows before the OR applies
            final var username = cb.lower(root.join("user", JoinType.LEFT).get("username"));
            final var title = cb.lower(root.join("exercise", JoinType.LEFT).get("title"));
            conditions.add(cb.or(cb.like(username, cb.lower(pattern), SearchPatternUtil.ESCAPE_CHAR),
                    cb.like(username, javaPattern, SearchPatternUtil.ESCAPE_CHAR),
                    cb.like(title, cb.lower(pattern), SearchPatternUtil.ESCAPE_CHAR)));
        }
        conditions.addAll(dayRange(cb, root.get("startTime"), filter.startDate(), filter.endDate()));
        return conditions;
    }

    /**
     * Find a student session by its external session id.
     *
     * @param sessionId
     *            external session identifier
     * @return matching StudentSessionEntity or null if none found or sessionId is null
     */
    @Nullable
    public StudentSessionEntity findBySessionId(@Nullable final String sessionId) {
        if (sessionId == null) {
            return null;
        }
        final var q = this.em.createNamedQuery("StudentSession.findBySessionId", StudentSessionEntity.class);
        q.setParameter("s", sessionId);
        q.setMaxResults(1);
        return q.getResultStream().findFirst().orElse(null);
    }

    /**
     * Find a student session by its external session id with relations eagerly loaded.
     *
     * @param sessionId
     *            external session identifier
     * @return matching StudentSessionEntity or null if none found or sessionId is null
     */
    @Nullable
    public StudentSessionEntity findBySessionIdWithRelations(@Nullable final String sessionId) {
        if (sessionId == null) {
            return null;
        }
        final var q = this.em.createQuery(
                "SELECT s FROM StudentSessionEntity s LEFT JOIN FETCH s.user LEFT JOIN FETCH s.exercise WHERE s.sessionId = :s",
                StudentSessionEntity.class);
        q.setParameter("s", sessionId);
        q.setMaxResults(1);
        return q.getResultStream().findFirst().orElse(null);
    }

    /**
     * Find all sessions for a given user id with relations eagerly loaded.
     *
     * @param userId
     *            database id of the user
     * @return list of sessions, empty list if userId is null or none found
     */
    public List<StudentSessionEntity> findByUserId(final Long userId) {
        if (userId == null) {
            return List.of();
        }
        final var q = this.em.createNamedQuery("StudentSession.findByUserIdWithRelations", StudentSessionEntity.class);
        q.setParameter("u", userId);
        return q.getResultList();
    }

    /**
     * List all student sessions ordered by id descending with relations eagerly loaded.
     *
     * @return list of all student sessions
     */
    public List<StudentSessionEntity> findAll() {
        return this.listNamed("StudentSession.findAllWithRelations", StudentSessionEntity.class);
    }

    /**
     * Find sessions by user and exercise in a single DB query with relations eagerly loaded.
     */
    public List<StudentSessionEntity> findByUserIdAndExerciseId(@Nullable final Long userId,
            @Nullable final Long exerciseId) {
        if (userId == null || exerciseId == null) {
            return List.of();
        }
        final var q = this.em.createNamedQuery("StudentSession.findByUserAndExerciseWithRelations",
                StudentSessionEntity.class);
        q.setParameter("u", userId);
        q.setParameter("e", exerciseId);
        return q.getResultList();
    }

    /**
     * Find sessions that started at or after the provided time with relations eagerly loaded.
     *
     * @param time
     *            lower bound start time (inclusive)
     * @return list of sessions starting at or after time, or empty list on null input
     */
    public List<StudentSessionEntity> findByStartTimeAfter(final LocalDateTime time) {
        if (time == null) {
            return List.of();
        }
        final var q = this.em.createNamedQuery("StudentSession.findByStartTimeAfterWithRelations",
                StudentSessionEntity.class);
        q.setParameter("t", time);
        return q.getResultList();
    }

    /**
     * Find sessions that started before or at the provided time with relations eagerly loaded.
     *
     * @param time
     *            upper bound start time (inclusive)
     * @return list of sessions starting before or at time, or empty list on null input
     */
    public List<StudentSessionEntity> findByStartTimeBefore(final LocalDateTime time) {
        if (time == null) {
            return List.of();
        }
        final var q = this.em.createNamedQuery("StudentSession.findByStartTimeBeforeWithRelations",
                StudentSessionEntity.class);
        q.setParameter("e", time);
        return q.getResultList();
    }

    /**
     * Find sessions for a collection of user IDs with relations eagerly loaded.
     *
     * @param userIds
     *            list of user database ids
     * @return list of sessions, empty list if userIds is null or empty
     */
    public List<StudentSessionEntity> findByUserIdIn(final List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return List.of();
        }
        final var q =
                this.em.createNamedQuery("StudentSession.findByUserIdInWithRelations", StudentSessionEntity.class);
        q.setParameter("ids", userIds);
        return q.getResultList();
    }

    /**
     * Find sessions with start times between the provided range with relations eagerly loaded.
     *
     * @param start
     *            inclusive range start
     * @param end
     *            inclusive range end
     * @return list of sessions in range or empty list on null inputs
     */
    public List<StudentSessionEntity> findByStartTimeBetween(final LocalDateTime start, final LocalDateTime end) {
        if (start == null || end == null) {
            return List.of();
        }
        final var q = this.em.createNamedQuery("StudentSession.findByStartTimeBetweenWithRelations",
                StudentSessionEntity.class);
        q.setParameter("s", start);
        q.setParameter("e", end);
        return q.getResultList();
    }

    /**
     * Count sessions by completion flag.
     *
     * @param completed
     *            true to count completed sessions, false otherwise
     * @return count of matching sessions or 0 if completed is null
     */
    public long countByCompleted(final Boolean completed) {
        if (completed == null) {
            return 0L;
        }
        final var q = this.em.createNamedQuery("StudentSession.countByCompleted", Long.class);
        q.setParameter("c", completed);
        return q.getSingleResult();
    }

    /**
     * Count all student sessions.
     *
     * @return total number of sessions
     */
    public long countAll() {
        final var q = this.em.createNamedQuery("StudentSession.countAll", Long.class);
        return q.getSingleResult();
    }

    /**
     * Search sessions whose student's username or exercise title contains a term, case-insensitively, with relations
     * eagerly loaded.
     *
     * @param term
     *            the trimmed search term, matched literally (its {@code LIKE} metacharacters are escaped)
     * @return matching sessions or empty list if term is null/blank
     */
    public List<StudentSessionEntity> searchByUserOrExerciseTerm(@Nullable final String term) {
        if (term == null || term.isBlank()) {
            return List.of();
        }
        final var q = this.em.createNamedQuery("StudentSession.searchByUserOrExerciseWithRelations",
                StudentSessionEntity.class);
        q.setParameter("p", SearchPatternUtil.containsPattern(term));
        // Usernames are also matched in Java's lower case, as UserRepository.search explains
        q.setParameter("j", SearchPatternUtil.containsPattern(term.toLowerCase(Locale.ROOT)));
        return q.getResultList();
    }

    /**
     * Count distinct active students (users with sessions) since the provided time.
     *
     * @param time
     *            lower bound start time (inclusive)
     * @return count of distinct users with sessions starting at or after time
     */
    public long countActiveStudentsSince(final LocalDateTime time) {
        if (time == null) {
            return 0L;
        }
        final var q = this.em.createNamedQuery("StudentSession.countActiveStudents", Long.class);
        q.setParameter("t", time);
        return q.getSingleResult();
    }

    /**
     * Count distinct active students (users with sessions) in a time range.
     *
     * @param start
     *            inclusive range start
     * @param end
     *            exclusive range end
     * @return count of distinct users with sessions in the range
     */
    public long countActiveStudentsBetween(final LocalDateTime start, final LocalDateTime end) {
        if (start == null || end == null) {
            return 0L;
        }
        final var q = this.em.createNamedQuery("StudentSession.countActiveStudentsBetween", Long.class);
        q.setParameter("s", start);
        q.setParameter("e", end);
        return q.getSingleResult();
    }

    /**
     * Count sessions with start times between the provided range.
     *
     * @param start
     *            inclusive range start
     * @param end
     *            inclusive range end
     * @return count of sessions in range
     */
    public long countByStartTimeBetween(final LocalDateTime start, final LocalDateTime end) {
        if (start == null || end == null) {
            return 0L;
        }
        final var q = this.em.createNamedQuery("StudentSession.countByStartTimeBetween", Long.class);
        q.setParameter("s", start);
        q.setParameter("e", end);
        return q.getSingleResult();
    }

    /**
     * Count sessions with the given completion flag and a start time in the provided range.
     *
     * @param completed
     *            completion flag to match
     * @param start
     *            inclusive range start
     * @param end
     *            inclusive range end
     * @return count of matching sessions, or 0 on null inputs
     */
    public long countByCompletedAndStartTimeBetween(final Boolean completed, final LocalDateTime start,
            final LocalDateTime end) {
        if (completed == null || start == null || end == null) {
            return 0L;
        }
        final var q = this.em.createNamedQuery("StudentSession.countByCompletedAndStartTimeBetween", Long.class);
        q.setParameter("c", completed);
        q.setParameter("s", start);
        q.setParameter("e", end);
        return q.getSingleResult();
    }

    /**
     * Count sessions per start date within an inclusive range, computed in SQL.
     *
     * @param start
     *            inclusive range start
     * @param end
     *            inclusive range end
     * @return list of {@code [LocalDate, count]} pairs, only for dates that have sessions; empty on null inputs
     */
    public List<Object[]> countSessionsPerDay(final LocalDateTime start, final LocalDateTime end) {
        if (start == null || end == null) {
            return List.of();
        }
        final var q = this.em.createNamedQuery("StudentSession.countSessionsPerDay", Object[].class);
        q.setParameter("s", start);
        q.setParameter("e", end);
        return q.getResultList();
    }

    /**
     * Mean over users of each user's own success rate ({@code SUM(correct) / SUM(actions)} across their sessions),
     * counting only users with at least one action. Computed in SQL.
     *
     * @return the mean rate in [0, 1], or 0.0 when no user qualifies
     */
    public double findAverageUserSuccessRate() {
        final var q = this.em.createNamedQuery("StudentSession.averageUserSuccessRate", Double.class);
        final Double avg = q.getSingleResult();
        return avg == null ? 0.0 : avg;
    }

    /**
     * Count sessions with start times in a half-open range [start, end).
     *
     * @param start
     *            inclusive range start
     * @param end
     *            exclusive range end
     * @return count of sessions in range
     */
    public long countByStartTimeGreaterThanEqualAndStartTimeLessThan(final LocalDateTime start,
            final LocalDateTime end) {
        if (start == null || end == null) {
            return 0L;
        }
        final var q = this.em.createNamedQuery("StudentSession.countByStartTimeRangeHalfOpen", Long.class);
        q.setParameter("s", start);
        q.setParameter("e", end);
        return q.getSingleResult();
    }

    /**
     * Count completed sessions per exercise title using a GROUP BY JPQL query.
     *
     * @return list of object arrays containing [exerciseTitle, count]
     */
    public List<Object[]> findCompletedSessionsByExercise() {
        final var q = this.em.createNamedQuery("StudentSession.findCompletedSessionsByExercise", Object[].class);
        return q.getResultList();
    }

    /**
     * Bucket every session by completion-rate accuracy. Returns one row per bucket label with its count, computed
     * entirely in SQL so the full sessions table never has to be materialised in memory.
     *
     * @return list of {@code [bucketLabel, count]} pairs
     */
    public List<Object[]> findCompletionRateBuckets() {
        final var q = this.em.createNamedQuery("StudentSession.findCompletionRateBuckets", Object[].class);
        return q.getResultList();
    }

    /**
     * Bucket every session by hints-used count. Returns one row per bucket label with its count.
     */
    public List<Object[]> findHintUsageBuckets() {
        final var q = this.em.createNamedQuery("StudentSession.findHintUsageBuckets", Object[].class);
        return q.getResultList();
    }

    /**
     * Return the top {@code limit} user IDs by completed-session count, descending. Avoids loading every session and
     * user just to sort in Java.
     *
     * @param limit
     *            maximum number of rows to return
     * @return list of {@code [userId, completedCount]} pairs in descending completion order
     */
    public List<Object[]> findTopUsersByCompletion(final int limit) {
        if (limit <= 0) {
            return List.of();
        }
        final var q = this.em.createNamedQuery("StudentSession.findTopUsersByCompletion", Object[].class);
        q.setMaxResults(limit);
        return q.getResultList();
    }

    /**
     * Total each given user's sessions in one {@code GROUP BY} query, so no session is materialised. Users without a
     * session have no row.
     *
     * @param userIds
     *            list of user database ids
     * @return list of {@code [userId, sessions, completedSessions, hintsUsed, actions, correctActions, lastActivity]}
     *         rows, where {@code lastActivity} is the latest end time, or start time for a session without one; empty
     *         if userIds is null or empty
     */
    public List<Object[]> findProgressTotalsByUserIdIn(final List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return List.of();
        }
        final var q = this.em.createNamedQuery("StudentSession.findProgressTotalsByUserIdIn", Object[].class);
        q.setParameter("ids", userIds);
        return q.getResultList();
    }

    /**
     * Return the most recent {@code limit} sessions started within the given window. Uses {@code LIMIT} at the database
     * rather than loading the whole window into memory.
     */
    public List<StudentSessionEntity> findRecentByStartTimeBetween(final LocalDateTime start, final LocalDateTime end,
            final int limit) {
        if (start == null || end == null || limit <= 0) {
            return List.of();
        }
        final var q = this.em.createNamedQuery("StudentSession.findByStartTimeBetweenWithRelations",
                StudentSessionEntity.class);
        q.setParameter("s", start);
        q.setParameter("e", end);
        q.setMaxResults(limit);
        return q.getResultList();
    }

    /**
     * Persist a new student session entity.
     *
     * @param session
     *            entity to persist
     */
    @Transactional
    public void persist(final StudentSessionEntity session) {
        this.em.persist(session);
    }
}
