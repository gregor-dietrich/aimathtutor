package de.vptr.aimathtutor.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import jakarta.inject.Inject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.entity.LessonEntity;
import de.vptr.aimathtutor.util.UlidUtil;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class LessonRepositoryTest {

    @Inject
    LessonRepository lessonRepository;

    @Test
    @DisplayName("findByPublicId(null) finds nothing")
    void testNullHandling() {
        assertTrue(this.lessonRepository.findByPublicId(null).isEmpty());
    }

    @Test
    @DisplayName("findAllOrdered returns a non-null list")
    void testFindAllOrdered() {
        assertNotNull(this.lessonRepository.findAllOrdered());
    }

    @Test
    @DisplayName("a search returns the ID of the lesson it matches, a blank one the ID of every lesson")
    @TestTransaction
    void testSearchPublicIds() {
        final String name = "GeometryLesson " + UlidUtil.generate();
        final String publicId = UlidUtil.generate();
        final var lesson = new LessonEntity();
        lesson.name = name;
        lesson.publicId = publicId;
        this.lessonRepository.persist(lesson);
        this.lessonRepository.flush();

        assertEquals(List.of(publicId), this.lessonRepository.searchPublicIds(name));
        assertTrue(this.lessonRepository.searchPublicIds("").contains(publicId));
    }

    @Test
    @DisplayName("deleteByPublicId covers found and not-found paths")
    @TestTransaction
    void testDeleteByPublicId() {
        final String pid = UlidUtil.generate();
        assertFalse(this.lessonRepository.deleteByPublicId(pid));

        final var lesson = new LessonEntity();
        lesson.name = "DeleteByPid " + UlidUtil.generate();
        lesson.publicId = pid;
        this.lessonRepository.persist(lesson);
        this.lessonRepository.flush();

        assertTrue(this.lessonRepository.deleteByPublicId(pid));
        assertTrue(this.lessonRepository.findByPublicId(pid).isEmpty());
    }

    @Test
    @DisplayName("isRootLesson returns true when parent is null")
    @TestTransaction
    void testIsRootLesson() {
        final var root = new LessonEntity();
        root.name = "Root " + UlidUtil.generate();
        root.publicId = UlidUtil.generate();
        this.lessonRepository.persist(root);
        this.lessonRepository.flush();

        assertTrue(root.isRootLesson());

        final var child = new LessonEntity();
        child.name = "Child " + UlidUtil.generate();
        child.parent = root;
        child.publicId = UlidUtil.generate();
        this.lessonRepository.persist(child);
        this.lessonRepository.flush();

        assertFalse(child.isRootLesson());
    }
}
