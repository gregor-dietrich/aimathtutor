package de.vptr.aimathtutor;

import java.util.ArrayList;
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import io.quarkus.vertx.http.runtime.filters.Filters;

/**
 * Gives the servlet container's session cookie {@code SameSite=Lax} and {@code HttpOnly}.
 *
 * <p>
 * {@code quarkus.http.same-site-cookie} only reaches the cookies in the Vert.x response's cookie jar. The servlet
 * bridge writes the session cookie as a raw {@code Set-Cookie} header, so that setting never applies to it, and the
 * container's own session cookie configuration sets neither attribute. This filter therefore rewrites the header just
 * before the response head is sent.
 */
@ApplicationScoped
public class SessionCookieHardening {

    private static final String SET_COOKIE = "Set-Cookie";
    private static final String SESSION_COOKIE = "JSESSIONID";
    private static final Pattern HTTP_ONLY = Pattern.compile("(?i);\\s*HttpOnly\\s*(;|=|$)");
    private static final Pattern SAME_SITE = Pattern.compile("(?i);\\s*SameSite\\s*=");

    /**
     * Registers the filter. Priority 100 (the default) is enough: the headers-end handler runs when the response head
     * is written, after every handler, servlet included, has set its headers.
     *
     * @param filters
     *            the HTTP filter registry
     */
    void register(@Observes final Filters filters) {
        filters.register(rc -> {
            rc.addHeadersEndHandler(ignored -> {
                final var headers = rc.response().headers();
                final var values = headers.getAll(SET_COOKIE);
                final var rewritten = new ArrayList<String>(values.size());
                var changed = false;
                for (final var value : values) {
                    final var hardened = harden(value);
                    changed |= !hardened.equals(value);
                    rewritten.add(hardened);
                }
                if (changed) {
                    headers.set(SET_COOKIE, rewritten);
                }
            });
            rc.next();
        }, 100);
    }

    /**
     * Adds the missing {@code HttpOnly} and {@code SameSite=Lax} attributes to a session cookie's {@code Set-Cookie}
     * value; any other cookie is returned as is.
     *
     * @param setCookie
     *            one {@code Set-Cookie} header value
     * @return the value to send
     */
    static String harden(final String setCookie) {
        if (!setCookie.startsWith(SESSION_COOKIE + "=")) {
            return setCookie;
        }
        final var sb = new StringBuilder(setCookie);
        if (!HTTP_ONLY.matcher(setCookie).find()) {
            sb.append("; HttpOnly");
        }
        if (!SAME_SITE.matcher(setCookie).find()) {
            sb.append("; SameSite=Lax");
        }
        return sb.toString();
    }
}
