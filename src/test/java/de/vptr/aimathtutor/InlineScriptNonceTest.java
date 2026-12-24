package de.vptr.aimathtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.servlet.http.HttpServletResponse;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.vaadin.flow.server.ServiceInitEvent;
import com.vaadin.flow.server.communication.IndexHtmlResponse;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Pins the nonce of a page's policy and scripts. A request handler stands in for Vaadin's page handler, which needs a
 * frontend bundle that a fresh checkout does not have; it completes its page through the same service method.
 */
@QuarkusTest
@DisplayName("Nonce of a page")
class InlineScriptNonceTest {

    private static final String MARKER = "nonceTestPage";
    private static final String PAGE = "<html><head><script src=\"/own.js\"></script></head><body></body></html>";
    private static final Pattern NONCE = Pattern.compile("'nonce-([^']+)'");

    @TestHTTPResource("/?" + MARKER)
    private URI page;

    @Test
    @DisplayName("each page has one policy, with a new nonce that all of its scripts carry")
    void testPagePolicyAndScriptsCarryNewNonce() throws IOException, InterruptedException {
        assertNotEquals(this.nonceOfNewPage(), this.nonceOfNewPage(), "each page must get its own nonce");
    }

    private String nonceOfNewPage() throws IOException, InterruptedException {
        try (final var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()) {
            final var response = client.send(HttpRequest.newBuilder(this.page).timeout(Duration.ofSeconds(30)).build(),
                    BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            final var policies = response.headers().allValues("Content-Security-Policy");
            assertEquals(1, policies.size(), "exactly one policy header expected: " + policies);
            final var matcher = NONCE.matcher(policies.get(0));
            final var nonce = matcher.find() ? matcher.group(1) : "";
            assertEquals(SecurityHeadersTest.POLICY.replace("script-src ", "script-src 'nonce-" + nonce + "' "),
                    policies.get(0));
            assertEquals(16, Base64.getDecoder().decode(nonce).length);
            final var scripts = Jsoup.parse(response.body()).getElementsByTag("script");
            assertEquals(List.of(nonce, nonce), scripts.eachAttr("nonce"),
                    "the page's script and the listener's must carry the nonce");
            return nonce;
        }
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "default-src 'self';")
    @DisplayName("a response without a script-src policy is refused and nothing is changed")
    void testRefusesResponseWithoutScriptSrc(@Nullable final String policy) {
        final var response = mock(HttpServletResponse.class);
        when(response.getHeader("Content-Security-Policy")).thenReturn(policy);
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
