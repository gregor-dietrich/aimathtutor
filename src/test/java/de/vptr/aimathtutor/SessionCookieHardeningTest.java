package de.vptr.aimathtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("SessionCookieHardening")
class SessionCookieHardeningTest {

    @Test
    @DisplayName("a bare session cookie gains HttpOnly and SameSite=Lax")
    void testHarden_bareSessionCookie() {
        assertEquals("JSESSIONID=abc; path=/; HttpOnly; SameSite=Lax",
                SessionCookieHardening.harden("JSESSIONID=abc; path=/"));
    }

    @Test
    @DisplayName("a cookie with another name is unchanged")
    void testHarden_otherCookie() {
        assertEquals("theme=dark; path=/", SessionCookieHardening.harden("theme=dark; path=/"));
        assertEquals("XJSESSIONID=abc", SessionCookieHardening.harden("XJSESSIONID=abc"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "JSESSIONID=abc; path=/; HttpOnly; SameSite=Lax",
            "JSESSIONID=abc; path=/; httponly; samesite=lax", "JSESSIONID=abc; path=/; HTTPONLY; SAMESITE=Lax" })
    @DisplayName("a session cookie that has both attributes, in any case, gets no duplicate")
    void testHarden_attributesPresent(final String value) {
        assertEquals(value, SessionCookieHardening.harden(value));
    }

    @Test
    @DisplayName("a session cookie with only one attribute gains the other")
    void testHarden_oneAttributePresent() {
        assertEquals("JSESSIONID=abc; HttpOnly; SameSite=Lax",
                SessionCookieHardening.harden("JSESSIONID=abc; HttpOnly"));
        assertEquals("JSESSIONID=abc; SameSite=Strict; HttpOnly",
                SessionCookieHardening.harden("JSESSIONID=abc; SameSite=Strict"));
    }
}
