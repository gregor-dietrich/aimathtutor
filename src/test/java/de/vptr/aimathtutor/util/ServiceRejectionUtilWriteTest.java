package de.vptr.aimathtutor.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import jakarta.validation.UnexpectedTypeException;
import jakarta.validation.ValidationException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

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

    private static List<LogRecord> atLeast(final Level level, final List<LogRecord> records) {
        return records.stream().filter(r -> r.getLevel().intValue() >= level.intValue()).toList();
    }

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
    @DisplayName("A permission refusal is shown through its exception and logged at WARN without a stack trace")
    void testRunWrite_permissionDenied() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            final var refusal = new PermissionDeniedException("Missing permission");
            final var warnings = atLeast(Level.WARNING, TestLogCapture.capture(ServiceRejectionUtil.class,
                    () -> assertFalse(ServiceRejectionUtil.runWrite(this.throwing(refusal), FAILURE))));
            notifications.verify(() -> NotificationUtil.showError(refusal, "Permission denied"));
            notifications.verifyNoMoreInteractions();
            assertEquals(1, warnings.size());
            assertEquals(Level.WARNING.intValue(), warnings.getFirst().getLevel().intValue());
            assertNull(warnings.getFirst().getThrown());
        }
    }

    @Test
    @DisplayName("An unexpected failure shows the failure message, is logged at ERROR and skips what follows")
    void testRunWrite_unexpectedFailure() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            final var failure = new IllegalStateException("db down");
            final var errors = atLeast(Level.SEVERE, TestLogCapture.capture(ServiceRejectionUtil.class,
                    () -> assertFalse(ServiceRejectionUtil.runWrite(() -> {
                        this.throwing(failure).run();
                        this.after.incrementAndGet();
                    }, FAILURE))));
            notifications.verify(() -> NotificationUtil.showError(FAILURE_SHOWN));
            notifications.verifyNoMoreInteractions();
            assertEquals(1, errors.size());
            assertEquals(Level.SEVERE.intValue(), errors.getFirst().getLevel().intValue());
            assertEquals(failure, errors.getFirst().getThrown());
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
    @DisplayName("A REST exception with a 4xx status is no rejection: the failure message shows, logged at ERROR")
    void testRunWrite_webApplicationExceptionIsUnexpected() {
        try (MockedStatic<NotificationUtil> notifications = mockStatic(NotificationUtil.class)) {
            final var failure = new WebApplicationException("refused", Response.Status.BAD_REQUEST);
            final var errors = atLeast(Level.SEVERE, TestLogCapture.capture(ServiceRejectionUtil.class,
                    () -> assertFalse(ServiceRejectionUtil.runWrite(this.throwing(failure), FAILURE))));
            notifications.verify(() -> NotificationUtil.showError(FAILURE_SHOWN));
            notifications.verifyNoMoreInteractions();
            assertEquals(1, errors.size());
            assertEquals(failure, errors.getFirst().getThrown());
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
