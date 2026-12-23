package de.vptr.aimathtutor.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.validation.ValidationException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import de.vptr.aimathtutor.dto.LessonViewDto;
import de.vptr.aimathtutor.entity.LessonEntity;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.TestTexts;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.InjectMock;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class LessonServiceTest {

    @Inject
    private LessonService lessonService;

    @Inject
    private EntityManager em;

    @InjectMock
    private PermissionService permissionService;

    @BeforeEach
    void setUpPermissionService() {
        Mockito.doNothing().when(this.permissionService).requireLessonAdd();
        Mockito.doNothing().when(this.permissionService).requireLessonEdit();
        Mockito.doNothing().when(this.permissionService).requireLessonDelete();
    }

    @SuppressWarnings("NullAway")
    private Long getLessonNumericId(final String publicId) {
        return this.em.createQuery("SELECT l FROM LessonEntity l WHERE l.publicId = :p", LessonEntity.class)
                .setParameter("p", publicId).getSingleResult().id;
    }

    private LessonEntity buildLesson(final String prefix) {
        final var lesson = new LessonEntity();
        lesson.name = prefix + "_" + UUID.randomUUID().toString().substring(0, 8);
        return lesson;
    }

    @Test
    @DisplayName("Should throw ValidationException when creating lesson with null name")
    @Transactional
    void shouldThrowValidationExceptionWhenCreatingLessonWithNullName() {
        final LessonEntity lesson = new LessonEntity();
        lesson.name = null;

        assertThrows(ValidationException.class, () -> {
            this.lessonService.createLesson(lesson);
        });
    }

    @Test
    @DisplayName("Should throw ValidationException when creating lesson with empty name")
    @Transactional
    void shouldThrowValidationExceptionWhenCreatingLessonWithEmptyName() {
        final LessonEntity lesson = new LessonEntity();
        lesson.name = "";

        assertThrows(ValidationException.class, () -> {
            this.lessonService.createLesson(lesson);
        });
    }

    @Test
    @DisplayName("Should throw ValidationException when creating lesson with whitespace name")
    @Transactional
    void shouldThrowValidationExceptionWhenCreatingLessonWithWhitespaceName() {
        final LessonEntity lesson = new LessonEntity();
        lesson.name = "   ";

        assertThrows(ValidationException.class, () -> {
            this.lessonService.createLesson(lesson);
        });
    }

    @Test
    @DisplayName("Should create root lesson")
    @TestTransaction
    void shouldCreateRootLesson() {
        final LessonEntity lesson = this.buildLesson("root");

        final LessonViewDto created = this.lessonService.createLesson(lesson);

        assertNotNull(created.publicId);
        assertEquals(lesson.name, created.name);
        assertTrue(created.isRootLesson);
        assertEquals(0, created.childrenCount);
    }

    @Test
    @DisplayName("Should create child lesson with parent reference")
    @TestTransaction
    void shouldCreateChildLessonWithParent() {
        final LessonViewDto parent = this.lessonService.createLesson(this.buildLesson("parent"));

        final LessonViewDto childDto = this.createLessonUnder("child", parent);
        // The commit flushes too, and fails on a parent that is not the stored lesson
        this.em.flush();

        assertEquals(parent.publicId, childDto.parentPublicId);
        assertEquals(parent.name, childDto.parentName);
        assertFalse(childDto.isRootLesson);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "01ARZ3NDEKTSV4RRFFQ69G5FAV")
    @DisplayName("Should reject child lesson whose parent public ID is unknown or missing")
    @TestTransaction
    void shouldRejectUnknownParent(@Nullable final String parentPublicId) {
        final LessonEntity child = this.buildLesson("orphan");
        final LessonEntity parentRef = new LessonEntity();
        parentRef.publicId = parentPublicId;
        child.parent = parentRef;

        final var thrown = assertThrows(ValidationException.class, () -> this.lessonService.createLesson(child));
        assertEquals("Parent lesson not found", thrown.getMessage());
    }

    @Test
    @DisplayName("Should reject circular parent reference")
    @TestTransaction
    void shouldRejectCircularParentReference() {
        final LessonViewDto parent = this.lessonService.createLesson(this.buildLesson("a"));
        final LessonViewDto child = this.createLessonUnder("b", parent);

        final LessonEntity update = new LessonEntity();
        update.publicId = parent.publicId;
        update.name = "renamed";
        final LessonEntity newParent = new LessonEntity();
        newParent.publicId = child.publicId;
        update.parent = newParent;

        final var thrown = assertThrows(ValidationException.class, () -> this.lessonService.updateLesson(update));
        assertEquals("Cannot set parent to the lesson itself or one of its descendants", thrown.getMessage());
    }

    @Test
    @DisplayName("Should reject a lesson as its own parent")
    @TestTransaction
    void shouldRejectSelfParentReference() {
        // Regression: the descendant walk previously skipped the parent candidate itself, so a
        // lesson could be persisted as its own parent, creating a self-cycle.
        final LessonViewDto lesson = this.lessonService.createLesson(this.buildLesson("self"));

        final LessonEntity update = new LessonEntity();
        update.publicId = lesson.publicId;
        update.name = "renamed";
        final LessonEntity selfParent = new LessonEntity();
        selfParent.publicId = lesson.publicId;
        update.parent = selfParent;

        final var thrown = assertThrows(ValidationException.class, () -> this.lessonService.updateLesson(update));
        assertEquals("Cannot set parent to the lesson itself or one of its descendants", thrown.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should delete lesson by id")
    @TestTransaction
    void shouldDeleteLesson() {
        final LessonViewDto created = this.lessonService.createLesson(this.buildLesson("del"));
        final Long numericId = this.getLessonNumericId(created.publicId);

        final boolean deleted = this.lessonService.deleteLesson(created.publicId);

        assertTrue(deleted);
        assertNull(this.em.find(LessonEntity.class, numericId));
    }

    @Test
    @DisplayName("Should return DTO with initialized collections after creating a lesson")
    @TestTransaction
    void shouldReturnDtoWithInitializedCollections() {
        this.lessonService.createLesson(this.buildLesson("init"));

        this.assertAllLessonsHaveValidCollections();
    }

    @Test
    @DisplayName("Should return DTO with initialized collections after context close")
    @TestTransaction
    void shouldReturnDtoWithInitializedCollectionsAfterContextClose() {
        this.lessonService.createLesson(this.buildLesson("init"));

        this.em.clear();

        this.assertAllLessonsHaveValidCollections();
    }

    @Test
    @DisplayName("getAllLessons returns every lesson, the newest first, however many there are")
    @TestTransaction
    void testGetAllLessons_unlimited() {
        final var created = Stream.generate(() -> this.buildLesson("many")).limit(501).toList();
        created.forEach(this.em::persist);

        final var names = this.lessonService.getAllLessons().stream().map(lesson -> lesson.name).toList();

        assertEquals(created.reversed().stream().map(lesson -> lesson.name).toList(), names.subList(0, 501));
    }

    private void assertAllLessonsHaveValidCollections() {
        final var lessons = this.lessonService.getAllLessons();
        assertFalse(lessons.isEmpty());
        for (final var lesson : lessons) {
            assertNotNull(lesson.childrenPublicIds, "childrenPublicIds should never be null");
            assertTrue(lesson.childrenCount >= 0);
            assertTrue(lesson.exercisesCount >= 0);
        }
    }

    @Test
    @DisplayName("updateLesson replaces the lesson name")
    @TestTransaction
    void testUpdateLesson_replacesName() {
        final LessonViewDto created = this.lessonService.createLesson(this.buildLesson("update_src"));

        final LessonEntity update = new LessonEntity();
        update.publicId = created.publicId;
        update.name = "Updated Lesson Name";

        final LessonViewDto updated = this.lessonService.updateLesson(update);

        assertEquals("Updated Lesson Name", updated.name);

        this.em.flush();
        this.em.clear();

        final LessonEntity persisted =
                this.em.createQuery("SELECT l FROM LessonEntity l WHERE l.publicId = :p", LessonEntity.class)
                        .setParameter("p", created.publicId).getSingleResult();
        assertEquals("Updated Lesson Name", persisted.name, "Updated name should be persisted in the database");
    }

    static Stream<String> blankNames() {
        return TestTexts.blankLookingCharacters();
    }

    @ParameterizedTest
    @MethodSource("blankNames")
    @DisplayName("createLesson and updateLesson refuse a name that displays as blank")
    @TestTransaction
    void testLessonName_displayingAsBlank_refused(final String blank) {
        final LessonViewDto created = this.lessonService.createLesson(this.buildLesson("blank_src"));
        final LessonEntity create = new LessonEntity();
        create.name = blank;
        final LessonEntity update = new LessonEntity();
        update.publicId = created.publicId;
        update.name = blank;

        final var onCreate = assertThrows(ValidationException.class, () -> this.lessonService.createLesson(create));
        final var onUpdate = assertThrows(ValidationException.class, () -> this.lessonService.updateLesson(update));

        assertEquals(ValidationException.class, onCreate.getClass());
        assertEquals("Name is required for creating a lesson", onCreate.getMessage());
        assertEquals(ValidationException.class, onUpdate.getClass());
        assertEquals("Name is required for updating a lesson", onUpdate.getMessage());
    }

    @Test
    @DisplayName("createLesson and updateLesson refuse a name holding a NUL character")
    @TestTransaction
    void testLessonName_nulCharacter_refused() {
        final LessonViewDto created = this.lessonService.createLesson(this.buildLesson("nul_src"));
        final String nul = "a" + Character.toString(0) + "b";
        final LessonEntity create = new LessonEntity();
        create.name = nul;
        final LessonEntity update = new LessonEntity();
        update.publicId = created.publicId;
        update.name = nul;

        final var onCreate = assertThrows(ValidationException.class, () -> this.lessonService.createLesson(create));
        final var onUpdate = assertThrows(ValidationException.class, () -> this.lessonService.updateLesson(update));

        assertEquals(ValidationException.class, onCreate.getClass());
        assertEquals(AppConstants.NUL_CHARACTER_MESSAGE, onCreate.getMessage());
        assertEquals(ValidationException.class, onUpdate.getClass());
        assertEquals(AppConstants.NUL_CHARACTER_MESSAGE, onUpdate.getMessage());
    }

    private static String specialName() {
        return "A & B + c = d < e \"q\" " + Character.toString(0x1F600) + Character.toString(0x2260) + " "
                + UUID.randomUUID().toString().substring(0, 8);
    }

    @Test
    @DisplayName("createLesson stores and returns the name as typed")
    @TestTransaction
    void testCreateLesson_nameStoredAsTyped() {
        final var lesson = new LessonEntity();
        lesson.name = specialName();

        final LessonViewDto created = this.lessonService.createLesson(lesson);
        assertEquals(lesson.name, created.name);

        this.em.flush();
        this.em.clear();
        final LessonEntity persisted =
                this.em.createQuery("SELECT l FROM LessonEntity l WHERE l.publicId = :p", LessonEntity.class)
                        .setParameter("p", created.publicId).getSingleResult();
        assertEquals(lesson.name, persisted.name);
    }

    @Test
    @DisplayName("updateLesson stores and returns the name as typed")
    @TestTransaction
    void testUpdateLesson_nameStoredAsTyped() {
        final LessonViewDto created = this.lessonService.createLesson(this.buildLesson("typed_src"));

        final LessonEntity update = new LessonEntity();
        update.publicId = created.publicId;
        update.name = specialName();
        final LessonViewDto updated = this.lessonService.updateLesson(update);
        assertEquals(update.name, updated.name);

        this.em.flush();
        this.em.clear();
        final LessonEntity persisted =
                this.em.createQuery("SELECT l FROM LessonEntity l WHERE l.publicId = :p", LessonEntity.class)
                        .setParameter("p", created.publicId).getSingleResult();
        assertEquals(update.name, persisted.name);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("searchLessons with blank query returns all lessons")
    @TestTransaction
    void testSearchLessons_blank() {
        final LessonViewDto createdLesson = this.lessonService.createLesson(this.buildLesson("search_blank"));
        final var results = this.lessonService.searchLessons("");
        assertNotNull(results);
        assertFalse(results.isEmpty(), "Blank query should return all lessons");
        assertTrue(results.stream().anyMatch(l -> createdLesson.publicId.equals(l.publicId)),
                "Blank search should include the newly created lesson");
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("searchLessons with matching term finds the lesson")
    @TestTransaction
    void testSearchLessons_match() {
        final LessonEntity lesson = this.buildLesson("UniqueSearchable");
        final String uniqueName = lesson.name;
        this.lessonService.createLesson(lesson);

        final var results = this.lessonService.searchLessons(uniqueName);
        assertNotNull(results);
        assertFalse(results.isEmpty(), "Search should find the lesson by name");
        assertTrue(results.stream().anyMatch(l -> uniqueName.equals(l.name)));
    }

    @Test
    @DisplayName("searchLessons drops U+0000 from the term and finds the lesson")
    @TestTransaction
    void testSearchLessons_nulInTerm() {
        final LessonEntity lesson = this.buildLesson("UniqueSearchable");
        final String name = Objects.requireNonNull(lesson.name);
        this.lessonService.createLesson(lesson);

        final var results = this.lessonService.searchLessons(name.substring(0, 6) + "\0" + name.substring(6));
        assertTrue(results.stream().anyMatch(l -> name.equals(l.name)));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("searchLessons finds a name with a dotted capital I")
    @TestTransaction
    void testSearchLessons_dottedCapitalI() {
        final LessonEntity lesson = this.buildLesson("İstanbul");
        final String name = lesson.name;
        this.lessonService.createLesson(lesson);

        final var results = this.lessonService.searchLessons("İstanbul");
        assertTrue(results.stream().anyMatch(l -> name.equals(l.name)));
    }

    @Test
    @DisplayName("searchLessons with non-matching term returns empty list")
    @TestTransaction
    void testSearchLessons_noMatch() {
        final var results = this.lessonService.searchLessons("zzz_nobody_here_xyz_9999");
        assertNotNull(results);
        assertTrue(results.isEmpty());
    }

    @Test
    @DisplayName("deleteLesson returns false for unknown publicId")
    @TestTransaction
    void testDeleteLesson_notFound() {
        final boolean deleted = this.lessonService.deleteLesson("00000000000000000000000000");
        assertFalse(deleted);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "00000000000000000000nonexistent")
    @DisplayName("updateLesson refuses when the parent's publicId is missing or does not exist")
    @TestTransaction
    void updateLesson_parentNotFound_refused(@Nullable final String parentPublicId) {
        final LessonViewDto created = this.lessonService.createLesson(this.buildLesson("update_parent_missing"));

        final LessonEntity update = new LessonEntity();
        update.publicId = created.publicId;
        update.name = "Updated Name";
        final LessonEntity parentRef = new LessonEntity();
        parentRef.publicId = parentPublicId;
        update.parent = parentRef;

        final var thrown = assertThrows(ValidationException.class, () -> this.lessonService.updateLesson(update));
        assertEquals("Parent lesson not found", thrown.getMessage());
    }

    @Test
    @DisplayName("updateLesson refuses an unknown lesson publicId")
    @TestTransaction
    void updateLesson_unknownLesson_refused() {
        final LessonEntity update = this.buildLesson("update_unknown");
        update.publicId = "00000000000000000000nonexistent";

        final var thrown = assertThrows(ValidationException.class, () -> this.lessonService.updateLesson(update));
        assertEquals("Lesson not found", thrown.getMessage());
    }

    @Test
    @DisplayName("updateLesson moves a lesson under the parent its public ID names")
    @TestTransaction
    void updateLesson_parentByPublicId_movesLesson() {
        final LessonViewDto oldParent = this.createLessonUnder("move_old_parent", null);
        final LessonViewDto newParent = this.createLessonUnder("move_new_parent", null);
        final LessonViewDto child = this.createLessonUnder("move_child", oldParent);

        final LessonEntity update = new LessonEntity();
        update.publicId = child.publicId;
        update.name = child.name;
        update.parent = new LessonEntity();
        update.parent.publicId = newParent.publicId;

        final LessonViewDto updated = this.lessonService.updateLesson(update);

        assertEquals(newParent.publicId, updated.parentPublicId);
    }

    @Test
    @DisplayName("updateLesson clears parent when lesson.parent is null (PUT semantics)")
    @TestTransaction
    void updateLesson_setParentToNull_clearsParent() {
        final LessonViewDto parent = this.lessonService.createLesson(this.buildLesson("clear_parent"));
        final LessonViewDto child = this.createLessonUnder("clear_child", parent);

        final LessonEntity update = new LessonEntity();
        update.publicId = child.publicId;
        update.name = child.name;
        update.parent = null;

        final LessonViewDto updated = this.lessonService.updateLesson(update);
        assertNull(updated.parentPublicId);
        assertTrue(updated.isRootLesson);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("deleteLesson refuses when lesson has children")
    @TestTransaction
    void deleteLesson_withChildren_refused() {
        final LessonViewDto parent = this.lessonService.createLesson(this.buildLesson("del_parent"));
        this.createLessonUnder("del_child", parent);

        final var thrown =
                assertThrows(ValidationException.class, () -> this.lessonService.deleteLesson(parent.publicId));
        assertEquals("Cannot delete lesson with sub-lessons. Please delete or move sub-lessons first.",
                thrown.getMessage());
    }

    /**
     * Creates a lesson under the given parent, or a root lesson when the parent is null. The parent carries only its
     * public ID, as the lesson administration sends it.
     */
    private LessonViewDto createLessonUnder(final String prefix, @Nullable final LessonViewDto parent) {
        final LessonEntity entity = this.buildLesson(prefix);
        if (parent != null) {
            entity.parent = new LessonEntity();
            entity.parent.publicId = parent.publicId;
        }
        return this.lessonService.createLesson(entity);
    }

    /** A lesson that only carries the ids of the lesson to use as parent. */
    @SuppressWarnings("NullAway")
    private LessonEntity parentRefTo(final LessonViewDto lesson) {
        final LessonEntity ref = new LessonEntity();
        ref.id = this.getLessonNumericId(lesson.publicId);
        ref.publicId = lesson.publicId;
        return ref;
    }

    @Test
    @DisplayName("updateLesson refuses a grandchild of the lesson as its parent")
    @TestTransaction
    void updateLesson_grandchildAsParent_refused() {
        final LessonViewDto root = this.createLessonUnder("cycle_root", null);
        final LessonViewDto child = this.createLessonUnder("cycle_child", root);
        final LessonViewDto grandchild = this.createLessonUnder("cycle_grandchild", child);

        final LessonEntity update = new LessonEntity();
        update.publicId = root.publicId;
        update.name = "renamed";
        update.parent = this.parentRefTo(grandchild);

        final var thrown = assertThrows(ValidationException.class, () -> this.lessonService.updateLesson(update));

        assertEquals("Cannot set parent to the lesson itself or one of its descendants", thrown.getMessage());
    }

    @Test
    @DisplayName("updateLesson sets an existing lesson as parent")
    @TestTransaction
    void updateLesson_validParent_setsParent() {
        final LessonViewDto parent = this.createLessonUnder("update_valid_parent", null);
        final LessonViewDto lesson = this.createLessonUnder("update_valid_child", null);
        final LessonEntity update = new LessonEntity();
        update.publicId = lesson.publicId;
        update.name = "renamed under parent";
        update.parent = this.parentRefTo(parent);

        final LessonViewDto updated = this.lessonService.updateLesson(update);

        assertEquals(parent.publicId, updated.parentPublicId);
        assertEquals("renamed under parent", updated.name);
    }

    /**
     * Runs the calls the way a view does, with no test transaction, so the service's own transaction commits or fails
     * as in production. The lessons it commits are deleted afterwards.
     */
    @Test
    @DisplayName("createLesson and updateLesson refuse a name over the column length and store nothing")
    void testLessonName_tooLong_refusedAndNothingStored() {
        final String unique = UUID.randomUUID().toString();
        final String tooLong = unique + "x".repeat(AppConstants.LESSON_NAME_MAX_LENGTH + 1 - unique.length());
        final String longest = unique + "y".repeat(AppConstants.LESSON_NAME_MAX_LENGTH - unique.length());
        final String original = "orig_" + unique;
        try {
            final LessonViewDto created = this.lessonService.createLesson(this.lessonNamed(original));
            final LessonEntity update = this.lessonNamed(tooLong);
            update.publicId = created.publicId;

            final var onCreate = assertThrows(ValidationException.class,
                    () -> this.lessonService.createLesson(this.lessonNamed(tooLong)));
            final var onUpdate = assertThrows(ValidationException.class, () -> this.lessonService.updateLesson(update));

            assertEquals("Name must be at most 255 characters", onUpdate.getMessage());
            assertEquals("Name must be at most 255 characters", onCreate.getMessage());
            assertEquals(0, this.countLessonsNamed(tooLong));
            assertEquals(1, this.countLessonsNamed(original));

            final var accepted = this.lessonService.createLesson(this.lessonNamed(longest));
            assertEquals(longest, accepted.name);
        } finally {
            QuarkusTransaction.requiringNew()
                    .run(() -> this.em.createQuery("DELETE FROM LessonEntity l WHERE l.name IN (:n)")
                            .setParameter("n", List.of(original, longest)).executeUpdate());
        }
    }

    private LessonEntity lessonNamed(final String name) {
        final var lesson = new LessonEntity();
        lesson.name = name;
        return lesson;
    }

    private long countLessonsNamed(final String name) {
        return QuarkusTransaction.requiringNew()
                .call(() -> this.em.createQuery("SELECT COUNT(l) FROM LessonEntity l WHERE l.name = :n", Long.class)
                        .setParameter("n", name).getSingleResult());
    }
}
