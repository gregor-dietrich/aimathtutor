package de.vptr.aimathtutor.component.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mockStatic;

import java.util.Set;

import jakarta.validation.ConstraintViolationException;
import jakarta.validation.UnexpectedTypeException;
import jakarta.validation.ValidationException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import de.vptr.aimathtutor.component.layout.CommentsPanel.WriteResult;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.NotificationUtil;

@DisplayName("CommentsPanel - how a write ended")
class CommentsPanelWriteTest {

    private static final String FAILURE = "Failed to flag comment.";
    private static final String FAILURE_SHOWN = FAILURE + " Please try again.";

    private static Runnable throwing(final RuntimeException e) {
        return () -> {
            throw e;
        };
    }

    @Test
    @DisplayName("A write that completes is done and shows nothing")
    void testRunWrite_completed() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            assertEquals(WriteResult.DONE, CommentsPanel.runWrite(() -> {
            }, FAILURE));
            notifications.verifyNoMoreInteractions();
        }
    }

    @Test
    @DisplayName("A refusal saying the comment is unavailable is unavailable and shows that message")
    void testRunWrite_unavailable() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            assertEquals(WriteResult.UNAVAILABLE, CommentsPanel
                    .runWrite(throwing(new ValidationException(AppConstants.COMMENT_UNAVAILABLE_MESSAGE)), FAILURE));
            notifications.verify(() -> NotificationUtil.showError(AppConstants.COMMENT_UNAVAILABLE_MESSAGE));
            notifications.verifyNoMoreInteractions();
        }
    }

    @Test
    @DisplayName("Any other refusal is refused and shows its message")
    void testRunWrite_otherRefusal() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            assertEquals(WriteResult.REFUSED,
                    CommentsPanel.runWrite(throwing(new ValidationException("Comment cannot be empty")), FAILURE));
            notifications.verify(() -> NotificationUtil.showError("Comment cannot be empty"));
            notifications.verifyNoMoreInteractions();
        }
    }

    @Test
    @DisplayName("A validation subclass that is no rejection is refused and shows the failure message")
    void testRunWrite_nonRejectionSubclass() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            assertEquals(WriteResult.REFUSED, CommentsPanel.runWrite(
                    throwing(new UnexpectedTypeException(AppConstants.COMMENT_UNAVAILABLE_MESSAGE)), FAILURE));
            notifications.verify(() -> NotificationUtil.showError(FAILURE_SHOWN));
            notifications.verifyNoMoreInteractions();
        }
    }

    @Test
    @DisplayName("A constraint violation carrying the unavailable message is refused and shows its violations")
    void testRunWrite_constraintViolationSubclass() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            assertEquals(WriteResult.REFUSED,
                    CommentsPanel.runWrite(throwing(
                            new ConstraintViolationException(AppConstants.COMMENT_UNAVAILABLE_MESSAGE, Set.of())),
                            FAILURE));
            notifications.verify(() -> NotificationUtil.showError("Invalid input"));
            notifications.verifyNoMoreInteractions();
        }
    }

    @Test
    @DisplayName("A permission refusal is refused and shows its reason")
    void testRunWrite_permissionDenied() {
        final var denied = new PermissionDeniedException("Missing permission");
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            assertEquals(WriteResult.REFUSED, CommentsPanel.runWrite(throwing(denied), FAILURE));
            notifications.verify(() -> NotificationUtil.showError(denied, "Permission denied"));
            notifications.verifyNoMoreInteractions();
        }
    }

    @Test
    @DisplayName("An unexpected failure is refused and shows the failure message")
    void testRunWrite_unexpectedFailure() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            assertEquals(WriteResult.REFUSED,
                    CommentsPanel.runWrite(throwing(new IllegalStateException("db down")), FAILURE));
            notifications.verify(() -> NotificationUtil.showError(FAILURE_SHOWN));
            notifications.verifyNoMoreInteractions();
        }
    }
}
