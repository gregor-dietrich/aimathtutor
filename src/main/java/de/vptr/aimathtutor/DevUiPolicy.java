package de.vptr.aimathtutor;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import io.quarkus.arc.profile.IfBuildProfile;
import io.quarkus.vertx.http.runtime.filters.Filters;

/**
 * Gives Quarkus's Dev UI a policy of its own, in the dev profile only: its inline scripts have no nonce, so it stays
 * blank under the application's policy.
 *
 * <p>
 * A {@code quarkus.http.filter} header in the configuration does not do this: Quarkus then sends it beside the
 * application's policy, browsers enforce both, and the page stays blank (measured).
 */
@ApplicationScoped
@IfBuildProfile("dev")
public class DevUiPolicy {

    private static final String PATH = "/q/dev-ui";
    private static final String POLICY = "default-src 'self' 'unsafe-inline' 'unsafe-eval' data:; object-src 'none'; "
            + "base-uri 'self'; frame-ancestors 'none';";

    /**
     * Registers the filter, which runs after the configured headers are set.
     *
     * @param filters
     *            the HTTP filter registry
     */
    void register(@Observes final Filters filters) {
        filters.register(rc -> {
            final var path = rc.normalizedPath();
            if (PATH.equals(path) || path.startsWith(PATH + "/")) {
                rc.response().headers().set("Content-Security-Policy", POLICY);
            }
            rc.next();
        }, 100);
    }
}
