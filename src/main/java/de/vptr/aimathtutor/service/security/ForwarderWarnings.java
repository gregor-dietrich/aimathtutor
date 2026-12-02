package de.vptr.aimathtutor.service.security;

import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import jakarta.annotation.Nullable;

import org.jboss.logging.Logger;

import de.vptr.aimathtutor.util.ClientIpUtil;
import de.vptr.aimathtutor.util.LogUtil;

/**
 * Warns when a sign-in carries {@code X-Forwarded-For} from a peer that is not a trusted proxy. The header is then
 * ignored, so every sign-in through that peer shares one lockout, which an operator who forgot to list the reverse
 * proxy would otherwise not notice. Each peer, an IPv6 peer by its /64 as the sign-in throttle keys it, is reported at
 * most once per hour-long window, and at most {@value #MAX_REPORTED} peers per window, so that outside senders cannot
 * flood the log. Since every window starts over, a misconfigured proxy is reported again after others used up a window,
 * unless senders that reach the application directly fill each window first.
 * <p>
 * The warning goes to every untrusted peer, not only to private addresses: a proxy can have a public address (a CDN,
 * for one), and on a local network the clients are private as well.
 */
final class ForwarderWarnings {

    private static final Logger LOG = Logger.getLogger(ForwarderWarnings.class);

    private static final int MAX_REPORTED = 16;

    private static final Duration WINDOW = Duration.ofHours(1);

    /** Time source; replaced in tests to cross the window without waiting. */
    Clock clock = Clock.systemUTC();

    private final Set<InetAddress> trusted;

    /** The peers reported in the current window; guarded by itself, with {@link #windowStart}. */
    private final Set<String> reported = new HashSet<>();

    private Instant windowStart = Instant.MIN;

    ForwarderWarnings(final Set<InetAddress> trusted) {
        this.trusted = trusted;
    }

    /**
     * Logs a warning for an untrusted peer that sent {@code X-Forwarded-For}, unless the peer was reported in the
     * current window or the window's cap is reached. Does nothing for a peer that is not an IP address.
     *
     * @param remoteAddr
     *            the direct peer's address
     * @param forwardedFor
     *            the values of the {@code X-Forwarded-For} header lines
     */
    void warnIfUntrusted(@Nullable final String remoteAddr, final List<String> forwardedFor) {
        final var peer = ClientIpUtil.parseLiteral(remoteAddr);
        if (forwardedFor.isEmpty() || peer == null || this.trusted.contains(peer)) {
            return;
        }
        final var address = peer.getHostAddress();
        final var key = Objects.requireNonNull(ClientIpUtil.loginClientKey(address));
        final var now = this.clock.instant();
        final boolean report;
        synchronized (this.reported) {
            if (!now.isBefore(this.windowStart.plus(WINDOW))) {
                this.reported.clear();
                this.windowStart = now;
            }
            report = this.reported.size() < MAX_REPORTED && this.reported.add(key);
        }
        if (report) {
            LOG.warnf("A sign-in carried X-Forwarded-For from %s, which is not in app.security.trusted-proxy-ips, so "
                    + "the header is ignored and every sign-in through that address shares one lockout. If it is the "
                    + "reverse proxy in front of this application, add it to app.security.trusted-proxy-ips. List no "
                    + "other address: a listed address can name any client in the header, and its sign-ins then count "
                    + "against that client.", LogUtil.safe(address));
        }
    }
}
