package de.vptr.aimathtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.vertx.core.MultiMap;

@DisplayName("SessionCookieHardening")
class SessionCookieHardeningTest {

    private static final String SET_COOKIE = "Set-Cookie";

    @Test
    @DisplayName("a bare session cookie gains HttpOnly and SameSite=Lax")
    void testHarden_bareSessionCookie() {
        assertEquals("JSESSIONID=abc; path=/; HttpOnly; SameSite=Lax",
                SessionCookieHardening.harden("JSESSIONID=abc; path=/", false));
    }

    @Test
    @DisplayName("a cookie with another name is unchanged, secure or not")
    void testHarden_otherCookie() {
        assertEquals("theme=dark; path=/", SessionCookieHardening.harden("theme=dark; path=/", true));
        assertEquals("XJSESSIONID=abc", SessionCookieHardening.harden("XJSESSIONID=abc", true));
    }

    @ParameterizedTest
    @ValueSource(strings = { "JSESSIONID=abc; path=/; HttpOnly; SameSite=Lax",
            "JSESSIONID=abc; path=/; httponly; samesite=lax", "JSESSIONID=abc; path=/; HTTPONLY; SAMESITE=Lax" })
    @DisplayName("a session cookie that has both attributes, in any case, gets no duplicate")
    void testHarden_attributesPresent(final String value) {
        assertEquals(value, SessionCookieHardening.harden(value, false));
    }

    @Test
    @DisplayName("a session cookie with only one attribute gains the other")
    void testHarden_oneAttributePresent() {
        assertEquals("JSESSIONID=abc; HttpOnly; SameSite=Lax",
                SessionCookieHardening.harden("JSESSIONID=abc; HttpOnly", false));
        assertEquals("JSESSIONID=abc; SameSite=Strict; HttpOnly",
                SessionCookieHardening.harden("JSESSIONID=abc; SameSite=Strict", false));
    }

    @Test
    @DisplayName("a bare session cookie gains Secure last when secure")
    void testHarden_secureAppended() {
        assertEquals("JSESSIONID=abc; path=/; HttpOnly; SameSite=Lax; Secure",
                SessionCookieHardening.harden("JSESSIONID=abc; path=/", true));
    }

    @ParameterizedTest
    @ValueSource(strings = { "JSESSIONID=abc; HttpOnly; SameSite=Lax; Secure",
            "JSESSIONID=abc; HttpOnly; SameSite=Lax; secure", "JSESSIONID=abc; HttpOnly; SameSite=Lax; SECURE; path=/",
            "JSESSIONID=abc; HttpOnly; SameSite=None; Secure" })
    @DisplayName("a session cookie that has Secure, in any case, gets no second one")
    void testHarden_securePresent(final String value) {
        assertEquals(value, SessionCookieHardening.harden(value, true));
    }

    @Test
    @DisplayName("text that merely starts like Secure is not mistaken for the attribute")
    void testHarden_secureLookalike() {
        assertEquals("JSESSIONID=abc; Securex=1; HttpOnly; SameSite=Lax; Secure",
                SessionCookieHardening.harden("JSESSIONID=abc; Securex=1", true));
    }

    @Test
    @DisplayName("Secure is not added when the response is not over HTTPS")
    void testHarden_notSecure() {
        assertFalse(SessionCookieHardening.harden("JSESSIONID=abc", false).contains("Secure"));
    }

    @Test
    @DisplayName("a session cookie's deletion gains the attributes")
    void testHarden_deletionCookie() {
        assertEquals(
                "JSESSIONID=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/; HttpOnly; SameSite=Lax; Secure",
                SessionCookieHardening.harden("JSESSIONID=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/",
                        true));
    }

    @Test
    @DisplayName("hardenSetCookies keeps another cookie unchanged and in its place")
    void testHardenSetCookies_keepsOtherCookie() {
        final var headers = MultiMap.caseInsensitiveMultiMap();
        headers.add(SET_COOKIE, "theme=dark");
        headers.add(SET_COOKIE, "JSESSIONID=abc");
        SessionCookieHardening.hardenSetCookies(headers, false);
        assertEquals(List.of("theme=dark", "JSESSIONID=abc; HttpOnly; SameSite=Lax"), headers.getAll(SET_COOKIE));
    }

    @Test
    @DisplayName("hardenSetCookies leaves headers without a session cookie untouched")
    void testHardenSetCookies_noSessionCookie() {
        final var headers = MultiMap.caseInsensitiveMultiMap();
        headers.add(SET_COOKIE, "theme=dark");
        headers.add("X-Other", "1");
        SessionCookieHardening.hardenSetCookies(headers, true);
        assertEquals(List.of("theme=dark"), headers.getAll(SET_COOKIE));
        assertEquals(List.of("1"), headers.getAll("X-Other"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "https", "HTTPS", " https ", "https, http", "wss", "WSS, ws" })
    @DisplayName("X-Forwarded-Proto https or wss as its first element counts as TLS")
    void testOverTls_https(final String proto) {
        assertTrue(SessionCookieHardening.overTls(false, proto));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "http", "http, https", "ws", "wss2", "", " " })
    @DisplayName("any other X-Forwarded-Proto does not count as TLS")
    void testOverTls_notHttps(final String proto) {
        assertFalse(SessionCookieHardening.overTls(false, proto));
    }

    @Test
    @DisplayName("a TLS connection counts as TLS whatever the header says")
    void testOverTls_ssl() {
        assertTrue(SessionCookieHardening.overTls(true, null));
        assertTrue(SessionCookieHardening.overTls(true, "http"));
    }
}
