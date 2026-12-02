package de.vptr.aimathtutor.service.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.SimpleFormatter;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.util.ClientIpUtil;
import de.vptr.aimathtutor.util.TestLogCapture;

// The subject of this test is IP address literals
@SuppressWarnings("PMD.AvoidUsingHardCodedIP")
@DisplayName("ForwarderWarnings")
class ForwarderWarningsTest {

    private static final List<String> FORWARDED = List.of("203.0.113.9");

    // Each test builds its own instance, so no state is shared and the random peers only keep the messages apart
    private static final Set<InetAddress> TRUSTED = Set.of(ClientIpUtil.parseLiteral("127.0.0.1"));

    private static String randomPeer() {
        final var random = ThreadLocalRandom.current();
        return "10." + random.nextInt(256) + "." + random.nextInt(256) + "." + random.nextInt(1, 255);
    }

    private static ForwarderWarnings warnerAt(final LoginAttemptServiceTest.MutableClock clock) {
        final var warner = new ForwarderWarnings(TRUSTED);
        warner.clock = clock;
        return warner;
    }

    private static List<LogRecord> warnings(final Runnable action) {
        return TestLogCapture.capture(ForwarderWarnings.class, action).stream()
                .filter(r -> r.getLevel().equals(Level.WARNING)).toList();
    }

    @Test
    @DisplayName("an untrusted peer that sends X-Forwarded-For is reported once, by address")
    void testWarnIfUntrusted_warnsOncePerPeer() {
        final var warner = new ForwarderWarnings(TRUSTED);
        final var peer = randomPeer();
        final var first = warnings(() -> warner.warnIfUntrusted(peer, FORWARDED));
        assertEquals(1, first.size());
        final var message = new SimpleFormatter().formatMessage(first.getFirst());
        assertTrue(message.contains("from " + peer + " carried"), message);
        assertTrue(message.contains("app.security.trusted-proxy-ips"), message);
        assertTrue(warnings(() -> warner.warnIfUntrusted(peer, FORWARDED)).isEmpty());
    }

    @Test
    @DisplayName("a trusted peer, a request without the header and an unparseable peer are not reported")
    void testWarnIfUntrusted_noWarning() {
        final var warner = new ForwarderWarnings(TRUSTED);
        assertTrue(warnings(() -> {
            warner.warnIfUntrusted("127.0.0.1", FORWARDED);
            warner.warnIfUntrusted(randomPeer(), List.of());
            warner.warnIfUntrusted("not-an-address", FORWARDED);
            warner.warnIfUntrusted(null, FORWARDED);
        }).isEmpty());
    }

    @Test
    @DisplayName("at most 16 distinct untrusted peers are reported")
    void testWarnIfUntrusted_cap() {
        final var warner = new ForwarderWarnings(TRUSTED);
        final var peers = new HashSet<String>();
        while (peers.size() < 17) {
            peers.add(randomPeer());
        }
        final var ordered = List.copyOf(peers);
        final var reported = warnings(() -> ordered.subList(0, 16).forEach(p -> warner.warnIfUntrusted(p, FORWARDED)));
        assertEquals(16, reported.size());
        assertTrue(warnings(() -> warner.warnIfUntrusted(ordered.get(16), FORWARDED)).isEmpty());
    }

    @Test
    @DisplayName("an hour later the same peer is reported again and the cap starts over")
    void testWarnIfUntrusted_windowStartsOver() {
        final var clock = new LoginAttemptServiceTest.MutableClock();
        final var warner = warnerAt(clock);
        final var peers = new HashSet<String>();
        while (peers.size() < 17) {
            peers.add(randomPeer());
        }
        final var ordered = List.copyOf(peers);
        assertEquals(16,
                warnings(() -> ordered.subList(0, 16).forEach(p -> warner.warnIfUntrusted(p, FORWARDED))).size());
        clock.advance(Duration.ofMinutes(59));
        assertTrue(warnings(() -> warner.warnIfUntrusted(ordered.get(16), FORWARDED)).isEmpty());
        clock.advance(Duration.ofMinutes(1));
        assertEquals(1, warnings(() -> warner.warnIfUntrusted(ordered.get(16), FORWARDED)).size());
        assertEquals(1, warnings(() -> warner.warnIfUntrusted(ordered.getFirst(), FORWARDED)).size());
    }

    @Test
    @DisplayName("IPv6 peers in one /64 are reported once, by the first address")
    void testWarnIfUntrusted_ipv6PrefixReportedOnce() {
        final var warner = warnerAt(new LoginAttemptServiceTest.MutableClock());
        final var first = warnings(() -> warner.warnIfUntrusted("2001:db8:1:2::1", FORWARDED));
        assertEquals(1, first.size());
        assertTrue(new SimpleFormatter().formatMessage(first.getFirst()).contains("from 2001:db8:1:2:0:0:0:1 carried"));
        assertTrue(warnings(() -> warner.warnIfUntrusted("2001:db8:1:2::ffff", FORWARDED)).isEmpty());
        assertEquals(1, warnings(() -> warner.warnIfUntrusted("2001:db8:1:3::1", FORWARDED)).size());
    }
}
