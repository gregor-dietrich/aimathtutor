package de.vptr.aimathtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.StreamSupport;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vaadin.flow.server.ServiceInitEvent;
import com.vaadin.flow.server.WrappedSession;
import com.vaadin.flow.shared.ApplicationConstants;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Signs in with the requests Vaadin's client sends and pins what signing in does to the session: it gets a new ID, the
 * old servlet session ends, the push ID is renewed and the other pages close. A request that was already waiting gets
 * no new page, and its answer leaves the session cookie alone. No assertion prints a session ID, push ID or security
 * key.
 */
@QuarkusTest
@Timeout(60)
@DisplayName("Sign-in over HTTP")
class SignInHttpTest {

    private static final String WELCOME = "Welcome, student1!";
    private static final String LOGIN_ONLY = "vaadin-password-field";
    private static final String SECURITY_KEY = "Vaadin-Security-Key";
    private static final String HOLD = "signInTestHold";

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final ObjectMapper JSON = new ObjectMapper();

    @TestHTTPResource("/")
    private URI root;

    @Inject
    SessionHooks hooks;

    @Test
    @DisplayName("Signing in moves the browser to a new session ID and closes the other page")
    void testSignInChangesSessionIdAndClosesOtherPage() throws Exception {
        final var browser = new Browser(this.root, "");
        final var loginPage = browser.open("login");
        final var otherPage = browser.open("login");
        final var holderOfTheOldId = new Browser(this.root, browser.cookie);

        loginPage.signIn();

        assertFalse(browser.hasSameSessionAs(holderOfTheOldId), "the session cookie must change");
        final var signedIn = browser.open("").content;
        assertTrue(signedIn.contains(WELCOME) && !signedIn.contains(LOGIN_ONLY), "new cookie: start page expected");
        final var stale = holderOfTheOldId.open("").content;
        assertTrue(stale.contains(LOGIN_ONLY) && !stale.contains(WELCOME), "old cookie: login page expected");
        assertTrue(otherPage.isGone(), "the other page must be closed");
    }

    @Test
    @DisplayName("Signing in ends the old servlet session instead of renaming it")
    void testSignInEndsOldServletSession() throws Exception {
        final var loginPage = new Browser(this.root, "").open("login");
        final var oldSession = this.hooks.latestSession();

        loginPage.signIn();

        assertThrows(IllegalStateException.class, () -> oldSession.getAttribute("any"));
    }

    @Test
    @DisplayName("Signing in renews the push ID")
    void testSignInRenewsPushId() throws Exception {
        final var browser = new Browser(this.root, "");
        final var loginPage = browser.open("login");

        loginPage.signIn();
        final var startPage = browser.open("");

        assertFalse(loginPage.pushId.isEmpty() || startPage.pushId.isEmpty(), "both pages must get a push ID");
        assertFalse(loginPage.hasSamePushIdAs(startPage), "the push ID must change");
    }

    @Test
    @DisplayName("A request for a new page that was waiting during the sign-in gets none")
    void testWaitingRequestGetsNoPageAfterSignIn() throws Exception {
        final var browser = new Browser(this.root, "");
        final var loginPage = browser.open("login");

        final var response = this.answerHeldDuringSignIn(browser.request("v-r=init&location=&" + HOLD), loginPage);

        assertEquals(500, response.statusCode());
        assertFalse(response.body().contains(SECURITY_KEY), "the response must hold no security key");
        assertFalse(response.body().contains(ApplicationConstants.UIDL_PUSH_ID), "the response must hold no push ID");
    }

    @Test
    @DisplayName("Another page's request that was waiting during the sign-in does not replace the session cookie")
    void testWaitingRequestKeepsSessionCookie() throws Exception {
        final var browser = new Browser(this.root, "");
        final var loginPage = browser.open("login");
        final var otherPage = browser.open("login");

        final var response = this.answerHeldDuringSignIn(
                browser.request("v-r=uidl&v-uiId=" + otherPage.uiId + "&" + HOLD).POST(BodyPublishers.ofString("{}")),
                loginPage);

        assertTrue(JSON.readTree(response.body()).path("meta").path("sessionExpired").booleanValue(),
                "the response must tell the other page that its session ended");
    }

    /** Sends the request, signs in while the server holds it, and returns its response, which must set no cookie. */
    private HttpResponse<String> answerHeldDuringSignIn(final HttpRequest.Builder request, final Page loginPage)
            throws Exception {
        final var waiting = HTTP.sendAsync(request.build(), BodyHandlers.ofString());
        try {
            this.hooks.awaitHeldRequest();
            loginPage.signIn();
        } finally {
            this.hooks.releaseHeldRequest();
        }
        final var response = waiting.get(30, TimeUnit.SECONDS);
        assertTrue(response.headers().allValues("Set-Cookie").isEmpty(), "the response must set no session cookie");
        return response;
    }

    /**
     * Remembers the servlet session of the Vaadin session created last, and holds a request that carries {@code HOLD}
     * between Vaadin's session lookup and its handling. Every other request passes through.
     */
    @ApplicationScoped
    static class SessionHooks {

        private final Semaphore arrived = new Semaphore(0);
        private final Semaphore goOn = new Semaphore(0);

        @Nullable
        private volatile WrappedSession servletSession;

        void listen(@Observes final ServiceInitEvent event) {
            event.getSource().addSessionInitListener(init -> this.servletSession = init.getSession().getSession());
            event.addRequestHandler((session, request, response) -> {
                if (request.getParameter(HOLD) != null) {
                    this.arrived.release();
                    await(this.goOn);
                }
                return false;
            });
        }

        /** Waits longer than the requests' 30 s, so that a slow sign-in fails the test, not the held request. */
        private static void await(final Semaphore signal) throws IOException {
            try {
                if (!signal.tryAcquire(45, TimeUnit.SECONDS)) {
                    throw new IOException("Timed out waiting for the test");
                }
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while waiting for the test", e);
            }
        }

        WrappedSession latestSession() {
            return Objects.requireNonNull(this.servletSession);
        }

        void awaitHeldRequest() throws IOException {
            await(this.arrived);
        }

        void releaseHeldRequest() {
            this.goOn.release();
        }
    }

    /** Keeps the session cookie the server set last, as a browser does. */
    private static final class Browser {

        private final URI root;
        private String cookie;

        Browser(final URI root, final String cookie) {
            this.root = root;
            this.cookie = cookie;
        }

        boolean hasSameSessionAs(final Browser other) {
            return this.cookie.equals(other.cookie);
        }

        Page open(final String location) throws IOException, InterruptedException {
            return new Page(this, location);
        }

        HttpRequest.Builder request(final String query) {
            final var request = HttpRequest.newBuilder(this.root.resolve("/?" + query)).timeout(Duration.ofSeconds(30));
            return this.cookie.isEmpty() ? request : request.header("Cookie", this.cookie);
        }

        String send(final HttpRequest.Builder request) throws IOException, InterruptedException {
            final var response = HTTP.send(request.build(), BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            response.headers().allValues("Set-Cookie").stream().filter(value -> value.startsWith("JSESSIONID="))
                    .forEach(value -> this.cookie = value.split(";", 2)[0]);
            return response.body();
        }
    }

    /** A browser page, reduced to the part of Vaadin's UIDL protocol these tests take. */
    private static final class Page {

        private final Browser browser;
        private final int uiId;
        private final String csrfToken;
        private final String pushId;
        private final ArrayNode changes = JSON.createArrayNode();
        private final String content;
        private int syncId;
        private int clientId;

        Page(final Browser browser, final String location) throws IOException, InterruptedException {
            this.browser = browser;
            final var config =
                    JSON.readTree(browser.send(browser.request("v-r=init&location=" + location))).path("appConfig");
            this.uiId = config.path("v-uiId").intValue();
            this.csrfToken = config.path("uidl").path(SECURITY_KEY).asText();
            this.pushId = config.path("uidl").path(ApplicationConstants.UIDL_PUSH_ID).asText();

            // The init response holds an empty page. The client then asks for the view of its location.
            final var navigation = event(1, "ui-navigate");
            navigation.putObject("data").put("route", location).put("query", "").put("appShellTitle", "")
                    .put("trigger", "").putNull("historyState");
            this.content = this.send(navigation);
        }

        boolean hasSamePushIdAs(final Page other) {
            return this.pushId.equals(other.pushId);
        }

        /**
         * Types student1's credentials and clicks the login button, found by its Enter shortcut: the page's title has
         * the same text.
         */
        void signIn() throws IOException, InterruptedException {
            final var button = this.node(change -> "data-vaadin-shortcut-owner".equals(change.path("key").asText()));
            final var response = this.send(this.typing("Username"), this.typing("Password"), event(button, "click"));
            assertTrue(response.contains("\"./\""), "the sign-in must send the browser to the start page");
        }

        /** Tells whether the server refuses this page's requests, as it does once it has closed the page. */
        boolean isGone() throws IOException, InterruptedException {
            return JSON.readTree(this.send()).path("meta").path("sessionExpired").booleanValue();
        }

        private String send(final JsonNode... invocations) throws IOException, InterruptedException {
            final var message = JSON.createObjectNode().put("csrfToken", this.csrfToken).put("syncId", this.syncId)
                    .put("clientId", this.clientId);
            message.putArray("rpc").addAll(List.of(invocations));
            final var body = this.browser.send(this.browser.request("v-r=uidl&v-uiId=" + this.uiId)
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(BodyPublishers.ofString(message.toString())));
            final var answer = JSON.readTree(body);
            this.syncId = answer.path("syncId").intValue();
            this.clientId = answer.path("clientId").intValue();
            answer.path("changes").forEach(this.changes::add);
            return body;
        }

        private static ObjectNode event(final int node, final String type) {
            return JSON.createObjectNode().put("type", "event").put("node", node).put("event", type);
        }

        /** The message that sets a field's {@code value} property (feature 1) to what the user typed. */
        private ObjectNode typing(final String label) {
            return JSON.createObjectNode().put("type", "mSync")
                    .put("node",
                            this.node(change -> label.equals(change.path("value").asText())
                                    && "label".equals(change.path("key").asText())))
                    .put("feature", 1).put("property", "value").put("value", "student1");
        }

        /** Returns the node of the last matching change. */
        private int node(final Predicate<JsonNode> matching) {
            return StreamSupport.stream(this.changes.spliterator(), false).filter(matching)
                    .reduce((older, newer) -> newer).orElseThrow().path("node").intValue();
        }
    }
}
