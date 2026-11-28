package de.vptr.aimathtutor.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.validation.ValidationException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;

import de.vptr.aimathtutor.dto.ExerciseDto;
import de.vptr.aimathtutor.dto.ExerciseDto.DifficultyLevel;
import de.vptr.aimathtutor.dto.ExerciseViewDto;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.service.security.PermissionService;
import io.quarkus.test.InjectMock;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

/** Content sanitising, required-field messages and PUT/PATCH field semantics of {@link ExerciseService}. */
@QuarkusTest
class ExerciseServiceContentTest {

    @Inject
    private ExerciseService exerciseService;

    @Inject
    private UserRepository userRepository;

    @InjectMock
    private PermissionService permissionService;

    @InjectMock
    private AuthService authService;

    @SuppressWarnings("NullAway")
    @BeforeEach
    void setUpMocks() {
        Mockito.doNothing().when(this.permissionService).requireExerciseAdd();
        Mockito.doNothing().when(this.permissionService).requireExerciseEdit();
        Mockito.when(this.authService.getCurrentUserEntity()).thenReturn(this.userRepository.findByUsername("teacher"));
    }

    private ExerciseDto buildDto(final boolean published) {
        final var suffix = UUID.randomUUID().toString().substring(0, 8);
        return new ExerciseDto("Exercise " + suffix, "Content for " + suffix, null, published, false);
    }

    private static final String SCRIPT_CONTENT = "<script>alert(1)</script>text";

    /** An exercise carrying every flag and Graspable field, to see which of them a write keeps. */
    private ExerciseViewDto createFullExercise() {
        final ExerciseDto dto = this.buildDto(true);
        dto.commentable = Boolean.TRUE;
        dto.graspableEnabled = Boolean.TRUE;
        dto.graspableInitialExpression = "x + 1 = 6";
        dto.graspableTargetExpression = "x = 5";
        dto.graspableDifficulty = DifficultyLevel.ADVANCED;
        dto.graspableHints = "Subtract one";
        return this.exerciseService.createExercise(dto);
    }

    @SuppressWarnings("NullAway")
    private void assertScriptRemoved(final ExerciseViewDto written) {
        assertEquals("text", written.content);
        assertEquals("text", this.exerciseService.findByPublicId(written.publicId).orElseThrow().content);
    }

    @Test
    @DisplayName("createExercise strips script elements from the content")
    @TestTransaction
    void createExercise_sanitisesContent() {
        final ExerciseDto dto = this.buildDto(true);
        dto.content = SCRIPT_CONTENT;

        this.assertScriptRemoved(this.exerciseService.createExercise(dto));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("updateExercise strips script elements from the content")
    @TestTransaction
    void updateExercise_sanitisesContent() {
        final ExerciseViewDto created = this.exerciseService.createExercise(this.buildDto(true));
        final ExerciseDto update = this.buildDto(true);
        update.content = SCRIPT_CONTENT;

        this.assertScriptRemoved(this.exerciseService.updateExercise(created.publicId, update));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("patchExercise strips script elements from the content")
    @TestTransaction
    void patchExercise_sanitisesContent() {
        final ExerciseViewDto created = this.exerciseService.createExercise(this.buildDto(true));
        final ExerciseDto patch = new ExerciseDto();
        patch.content = SCRIPT_CONTENT;

        this.assertScriptRemoved(this.exerciseService.patchExercise(created.publicId, patch));
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "null",
            value = { "create | null | Content | Title is required for creating an exercise",
                    "create | '   ' | Content | Title is required for creating an exercise",
                    "create | Title | null | Content is required for creating an exercise",
                    "create | Title | '   ' | Content is required for creating an exercise",
                    "update | null | Content | Title is required for updating an exercise",
                    "update | '   ' | Content | Title is required for updating an exercise",
                    "update | Title | null | Content is required for updating an exercise",
                    "update | Title | '   ' | Content is required for updating an exercise" })
    @DisplayName("create and update name the missing field when the title or content is blank")
    @TestTransaction
    void requiredFieldMessages(final String operation, final String title, final String content, final String message) {
        final ExerciseViewDto existing = this.exerciseService.createExercise(this.buildDto(false));
        final ExerciseDto dto = new ExerciseDto(title, content, null, null, null);

        final var thrown = assertThrows(ValidationException.class, () -> {
            if ("create".equals(operation)) {
                this.exerciseService.createExercise(dto);
            } else {
                this.exerciseService.updateExercise(existing.publicId, dto);
            }
        });

        assertEquals(message, thrown.getMessage());
    }

    @Test
    @DisplayName("updateExercise throws NOT_FOUND 'Exercise not found' for an unknown publicId")
    @TestTransaction
    void updateExercise_notFound_throwsNotFound() {
        final ExerciseDto update = this.buildDto(true);

        final var thrown = assertThrows(WebApplicationException.class,
                () -> this.exerciseService.updateExercise("00000000000000000000nonexistent", update));

        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), thrown.getResponse().getStatus());
        assertEquals("Exercise not found", thrown.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("updateExercise replaces missing flags with false and clears the Graspable fields")
    @TestTransaction
    void updateExercise_missingFlagsAndGraspableFields_areReplaced() {
        final ExerciseViewDto created = this.createFullExercise();
        assertTrue(created.published);
        assertTrue(created.commentable);
        assertTrue(created.graspableEnabled);

        final ExerciseDto update = new ExerciseDto("Replaced", "Replaced content", null, null, null);
        final ExerciseViewDto updated = this.exerciseService.updateExercise(created.publicId, update);

        assertFalse(updated.published);
        assertFalse(updated.commentable);
        assertFalse(updated.graspableEnabled);
        assertNull(updated.graspableInitialExpression);
        assertNull(updated.graspableTargetExpression);
        assertNull(updated.graspableDifficulty);
        assertNull(updated.graspableHints);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("patchExercise stores only the provided Graspable fields and commentable, and ignores a blank title")
    @TestTransaction
    void patchExercise_graspableFieldsOnly_keepsTheRest() {
        final ExerciseViewDto created = this.createFullExercise();

        final ExerciseDto patch = new ExerciseDto();
        patch.title = "   ";
        patch.commentable = Boolean.FALSE;
        patch.graspableInitialExpression = "2x = 10";
        patch.graspableDifficulty = DifficultyLevel.EXPERT;
        patch.graspableHints = "Divide by two";
        final ExerciseViewDto patched = this.exerciseService.patchExercise(created.publicId, patch);

        assertFalse(patched.commentable);
        assertEquals("2x = 10", patched.graspableInitialExpression);
        assertEquals(DifficultyLevel.EXPERT, patched.graspableDifficulty);
        assertEquals("Divide by two", patched.graspableHints);
        assertEquals(created.title, patched.title);
        assertEquals(created.content, patched.content);
        assertTrue(patched.published);
        assertTrue(patched.graspableEnabled);
        assertEquals("x = 5", patched.graspableTargetExpression);
    }
}
