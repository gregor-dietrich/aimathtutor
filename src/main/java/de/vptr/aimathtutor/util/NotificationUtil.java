package de.vptr.aimathtutor.util;

import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;

/**
 * Utility helper for displaying user notifications (info/warning/error).
 */
public final class NotificationUtil {

    private NotificationUtil() {
        // Utility class - prevent instantiation
    }

    /**
     * Shows a success notification
     * 
     * @param message
     *            The message to display
     */
    public static void showSuccess(final String message) {
        showNotification(message, NotificationVariant.SUCCESS, AppConstants.NOTIFICATION_DURATION_SUCCESS_MS);
    }

    /**
     * Shows an error notification
     *
     * @param message
     *            The message to display
     */
    public static void showError(final String message) {
        showNotification(message, NotificationVariant.ERROR, AppConstants.NOTIFICATION_DURATION_ERROR_MS);
    }

    /**
     * Shows an error notification with the exception's message, or the fallback when it has none
     *
     * @param error
     *            The exception whose message to display
     * @param fallback
     *            The message to display when the exception has none
     */
    public static void showError(final Throwable error, final String fallback) {
        final String message = error.getMessage();
        showError(message != null ? message : fallback);
    }

    /**
     * Shows a warning notification
     *
     * @param message
     *            The message to display
     */
    public static void showWarning(final String message) {
        showNotification(message, NotificationVariant.WARNING, AppConstants.NOTIFICATION_DURATION_WARNING_MS);
    }

    /**
     * Shows an info notification
     *
     * @param message
     *            The message to display
     */
    public static void showInfo(final String message) {
        showNotification(message, NotificationVariant.INFO, AppConstants.NOTIFICATION_DURATION_INFO_MS);
    }

    /**
     * Shows a custom notification with specified duration
     * 
     * @param message
     *            The message to display
     * @param variant
     *            The notification variant
     * @param duration
     *            Duration in milliseconds
     */
    public static void showNotification(final String message, final NotificationVariant variant, final int duration) {
        showNotification(message, variant, duration, Notification.Position.TOP_CENTER);
    }

    /**
     * Shows a notification with custom position
     * 
     * @param message
     *            The message to display
     * @param variant
     *            The notification variant
     * @param duration
     *            Duration in milliseconds
     * @param position
     *            The position of the notification
     */
    public static void showNotification(final String message, final NotificationVariant variant, final int duration,
            final Notification.Position position) {
        final var notification = new Notification();
        notification.addThemeVariants(variant);
        notification.setText(message);
        notification.setDuration(duration);
        notification.setPosition(position);
        notification.open();
    }
}
