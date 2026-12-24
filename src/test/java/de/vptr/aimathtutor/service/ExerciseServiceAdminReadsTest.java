package de.vptr.aimathtutor.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.Collections;

import jakarta.inject.Inject;
import jakarta.validation.ValidationException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.vptr.aimathtutor.dto.ExerciseFilter;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.repository.ExerciseRepository;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.AppConstants;
import io.quarkus.test.InjectMock;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;

@QuarkusTest
class ExerciseServiceAdminReadsTest {

    // The mocked PermissionService accepts any credentials; the service's own checks are tested with it
    // (the guard itself is tested in PermissionServiceTest)
    private static final SessionCredentials CREDENTIALS =
            new SessionCredentials("admin-public-id", "stamp", "session-key");
    private static final ExerciseFilter NO_CONDITION = new ExerciseFilter(null, null, null, null, false);

    @Inject
    private ExerciseService exerciseService;

    @InjectMock
    private PermissionService permissionService;

    @InjectSpy
    private ExerciseRepository exerciseRepository;

    @Test
    @DisplayName("An admin exercise read requires the administration view exactly once")
    @TestTransaction
    void shouldRequireAdminViewOnce() {
        this.exerciseService.findExercises(CREDENTIALS, NO_CONDITION);

        verify(this.permissionService).requireAdminView(CREDENTIALS);
    }

    @Test
    @DisplayName("An admin exercise read propagates the refusal before it queries exercises")
    @TestTransaction
    void shouldPropagateAdminViewRefusal() {
        doThrow(new PermissionDeniedException("view the administration")).when(this.permissionService)
                .requireAdminView(CREDENTIALS);

        assertThrows(PermissionDeniedException.class,
                () -> this.exerciseService.findExercises(CREDENTIALS, NO_CONDITION));
        verifyNoInteractions(this.exerciseRepository);
    }

    @ParameterizedTest
    @CsvSource({ "500, false", "501, true" })
    @DisplayName("The filtered exercise read keeps 500 exercises and reports whether more matched")
    @TestTransaction
    void shouldCutFilteredExercisesAtLimit(final int matches, final boolean cut) {
        doReturn(Collections.nCopies(matches, new ExerciseEntity())).when(this.exerciseRepository)
                .findFiltered(NO_CONDITION, 501);

        final var found = this.exerciseService.findExercises(CREDENTIALS, NO_CONDITION);

        assertEquals(500, found.items().size());
        assertEquals(cut, found.cut());
    }

    @Test
    @DisplayName("A session that ended refuses the exercise read")
    @TestTransaction
    void shouldRefuseExerciseReadOfEndedSession() {
        doThrow(new ValidationException(AppConstants.SESSION_ENDED_MESSAGE)).when(this.permissionService)
                .requireAdminView(CREDENTIALS);

        assertThrows(ValidationException.class, () -> this.exerciseService.findExercises(CREDENTIALS, NO_CONDITION));
    }
}
