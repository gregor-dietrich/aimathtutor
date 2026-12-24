package de.vptr.aimathtutor.repository;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.inject.Inject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.util.UlidUtil;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class ExerciseRepositoryTest {

    @Inject
    ExerciseRepository exerciseRepository;

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Null handling for repository methods")
    void testNullHandling() {
        assertTrue(this.exerciseRepository.findByPublicId(null).isEmpty());
        assertNull(this.exerciseRepository.findById(null));
    }

    @Test
    @DisplayName("findPublished and countPublished return non-null results")
    void testFindPublishedAndCount() {
        assertNotNull(this.exerciseRepository.findPublished());
        assertTrue(this.exerciseRepository.countPublished() >= 0);
    }

    @Test
    @DisplayName("deleteByPublicId covers found and not-found paths")
    @TestTransaction
    void testDeleteByPublicId() {
        final String pid = UlidUtil.generate();
        assertFalse(this.exerciseRepository.deleteByPublicId(pid));

        final var exercise = new ExerciseEntity();
        exercise.title = "Del Test " + UlidUtil.generate();
        exercise.content = "content";
        exercise.publicId = pid;
        this.exerciseRepository.persist(exercise);
        this.exerciseRepository.flush();

        assertTrue(this.exerciseRepository.deleteByPublicId(pid));
        assertTrue(this.exerciseRepository.findByPublicId(pid).isEmpty());
    }
}
