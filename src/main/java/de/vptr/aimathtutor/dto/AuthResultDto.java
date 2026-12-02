package de.vptr.aimathtutor.dto;

/**
 * Result object returned by authentication operations. Encapsulates a status and an optional user-facing message.
 */
public final class AuthResultDto {

    /**
     * Status codes for authentication results.
     */
    public enum Status {
        SUCCESS, INVALID_CREDENTIALS, THROTTLED, BACKEND_UNAVAILABLE, INVALID_INPUT
    }

    private final Status status;
    private final String message;

    private AuthResultDto(final Status status, final String message) {
        this.status = status;
        this.message = message;
    }

    /**
     * Convenience factory for a successful authentication result.
     */
    public static AuthResultDto success() {
        return new AuthResultDto(Status.SUCCESS, "Authentication successful");
    }

    /**
     * Convenience factory for invalid credential result.
     */
    public static AuthResultDto invalidCredentials() {
        return new AuthResultDto(Status.INVALID_CREDENTIALS, "Invalid username or password");
    }

    /**
     * Convenience factory for a sign-in refused by a login throttle: before its password check, or after it with the
     * outcome withheld.
     */
    public static AuthResultDto throttled() {
        return new AuthResultDto(Status.THROTTLED, "Too many failed attempts. Try again later.");
    }

    /**
     * Convenience factory for a sign-in that failed on a server error, such as a database error.
     */
    public static AuthResultDto backendUnavailable() {
        return new AuthResultDto(Status.BACKEND_UNAVAILABLE,
                "Authentication service temporarily unavailable. Please try again later.");
    }

    /**
     * Convenience factory for invalid input result.
     */
    public static AuthResultDto invalidInput() {
        return new AuthResultDto(Status.INVALID_INPUT, "Username and password are required");
    }

    /**
     * Return the authentication status code.
     */
    public Status getStatus() {
        return this.status;
    }

    /**
     * Return the user-facing message associated with this result.
     */
    public String getMessage() {
        return this.message;
    }

    /**
     * Convenience boolean indicating whether authentication succeeded.
     *
     * @return true if status == SUCCESS
     */
    public boolean isSuccess() {
        return this.status == Status.SUCCESS;
    }
}
