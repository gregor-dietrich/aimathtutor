package de.vptr.aimathtutor.util;

import java.util.function.Supplier;

import jakarta.annotation.Nullable;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ValidationException;

import org.jboss.logging.Logger;

import com.vaadin.flow.component.UI;

import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.view.LoginView;

/**
 * Shows why a service rejected a call, such as a save or delete. Services reject invalid input with
 * {@link ValidationException}. A write the user starts on the UI thread goes through {@link #runWrite} or
 * {@link #callWrite}, which also show a permission refusal and an unexpected failure; a write run through
 * {@link AsyncDataLoader} is handled there instead. The message mapping is shared with {@link AsyncDataLoader}, which
 * shows the same text for a rejection thrown inside an asynchronous load.
 */
public final class ServiceRejectionUtil {

    private static final Logger LOG = Logger.getLogger(ServiceRejectionUtil.class);

    private static final String INVALID_INPUT = "Invalid input";

    private static final String PERMISSION_DENIED = "Permission denied";

    private ServiceRejectionUtil() {
    }

    /**
     * Runs a service call and shows the message of a rejection it throws (see {@link #isRejection}). The rejection is
     * expected user input, so it is logged at DEBUG only, and without the message, which can contain user data. A
     * rejection that the session ended also returns to the login page. Any other {@link ValidationException}
     * propagates.
     *
     * @param serviceCall
     *            the call that writes, such as saving the form's data or deleting an item
     * @return true if the call completed, false if the service rejected it
     */
    public static boolean runOrShowRejection(final Runnable serviceCall) {
        return callOrShowRejection(() -> {
            serviceCall.run();
            return Boolean.TRUE;
        }) != null;
    }

    /**
     * Like {@link #runOrShowRejection}, for a service call that returns a value.
     *
     * @param <T>
     *            the type of the call's result
     * @param serviceCall
     *            the call, which must not return null
     * @return the call's result, or null if the service rejected it
     */
    @Nullable
    public static <T> T callOrShowRejection(final Supplier<T> serviceCall) {
        try {
            return serviceCall.get();
        } catch (final ValidationException e) {
            if (!isRejection(e)) {
                throw e;
            }
            showRejection(UI.getCurrent(), rejectionMessage(e));
            return null;
        }
    }

    /**
     * Runs a write the user started and shows why it did not complete: a service rejection as
     * {@link #runOrShowRejection} shows it; a {@link PermissionDeniedException} with its message, logged at WARN
     * without a stack trace; and any other exception, a {@link ValidationException} that is no rejection included, as
     * the failure message followed by "Please try again.", logged at ERROR. Call it on the UI thread, where the
     * notifications show.
     *
     * @param write
     *            the write, followed by what the caller does once it completed, such as closing the dialog
     * @param failureMessage
     *            one sentence saying what failed, such as "Failed to save lesson.": logged on a permission refusal,
     *            shown and logged on an unexpected failure
     * @return true if the write completed, false if it was refused or failed, which has been shown by then
     */
    public static boolean runWrite(final Runnable write, final String failureMessage) {
        return callWrite(() -> {
            write.run();
            return Boolean.TRUE;
        }, failureMessage) != null;
    }

    /**
     * Like {@link #runWrite}, for a write that returns a value.
     *
     * @param <T>
     *            the type of the write's result
     * @param write
     *            the write, which must not return null
     * @param failureMessage
     *            one sentence saying what failed: logged on a permission refusal, shown and logged on an unexpected
     *            failure
     * @return the write's result, or null if it was refused or failed, which has been shown by then
     */
    @Nullable
    public static <T> T callWrite(final Supplier<T> write, final String failureMessage) {
        try {
            return callOrShowRejection(write);
        } catch (final PermissionDeniedException e) {
            LOG.warnf("%s Permission denied: %s", LogUtil.safe(failureMessage), LogUtil.safe(e.getMessage()));
            NotificationUtil.showError(e, PERMISSION_DENIED);
        } catch (final Exception e) {
            LOG.errorf(e, "%s", LogUtil.safe(failureMessage));
            NotificationUtil.showError(failureMessage + " Please try again.");
        }
        return null;
    }

    /**
     * Tells a service rejection, a plain {@link ValidationException} or a {@link ConstraintViolationException}, from
     * the other subclasses, which report a broken constraint or validator setup: a defect to log, not a message to
     * show.
     *
     * @param e
     *            the exception thrown by a service
     * @return true if the exception rejects the input
     */
    public static boolean isRejection(final ValidationException e) {
        return e.getClass() == ValidationException.class || e instanceof ConstraintViolationException;
    }

    /**
     * Maps a service rejection to the text shown to the user: the violations of a {@link ConstraintViolationException}
     * joined with "; ", otherwise the exception's message. Falls back to "Invalid input" when there is nothing to show.
     *
     * @param e
     *            the rejection thrown by a service
     * @return the user-facing message
     */
    public static String rejectionMessage(final ValidationException e) {
        if (e instanceof final ConstraintViolationException cve) {
            return cve.getConstraintViolations().stream().map(ServiceRejectionUtil::describe)
                    .reduce((a, b) -> a + "; " + b).orElse(INVALID_INPUT);
        }
        return e.getMessage() != null ? e.getMessage() : INVALID_INPUT;
    }

    private static String describe(final ConstraintViolation<?> violation) {
        String fieldName = null;
        for (final var node : violation.getPropertyPath()) {
            fieldName = node.getName();
        }
        return (fieldName != null ? fieldName : "field") + ": " + violation.getMessage();
    }

    /**
     * Shows a rejection's message and, when it says the session ended, reloads the UI onto the login page. Logs at
     * DEBUG without the message, which can contain user data.
     *
     * @param ui
     *            the UI to redirect, or null if there is none, in which case nothing redirects
     * @param message
     *            the user-facing message
     */
    static void showRejection(@Nullable final UI ui, final String message) {
        LOG.debug("Service rejected a call");
        NotificationUtil.showError(message);
        if (ui != null && AppConstants.SESSION_ENDED_MESSAGE.equals(message)) {
            LoginView.reloadToLogin(ui);
        }
    }
}
