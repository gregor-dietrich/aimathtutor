package de.vptr.aimathtutor.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import java.util.stream.Stream;

import jakarta.inject.Inject;
import jakarta.validation.ValidationException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

import de.vptr.aimathtutor.dto.ExerciseDto;
import de.vptr.aimathtutor.dto.ExerciseDto.DifficultyLevel;
import de.vptr.aimathtutor.dto.ExerciseViewDto;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.TestBlankNames;
import io.quarkus.test.InjectMock;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

/** Content stored as typed, required-field messages and PUT field semantics of {@link ExerciseService}. */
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
        Mockito.when(this.authService.requireCurrentUser()).thenReturn(this.userRepository.findByUsername("teacher"));
    }

    private ExerciseDto buildDto(final boolean published) {
        final var suffix = UUID.randomUUID().toString().substring(0, 8);
        return new ExerciseDto("Exercise " + suffix, "Content for " + suffix, null, published, false);
    }

    /** Text with characters the HTML sanitizer used to encode or drop, which is stored as typed. */
    private static String typedContent() {
        return "a & b + c = d <b>x</b> " + Character.toString(0x1F600) + " x" + Character.toString(0x2260) + "y";
    }

    /** An exercise carrying every flag and Graspable field, to see that an update replaces them. */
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
    private void assertTypedContent(final ExerciseViewDto written) {
        assertEquals(typedContent(), written.content);
        assertEquals(typedContent(), this.exerciseService.findByPublicId(written.publicId).orElseThrow().content);
    }

    @Test
    @DisplayName("createExercise stores the content as typed")
    @TestTransaction
    void createExercise_storesContentAsTyped() {
        final ExerciseDto dto = this.buildDto(true);
        dto.content = typedContent();

        this.assertTypedContent(this.exerciseService.createExercise(dto));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("updateExercise stores the content as typed")
    @TestTransaction
    void updateExercise_storesContentAsTyped() {
        final ExerciseViewDto created = this.exerciseService.createExercise(this.buildDto(true));
        final ExerciseDto update = this.buildDto(true);
        update.content = typedContent();

        this.assertTypedContent(this.exerciseService.updateExercise(created.publicId, update));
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

    static Stream<String> blankNames() {
        return TestBlankNames.issueCharacters();
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @MethodSource("blankNames")
    @DisplayName("create and update refuse a title that displays as blank")
    @TestTransaction
    void title_displayingAsBlank_refused(final String blank) {
        final ExerciseViewDto existing = this.exerciseService.createExercise(this.buildDto(false));
        final ExerciseDto dto = new ExerciseDto(blank, "Content", null, null, null);

        final var onCreate = assertThrows(ValidationException.class, () -> this.exerciseService.createExercise(dto));
        final var onUpdate = assertThrows(ValidationException.class,
                () -> this.exerciseService.updateExercise(existing.publicId, dto));

        assertEquals(ValidationException.class, onCreate.getClass());
        assertEquals("Title is required for creating an exercise", onCreate.getMessage());
        assertEquals(ValidationException.class, onUpdate.getClass());
        assertEquals("Title is required for updating an exercise", onUpdate.getMessage());
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "create | title", "create | content", "update | title", "update | content" })
    @DisplayName("create and update refuse a title or content holding a NUL character")
    @TestTransaction
    void nulCharacter_refused(final String operation, final String field) {
        final ExerciseViewDto existing = this.exerciseService.createExercise(this.buildDto(false));
        final String nul = "a" + Character.toString(0) + "b";
        final ExerciseDto dto = "title".equals(field) ? new ExerciseDto(nul, "Content", null, null, null)
                : new ExerciseDto("Title", nul, null, null, null);

        final var thrown = assertThrows(ValidationException.class, () -> {
            if ("create".equals(operation)) {
                this.exerciseService.createExercise(dto);
            } else {
                this.exerciseService.updateExercise(existing.publicId, dto);
            }
        });

        assertEquals(ValidationException.class, thrown.getClass());
        assertEquals(AppConstants.NUL_CHARACTER_MESSAGE, thrown.getMessage());
    }

    @Test
    @DisplayName("updateExercise refuses an unknown publicId with 'Exercise not found'")
    @TestTransaction
    void updateExercise_notFound_refused() {
        final ExerciseDto update = this.buildDto(true);

        final var thrown = assertThrows(ValidationException.class,
                () -> this.exerciseService.updateExercise("00000000000000000000nonexistent", update));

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

}
