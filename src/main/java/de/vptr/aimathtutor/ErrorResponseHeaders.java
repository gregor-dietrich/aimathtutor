package de.vptr.aimathtutor;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import io.quarkus.vertx.http.runtime.filters.Filters;
import io.vertx.core.MultiMap;

/**
 * Puts the headers a response had before the application ran, the {@code quarkus.http.header} security headers among
 * them, back on a response that lost them on the way.
 *
 * <p>
 * Quarkus sets the configured headers before this filter runs. A 500 that the servlet container sends for an uncaught
 * exception went out without them, while one sent through {@code sendError} kept them ({@code SecurityHeadersTest}).
 * This filter therefore notes the headers present when it runs and, just before the response head is sent, sets again
 * each one that is no longer there. A header the response still has keeps its value; one the application removed on
 * purpose would come back, which nothing in this application does.
 */
@ApplicationScoped
public class ErrorResponseHeaders {

    /**
     * Registers the filter. Priority 100 is enough: the configured headers are set before every filter, and the
     * headers-end handler runs when the response head is written.
     *
     * @param filters
     *            the HTTP filter registry
     */
    void register(@Observes final Filters filters) {
        filters.register(rc -> {
            final var early = MultiMap.caseInsensitiveMultiMap().addAll(rc.response().headers());
            if (!early.isEmpty()) {
                rc.addHeadersEndHandler(ignored -> restoreMissing(rc.response().headers(), early));
            }
            rc.next();
        }, 100);
    }

    /**
     * Sets each header of {@code early} that {@code headers} no longer has, with all of its values.
     *
     * @param headers
     *            the response headers about to be sent
     * @param early
     *            the headers the response had before the application ran
     */
    static void restoreMissing(final MultiMap headers, final MultiMap early) {
        early.names().stream().filter(name -> !headers.contains(name))
                .forEach(name -> headers.set(name, early.getAll(name)));
    }
}
