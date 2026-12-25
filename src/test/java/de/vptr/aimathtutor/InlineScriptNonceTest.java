package de.vptr.aimathtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.servlet.http.HttpServletResponse;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.vaadin.flow.server.ServiceInitEvent;
import com.vaadin.flow.server.communication.IndexHtmlResponse;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Pins the nonce of a page's policy and inline scripts. A request handler stands in for Vaadin's page handler, which
 * needs a frontend bundle that a fresh checkout does not have; it completes its page through the same service method.
 */
@QuarkusTest
@DisplayName("Nonce of a page")
class InlineScriptNonceTest {

    private static final String MARKER = "nonceTestPage";
    private static final String PAGE = "<html><head><script src=\"/own.js\"></script><script>window.own = 1;</script>"
            + "</head><body></body></html>";
    private static final Pattern NONCE = Pattern.compile("'nonce-([^']+)'");

    @TestHTTPResource("/?" + MARKER)
    private URI page;

    @Test
    @DisplayName("each page of a session has one policy, with a new nonce that all of its inline scripts carry")
    void testPagePolicyAndInlineScriptsCarryNewNonce() throws IOException, InterruptedException {
        final var cookies = new CookieManager();
        try (final var client =
                HttpClient.newBuilder().cookieHandler(cookies).connectTimeout(Duration.ofSeconds(10)).build()) {
            final var nonce = this.nonceOfNewPage(client);
            assertFalse(cookies.getCookieStore().getCookies().isEmpty(), "the first page should start a session");
            assertNotEquals(nonce, this.nonceOfNewPage(client), "each page must get its own nonce");
        }
    }

    private String nonceOfNewPage(final HttpClient client) throws IOException, InterruptedException {
        final var response = client.send(HttpRequest.newBuilder(this.page).timeout(Duration.ofSeconds(30)).build(),
                BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        final var policies = response.headers().allValues("Content-Security-Policy");
        assertEquals(1, policies.size(), "exactly one policy header expected: " + policies);
        final var matcher = NONCE.matcher(policies.getFirst());
        final var nonce = matcher.find() ? matcher.group(1) : "";
        assertEquals(SecurityHeadersTest.POLICY.replace("script-src ", "script-src 'nonce-" + nonce + "' "),
                policies.getFirst());
        assertEquals(16, Base64.getDecoder().decode(nonce).length);
        final var document = Jsoup.parse(response.body());
        assertEquals(List.of(nonce, nonce), document.select("script:not([src])").eachAttr("nonce"),
                "the page's inline script and the listener's must carry the nonce");
        assertEquals(List.of(), document.select("script[src]").eachAttr("nonce"),
                "a nonce would admit a script file from any host");
        return nonce;
    }

    static Stream<List<String>> refusedPolicies() {
        return Stream.of(List.of(), List.of("default-src 'self';"),
                List.of(SecurityHeadersTest.POLICY, "img-src 'none';"));
    }

    @ParameterizedTest
    @MethodSource("refusedPolicies")
    @DisplayName("a response without exactly one policy, or whose policy has no script-src, is refused unchanged")
    void testRefusesOtherPolicies(final List<String> policies) {
        final var response = mock(HttpServletResponse.class);
        when(response.getHeaders("Content-Security-Policy")).thenReturn(policies);
        final var document = Jsoup.parse(PAGE);

        assertThrows(IllegalStateException.class, () -> InlineScriptNonce.add(document, response));

        assertTrue(document.getElementsByTag("script").eachAttr("nonce").isEmpty(), "no script must get a nonce");
        verify(response, never()).setHeader(anyString(), anyString());
    }

    /**
     * Answers a request that carries {@code MARKER} with a small page, to which a page listener added an inline script.
     * Every other request and page passes through.
     */
    @ApplicationScoped
    static class TestPage {

        void listen(@Observes final ServiceInitEvent event) {
            event.addIndexHtmlRequestListener(response -> {
                if (response.getVaadinRequest().getParameter(MARKER) != null) {
                    response.getDocument().head().appendElement("script").text("window.probe = 1;");
                }
            });
            event.addRequestHandler((session, request, response) -> {
                if (request.getParameter(MARKER) == null) {
                    return false;
                }
                final var document = Jsoup.parse(PAGE);
                // Vaadin's page handler holds the session lock while the page listeners run
                session.lock();
                try {
                    request.getService().modifyIndexHtmlResponse(new IndexHtmlResponse(request, response, document));
                } finally {
                    session.unlock();
                }
                response.setContentType("text/html;charset=utf-8");
                response.getOutputStream().write(document.html().getBytes(StandardCharsets.UTF_8));
                return true;
            });
        }
    }
}
