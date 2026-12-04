package de.vptr.aimathtutor.exception;

/**
 * Permanent AI provider failure that retrying would not fix: a client HTTP error other than 408/429, a missing API key,
 * invalid configuration, a reply the provider stopped for an unexpected finish reason, or an empty response. Used as
 * the {@code abortOn} target for {@code @Retry} on the provider services so the call fails fast.
 */
public class NonRetryableProviderException extends ProviderException {

    private static final long serialVersionUID = 1L;

    public NonRetryableProviderException(final String providerName, final String message) {
        super(providerName, message, NO_HTTP_STATUS, null);
    }

    public NonRetryableProviderException(final String providerName, final String message, final Throwable cause) {
        super(providerName, message, NO_HTTP_STATUS, cause);
    }

    public NonRetryableProviderException(final String providerName, final String message, final int httpStatus) {
        super(providerName, message, httpStatus, null);
    }
}
