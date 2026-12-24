package de.vptr.aimathtutor;

import java.security.SecureRandom;
import java.util.Base64;

import jakarta.servlet.http.HttpServletResponse;

import org.jsoup.nodes.Document;

/**
 * Lets a page's own scripts run under the Content-Security-Policy, which allows no inline script: each page gets a new
 * nonce, in the policy's {@code script-src} and on every script of the page.
 */
final class InlineScriptNonce {

    private static final String HEADER = "Content-Security-Policy";
    private static final String DIRECTIVE = "script-src ";
    private static final SecureRandom RANDOM = new SecureRandom();

    private InlineScriptNonce() {
    }

    /**
     * Adds a new nonce to the response's policy and to the page's scripts.
     *
     * @param page
     *            the complete page, not yet written
     * @param response
     *            the response that carries the page
     * @throws IllegalStateException
     *             if the response has no policy with a {@code script-src}. Nothing is changed then and the request
     *             fails, so that a page never gets a looser policy.
     */
    static void add(final Document page, final HttpServletResponse response) {
        final var policy = response.getHeader(HEADER);
        if (policy == null || !policy.contains(DIRECTIVE)) {
            throw new IllegalStateException("No " + HEADER + " header with a script-src to add the page's nonce to");
        }
        final var bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        final var nonce = Base64.getEncoder().encodeToString(bytes);
        response.setHeader(HEADER, policy.replace(DIRECTIVE, DIRECTIVE + "'nonce-" + nonce + "' "));
        page.getElementsByTag("script").forEach(script -> script.attr("nonce", nonce));
    }
}
