package de.vptr.aimathtutor;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

import jakarta.servlet.http.HttpServletResponse;

import org.jsoup.nodes.Document;

/**
 * Lets a page's own scripts run under the Content-Security-Policy, which allows no inline script: each page gets a new
 * nonce, in the policy's {@code script-src} and on every inline script of the page.
 */
final class InlineScriptNonce {

    private static final String HEADER = "Content-Security-Policy";
    private static final String DIRECTIVE = "script-src ";
    private static final SecureRandom RANDOM = new SecureRandom();

    private InlineScriptNonce() {
    }

    /**
     * Adds a new nonce to the response's policy and to the page's inline scripts. A script file gets none: the nonce
     * would admit it from any host, not only from those the policy names.
     *
     * @param page
     *            the complete page, not yet written
     * @param response
     *            the response that carries the page
     * @throws IllegalStateException
     *             if the response does not have exactly one policy, or that one has no {@code script-src}. Nothing is
     *             changed then and the request fails, so that a page never gets a looser policy.
     */
    static void add(final Document page, final HttpServletResponse response) {
        final var policies = List.copyOf(response.getHeaders(HEADER));
        if (policies.size() != 1 || !policies.getFirst().contains(DIRECTIVE)) {
            throw new IllegalStateException("A page needs exactly one " + HEADER + " header, with a script-src");
        }
        final var bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        final var nonce = Base64.getEncoder().encodeToString(bytes);
        response.setHeader(HEADER, policies.getFirst().replace(DIRECTIVE, DIRECTIVE + "'nonce-" + nonce + "' "));
        page.select("script:not([src])").attr("nonce", nonce);
    }
}
