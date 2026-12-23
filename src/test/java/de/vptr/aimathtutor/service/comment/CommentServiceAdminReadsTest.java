package de.vptr.aimathtutor.service.comment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import java.util.Collections;

import jakarta.inject.Inject;
import jakarta.validation.ValidationException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.vptr.aimathtutor.dto.CommentFilter;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.entity.CommentEntity;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.repository.CommentRepository;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.AppConstants;
import io.quarkus.test.InjectMock;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;

@QuarkusTest
class CommentServiceAdminReadsTest {

    // The mocked PermissionService accepts any credentials; the service's own checks are tested with it
    // (the guard itself is tested in PermissionServiceTest)
    private static final SessionCredentials CREDENTIALS =
            new SessionCredentials("admin-public-id", "stamp", "session-key");

    private static final CommentFilter EVERY_COMMENT = new CommentFilter(null, null, null, null, null, null, 0);

    @Inject
    private CommentService commentService;

    @InjectMock
    private PermissionService permissionService;

    @InjectSpy
    private CommentRepository commentRepository;

    @Test
    @DisplayName("The admin comment read requires the administration view exactly once")
    @TestTransaction
    void shouldRequireAdminViewOnce() {
        this.commentService.findComments(CREDENTIALS, EVERY_COMMENT);

        verify(this.permissionService).requireAdminView(CREDENTIALS);
    }

    @ParameterizedTest
    @CsvSource({ "1000, false", "1001, true" })
    @DisplayName("The admin comment read keeps 1000 comments and reports whether more matched")
    @TestTransaction
    void shouldCutCommentsAtLimit(final int matches, final boolean cut) {
        doReturn(Collections.nCopies(matches, new CommentEntity())).when(this.commentRepository)
                .findFiltered(EVERY_COMMENT, 1001);

        final var found = this.commentService.findComments(CREDENTIALS, EVERY_COMMENT);

        assertEquals(1000, found.items().size());
        assertEquals(cut, found.cut());
    }

    @Test
    @DisplayName("The admin comment read propagates the refusal")
    @TestTransaction
    void shouldPropagateAdminViewRefusal() {
        doThrow(new PermissionDeniedException("view the administration")).when(this.permissionService)
                .requireAdminView(CREDENTIALS);

        assertThrows(PermissionDeniedException.class,
                () -> this.commentService.findComments(CREDENTIALS, EVERY_COMMENT));
    }

    @Test
    @DisplayName("A session that ended refuses the comment read")
    @TestTransaction
    void shouldRefuseCommentReadOfEndedSession() {
        doThrow(new ValidationException(AppConstants.SESSION_ENDED_MESSAGE)).when(this.permissionService)
                .requireAdminView(CREDENTIALS);

        assertThrows(ValidationException.class, () -> this.commentService.findComments(CREDENTIALS, EVERY_COMMENT));
    }
}
