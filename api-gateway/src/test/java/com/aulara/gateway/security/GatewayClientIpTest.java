package com.aulara.gateway.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SEC-001: the client IP used for rate limiting must come from a trusted source, not the fully
 * client-controlled left-most X-Forwarded-For entry (which let an attacker mint a fresh bucket per
 * request and bypass login/reset/signup throttling).
 */
class GatewayClientIpTest {

    @Test
    void ignoresForgedXffWhenNoProxyConfigured() {
        // Default posture (0 trusted proxies): XFF is untrusted; the direct socket wins. A rotating
        // forged XFF therefore always maps to the same bucket and the throttle still trips.
        assertThat(GatewayAuthFilter.clientIpFrom("1.2.3.4", "10.0.0.9", 0)).isEqualTo("10.0.0.9");
        assertThat(GatewayAuthFilter.clientIpFrom("9.9.9.9, 8.8.8.8", "10.0.0.9", 0)).isEqualTo("10.0.0.9");
        assertThat(GatewayAuthFilter.clientIpFrom("random-" + System.nanoTime(), "10.0.0.9", 0))
                .isEqualTo("10.0.0.9");
    }

    @Test
    void withOneProxyTrustsTheAppendedHopNotTheForgedPrefix() {
        // client -> LB -> gateway: the LB appends the real client at the right; a forged left prefix is ignored.
        assertThat(GatewayAuthFilter.clientIpFrom("203.0.113.7", "10.0.0.1", 1)).isEqualTo("203.0.113.7");
        assertThat(GatewayAuthFilter.clientIpFrom("FORGED, 203.0.113.7", "10.0.0.1", 1)).isEqualTo("203.0.113.7");
    }

    @Test
    void withTwoProxiesTrustsTheSecondFromRight() {
        assertThat(GatewayAuthFilter.clientIpFrom("FORGED, 203.0.113.7, 172.16.0.2", "10.0.0.1", 2))
                .isEqualTo("203.0.113.7");
    }

    @Test
    void fallsBackToSocketWhenXffShorterThanTrustedCount() {
        assertThat(GatewayAuthFilter.clientIpFrom("only-one", "10.0.0.5", 3)).isEqualTo("10.0.0.5");
        assertThat(GatewayAuthFilter.clientIpFrom(null, "10.0.0.5", 1)).isEqualTo("10.0.0.5");
        assertThat(GatewayAuthFilter.clientIpFrom("", "10.0.0.5", 1)).isEqualTo("10.0.0.5");
    }
}
