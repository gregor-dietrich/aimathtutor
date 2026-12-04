package de.vptr.aimathtutor.service.ai;

import java.util.concurrent.TimeUnit;

import jakarta.annotation.Nullable;
import jakarta.annotation.PreDestroy;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientBuilder;

import org.jboss.logging.Logger;

import de.vptr.aimathtutor.exception.NonRetryableProviderException;
import de.vptr.aimathtutor.util.LogUtil;

/**
 * Base class for AI provider services (OpenAI, Google, Ollama).
 */
public abstract class AbstractProviderService {

    private static final Logger LOG = Logger.getLogger(AbstractProviderService.class);

    /** Code points of a finish reason a refusal quotes; the longest documented value has 25. */
    static final int MAX_QUOTED_FINISH_REASON = 64;

    @Inject
    protected AiConfigService aiConfigService;

    @Nullable
    private volatile Client client;

    /**
     * Get or create the JAX-RS Client with thread-safe double-checked locking.
     */
    protected Client getClient() {
        Client localClient = this.client;
        if (localClient == null) {
            synchronized (this) {
                localClient = this.client;
                if (localClient == null) {
                    this.client = localClient =
                            ClientBuilder.newBuilder().connectTimeout(this.getConnectTimeoutSeconds(), TimeUnit.SECONDS)
                                    .readTimeout(this.getReadTimeoutSeconds(), TimeUnit.SECONDS).build();
                    LOG.debugf("Created %s JAX-RS Client (connectTimeout=%ss, readTimeout=%ss)",
                            LogUtil.safe(this.getProviderName()), this.getConnectTimeoutSeconds(),
                            this.getReadTimeoutSeconds());
                }
            }
        }
        return localClient;
    }

    /**
     * Test seam: replaces the JAX-RS client, so a test can inject a mock instead of calling a provider. Production code
     * never calls it.
     */
    protected void setClient(final Client client) {
        synchronized (this) {
            final Client previous = this.client;
            if (previous != null && !previous.equals(client)) {
                try {
                    previous.close();
                } catch (final Exception e) {
                    LOG.debugf(e, "Error closing previous %s JAX-RS Client", LogUtil.safe(this.getProviderName()));
                }
            }
            this.client = client;
        }
    }

    /**
     * Default connection timeout in seconds. Override if necessary.
     */
    protected int getConnectTimeoutSeconds() {
        return 10;
    }

    /**
     * Default read timeout in seconds. Override if necessary.
     */
    protected int getReadTimeoutSeconds() {
        return 60;
    }

    /**
     * Clean up JAX-RS client resources when the bean is destroyed.
     */
    @PreDestroy
    public void cleanup() {
        final Client localClient;
        synchronized (this) {
            localClient = this.client;
            this.client = null;
        }
        if (localClient != null) {
            localClient.close();
            LOG.debugf("Closed %s JAX-RS Client", LogUtil.safe(this.getProviderName()));
        }
    }

    /**
     * The configuration key prefix for this provider (e.g. "openai", "google", "ollama"). Its {@code <prefix>.model}
     * key needs a built-in default in {@link AiConfigService}.
     */
    protected abstract String getConfigPrefix();

    /**
     * Human-readable provider name used in error messages and logs.
     */
    protected abstract String getProviderName();

    /**
     * Whether the provider is fully configured and usable.
     */
    public abstract boolean isConfigured();

    /**
     * The currently configured model name.
     */
    public String getModel() {
        return this.aiConfigService.getConfigValue(this.getConfigPrefix() + AiConfigKeys.SUFFIX_MODEL);
    }

    /**
     * Returns true if the API key is non-null, non-blank, and neither an unresolved placeholder (e.g.
     * {@code ${app.openai.api.key}}) nor the {@code not-configured} placeholder that {@code application.properties}
     * ships.
     */
    protected static boolean isApiKeyConfigured(@Nullable final String apiKey) {
        return apiKey != null && !apiKey.isBlank() && !apiKey.startsWith("${") && !"not-configured".equals(apiKey);
    }

    /**
     * Logs a warning and throws {@link NonRetryableProviderException} when the API key is missing.
     *
     * @param apiKey
     *            the resolved API key value
     * @param envVarName
     *            the environment variable users should set
     */
    protected void requireApiKey(@Nullable final String apiKey, final String envVarName) {
        if (!isApiKeyConfigured(apiKey)) {
            throw this.logged(new NonRetryableProviderException(this.getProviderName(),
                    "API key not configured. Please set the " + envVarName + " property"));
        }
    }

    /**
     * Logs a warning and throws {@link NonRetryableProviderException} when the response content is empty.
     */
    protected String requireNonEmptyContent(@Nullable final String content) {
        if (content == null || content.isBlank()) {
            throw this.logged(new NonRetryableProviderException(this.getProviderName(), "Empty response"));
        }
        return content;
    }

    /**
     * Logs one warning and returns the refusal for a reply the provider stopped for a reason that is not a normal or
     * token-limit stop, such as a safety or policy stop or a value this code does not know. The caller throws it. The
     * reason is provider text of any length, so only its first {@value #MAX_QUOTED_FINISH_REASON} code points are
     * quoted.
     */
    protected NonRetryableProviderException refusedFinish(@Nullable final String finishReason) {
        final var quoted = finishReason == null
                || finishReason.codePointCount(0, finishReason.length()) <= MAX_QUOTED_FINISH_REASON ? finishReason
                        : finishReason.substring(0, finishReason.offsetByCodePoints(0, MAX_QUOTED_FINISH_REASON))
                                + "...";
        return this.logged(new NonRetryableProviderException(this.getProviderName(),
                "Reply stopped by the provider (finish reason: " + quoted + ")"));
    }

    /**
     * Logs a warning and throws {@link NonRetryableProviderException} when a required dynamic configuration value is
     * missing.
     */
    protected void requireConfigured(@Nullable final String value, final String settingDescription) {
        if (value == null || value.isBlank()) {
            throw this.logged(new NonRetryableProviderException(this.getProviderName(),
                    settingDescription + " not configured. Please configure via admin settings."));
        }
    }

    /**
     * Re-validates a provider URL at HTTP-call time. Closes the TOCTOU gap between admin save and dispatch: if the URL
     * has been changed (or its hostname now resolves to a non-public address) the request is aborted before any traffic
     * leaves the JVM. The HTTP client resolves the host again when it connects; that DNS-rebinding window is an
     * accepted risk (AGENTS.md, "AI Configuration"). Wraps {@link AiConfigService#validateProviderApiUrl} so the caller
     * gets a {@link NonRetryableProviderException} (which aborts {@code @Retry}) instead of a raw
     * {@link IllegalArgumentException}. It logs a warning before it throws.
     */
    protected void requireSafeProviderUrl(final String url, final AiConfigService.ProviderType providerType) {
        try {
            this.aiConfigService.validateProviderApiUrl(url, providerType);
        } catch (final IllegalArgumentException e) {
            throw this.logged(new NonRetryableProviderException(this.getProviderName(),
                    providerType + " API URL rejected by SSRF guard: " + e.getMessage(), e));
        }
    }

    /**
     * Logs the refusal as one warning (its message starts with the provider name), so a failure whose future was
     * cancelled meanwhile is not lost. A refusal the chat then shows is logged there again.
     */
    private NonRetryableProviderException logged(final NonRetryableProviderException e) {
        LOG.warnf("%s", LogUtil.safe(e.getMessage()));
        return e;
    }
}
