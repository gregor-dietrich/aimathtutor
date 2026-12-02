package de.vptr.aimathtutor.service.security;

import java.net.InetAddress;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import jakarta.annotation.Nullable;

import org.jboss.logging.Logger;

import de.vptr.aimathtutor.util.ClientIpUtil;
import de.vptr.aimathtutor.util.LogUtil;

/**
 * Warns when a sign-in carries {@code X-Forwarded-For} from a peer that is not a trusted proxy. The header is then
 * ignored, so every sign-in through that peer shares one lockout, which an operator who forgot to list the reverse
 * proxy would otherwise not notice. Each peer is reported once, and at most {@value #MAX_REPORTED} peers over the
 * lifetime of the instance, so that outside senders cannot flood the log.
 */
final class ForwarderWarnings {

    private static final Logger LOG = Logger.getLogger(ForwarderWarnings.class);

    private static final int MAX_REPORTED = 16;

    private final Set<InetAddress> trusted;

    /** The peers already reported; guarded by itself, so that the cap holds under concurrent sign-ins. */
    private final Set<String> reported = new HashSet<>();

    ForwarderWarnings(final Set<InetAddress> trusted) {
        this.trusted = trusted;
    }

    /**
     * Logs a warning for an untrusted peer that sent {@code X-Forwarded-For}, unless the peer was reported before or
     * the cap is reached. Does nothing for a peer that is not an IP address.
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
        final boolean report;
        synchronized (this.reported) {
            report = this.reported.size() < MAX_REPORTED && this.reported.add(address);
        }
        if (report) {
            LOG.warnf("A sign-in from %s carried X-Forwarded-For, but %s is not in app.security.trusted-proxy-ips, so "
                    + "every sign-in through it shares one lockout. If it is your reverse proxy, add its address to "
                    + "app.security.trusted-proxy-ips; otherwise ignore this.", LogUtil.safe(address),
                    LogUtil.safe(address));
        }
    }
}
