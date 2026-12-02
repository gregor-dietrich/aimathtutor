package de.vptr.aimathtutor;

import java.util.regex.Pattern;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import io.quarkus.vertx.http.runtime.filters.Filters;
import io.vertx.core.MultiMap;

/**
 * Gives the servlet container's session cookie {@code HttpOnly}, {@code SameSite=Lax} and, over HTTPS, {@code Secure}.
 *
 * <p>
 * {@code quarkus.http.same-site-cookie} only reaches the cookies in the Vert.x response's cookie jar. The servlet
 * bridge writes the session cookie as a raw {@code Set-Cookie} header, so that setting never applies to it. The
 * container's own session cookie configuration sets {@code HttpOnly} and {@code Secure} only when configured and cannot
 * set {@code SameSite} at all. This filter therefore sets all three on the header just before the response head is
 * sent, so they live in one place.
 *
 * <p>
 * A request counts as HTTPS when the connection itself is TLS or the first element of its {@code X-Forwarded-Proto}
 * header is {@code https}, or {@code wss}, which a proxy may send for a WebSocket upgrade. Only the first element
 * counts because it names the protocol the client used: a client on plain HTTP behind a proxy that appends to the
 * header must not get a cookie its browser would refuse.
 * <p>
 * The header is honoured from any sender, not only from {@code app.security.trusted-proxy-ips}, and that is deliberate.
 * A page on another site cannot add it to a victim's request, since it is not a CORS-safelisted header and the
 * application allows no cross-origin requests; a script in the application's own page can, but could already act as the
 * user; anyone else forges only their own request, and a forged {@code https} over plain HTTP only makes their own
 * browser refuse the cookie. A browser's own requests to a plain-HTTP deployment, dev mode included, therefore never
 * get {@code Secure}, and a TLS-terminating proxy that sends the header (Nginx Proxy Manager and Traefik do) gets it
 * whether or not it is listed in {@code app.security.trusted-proxy-ips}.
 */
@ApplicationScoped
public class SessionCookieHardening {

    private static final String SET_COOKIE = "Set-Cookie";
    private static final String SESSION_COOKIE = "JSESSIONID";
    private static final Pattern HTTP_ONLY = Pattern.compile("(?i);\\s*HttpOnly\\s*(;|=|$)");
    private static final Pattern SAME_SITE = Pattern.compile("(?i);\\s*SameSite\\s*=");
    // https or wss as the header's first element, ASCII case-insensitively, without a locale-dependent case mapping
    private static final Pattern HTTPS_FIRST = Pattern.compile("\\s*(https|wss)\\s*(,.*)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern SECURE = Pattern.compile("(?i);\\s*Secure\\s*(;|$)");

    /**
     * Registers the filter. Priority 100 is enough: the headers-end handler runs when the response head is written,
     * after every handler, servlet included, has set its headers.
     *
     * @param filters
     *            the HTTP filter registry
     */
    void register(@Observes final Filters filters) {
        filters.register(rc -> {
            rc.addHeadersEndHandler(ignored -> hardenSetCookies(rc.response().headers(),
                    overTls(rc.request().isSSL(), rc.request().getHeader("X-Forwarded-Proto"))));
            rc.next();
        }, 100);
    }

    /**
     * Tells whether the client reached the application over HTTPS.
     *
     * @param ssl
     *            whether the connection to the application is itself TLS
     * @param forwardedProto
     *            the {@code X-Forwarded-Proto} header value, or {@code null}
     * @return {@code ssl}, or else whether the first element of the header is {@code https} or {@code wss}, in any case
     */
    static boolean overTls(final boolean ssl, @Nullable final String forwardedProto) {
        return ssl || (forwardedProto != null && HTTPS_FIRST.matcher(forwardedProto).matches());
    }

    /**
     * Hardens every session cookie among a response's {@code Set-Cookie} headers, keeping the order of all cookies. The
     * headers are written back only when a value changed.
     *
     * @param headers
     *            the response headers
     * @param secure
     *            whether the response goes over HTTPS
     */
    static void hardenSetCookies(final MultiMap headers, final boolean secure) {
        final var values = headers.getAll(SET_COOKIE);
        final var rewritten = values.stream().map(v -> harden(v, secure)).toList();
        if (!rewritten.equals(values)) {
            headers.set(SET_COOKIE, rewritten);
        }
    }

    /**
     * Adds the missing {@code HttpOnly}, {@code SameSite=Lax} and, when {@code secure}, {@code Secure} attributes to a
     * session cookie's {@code Set-Cookie} value; any other cookie is returned as is.
     *
     * @param setCookie
     *            one {@code Set-Cookie} header value
     * @param secure
     *            whether the response goes over HTTPS
     * @return the value to send
     */
    static String harden(final String setCookie, final boolean secure) {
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
        if (secure && !SECURE.matcher(setCookie).find()) {
            sb.append("; Secure");
        }
        return sb.toString();
    }
}
