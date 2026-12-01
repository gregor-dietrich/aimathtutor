package de.vptr.aimathtutor.repository;

import java.util.List;
import java.util.Objects;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.entity.UserRankEntity;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Integration tests for {@link UserRankRepository}.
 */
@QuarkusTest
public class UserRankRepositoryIT {

    @Inject
    UserRankRepository userRankRepository;

    private UserRankEntity createRank(final String name) {
        final UserRankEntity rank = new UserRankEntity();
        rank.name = name;
        this.userRankRepository.persist(rank);
        return rank;
    }

    @Test
    @TestTransaction
    public void testFindAll_returnsRanks() {
        final UserRankEntity created = this.createRank("Rank_fall");
        final List<UserRankEntity> all = this.userRankRepository.findAll(0, 100);
        Assertions.assertTrue(all.stream().anyMatch(r -> Objects.equals(r.id, created.id)),
                "findAll must include the rank that was just created");
    }

    @Test
    @TestTransaction
    public void testFindByPublicId_found() {
        final UserRankEntity rank = this.createRank("Rank_fpub");
        final var found = this.userRankRepository.findByPublicId(Objects.requireNonNull(rank.publicId));
        Assertions.assertTrue(found.isPresent());
        Assertions.assertEquals(rank.publicId, found.get().publicId);
    }

    @Test
    @TestTransaction
    public void testFindByPublicId_null() {
        Assertions.assertTrue(this.userRankRepository.findByPublicId(null).isEmpty());
    }

    @Test
    @TestTransaction
    public void testFindByPublicId_notFound() {
        Assertions.assertTrue(this.userRankRepository.findByPublicId("nonexistent-public-id").isEmpty());
    }

    @Test
    @TestTransaction
    public void testSearch_returnsMatchingRanks() {
        this.createRank("SearchableRank_IT");
        final List<UserRankEntity> results = this.userRankRepository.search("%searchablerank%");
        Assertions.assertFalse(results.isEmpty());
        Assertions.assertTrue(results.stream().anyMatch(r -> "SearchableRank_IT".equals(r.name)));
    }

    @Test
    @TestTransaction
    public void testPersist_setsIdAndPublicId() {
        final UserRankEntity rank = new UserRankEntity();
        rank.name = "PersistTestRank_IT";
        this.userRankRepository.persist(rank);
        Assertions.assertNotNull(rank.id);
        Assertions.assertNotNull(rank.publicId);
    }

    @Test
    @TestTransaction
    @SuppressWarnings("NullAway")
    public void testPersist_null_doesNotThrow() {
        Assertions.assertDoesNotThrow(() -> this.userRankRepository.persist(null));
    }

    @Test
    @TestTransaction
    public void testDeleteByPublicId_existingRank() {
        final UserRankEntity rank = this.createRank("Rank_delpub");
        final String publicId = Objects.requireNonNull(rank.publicId);
        Assertions.assertTrue(this.userRankRepository.deleteByPublicId(publicId));
        Assertions.assertTrue(this.userRankRepository.findByPublicId(publicId).isEmpty());
    }

    @Test
    @TestTransaction
    public void testDeleteByPublicId_nonExisting() {
        Assertions.assertFalse(this.userRankRepository.deleteByPublicId("nonexistent"));
    }
}
