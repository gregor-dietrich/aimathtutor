package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

import java.util.concurrent.atomic.AtomicInteger;

import jakarta.validation.UnexpectedTypeException;
import jakarta.validation.ValidationException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import de.vptr.aimathtutor.exception.PermissionDeniedException;

@DisplayName("ServiceRejectionUtil - writes a user started")
class ServiceRejectionUtilWriteTest {

    private static final String FAILURE = "Failed to save lesson.";
    private static final String FAILURE_SHOWN = "Failed to save lesson. Please try again.";

    private final AtomicInteger before = new AtomicInteger();
    private final AtomicInteger after = new AtomicInteger();

    private Runnable throwing(final RuntimeException e) {
        return () -> {
            this.before.incrementAndGet();
            throw e;
        };
    }

    @Test
    @DisplayName("A write that completes returns true, runs once and shows nothing")
    void testRunWrite_completed() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            assertTrue(ServiceRejectionUtil.runWrite(this.before::incrementAndGet, FAILURE));
            notifications.verifyNoMoreInteractions();
        }
        assertEquals(1, this.before.get());
    }

    @Test
    @DisplayName("A write with a result returns it and shows nothing")
    void testCallWrite_completed() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            assertEquals("saved", ServiceRejectionUtil.callWrite(() -> "saved", FAILURE));
            notifications.verifyNoMoreInteractions();
        }
    }

    @Test
    @DisplayName("A service rejection shows its message, returns false and skips what follows in the write")
    void testRunWrite_rejection() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            final var rejection = new ValidationException("Username taken");
            assertFalse(ServiceRejectionUtil.runWrite(() -> {
                this.throwing(rejection).run();
                this.after.incrementAndGet();
            }, FAILURE));
            notifications.verify(() -> NotificationUtil.showError("Username taken"));
            notifications.verifyNoMoreInteractions();
        }
        assertEquals(1, this.before.get());
        assertEquals(0, this.after.get());
    }

    @Test
    @DisplayName("A permission refusal shows its message, with \"Permission denied\" when it has none")
    void testRunWrite_permissionDenied() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            final var refusal = new PermissionDeniedException("Missing permission");
            assertFalse(ServiceRejectionUtil.runWrite(this.throwing(refusal), FAILURE));
            notifications.verify(() -> NotificationUtil.showError(refusal, "Permission denied"));
            notifications.verifyNoMoreInteractions();
        }
    }

    @Test
    @DisplayName("An unexpected failure shows the failure message and skips what follows in the write")
    void testRunWrite_unexpectedFailure() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            final var failure = new IllegalStateException("db down");
            assertFalse(ServiceRejectionUtil.runWrite(() -> {
                this.throwing(failure).run();
                this.after.incrementAndGet();
            }, FAILURE));
            notifications.verify(() -> NotificationUtil.showError(FAILURE_SHOWN));
            notifications.verifyNoMoreInteractions();
        }
        assertEquals(0, this.after.get());
    }

    @Test
    @DisplayName("A validation exception that is no rejection shows the failure message, not its own")
    void testRunWrite_unexpectedValidationSubclass() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            assertFalse(
                    ServiceRejectionUtil.runWrite(this.throwing(new UnexpectedTypeException("no validator")), FAILURE));
            notifications.verify(() -> NotificationUtil.showError(FAILURE_SHOWN));
            notifications.verifyNoMoreInteractions();
        }
    }

    @Test
    @DisplayName("A refused write with a result returns null")
    void testCallWrite_rejection() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            assertNull(ServiceRejectionUtil.<String>callWrite(() -> {
                throw new ValidationException("Username taken");
            }, FAILURE));
            notifications.verify(() -> NotificationUtil.showError("Username taken"));
            notifications.verifyNoMoreInteractions();
        }
    }

    @Test
    @DisplayName("A failed write with a result returns null")
    void testCallWrite_unexpectedFailure() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            assertNull(ServiceRejectionUtil.<String>callWrite(() -> {
                throw new IllegalStateException("db down");
            }, FAILURE));
            notifications.verify(() -> NotificationUtil.showError(FAILURE_SHOWN));
            notifications.verifyNoMoreInteractions();
        }
    }
}
