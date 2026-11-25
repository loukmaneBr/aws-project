package com.aulara.user.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * HS256 signing secret (shared with api-gateway) and token lifetime. {@code activeKid} is stamped into
 * the JWT header ({@code kid}) so the gateway can pick the right key during a signing-key rotation.
 */
@ConfigurationProperties(prefix = "aulara.security.jwt")
public record JwtProperties(String secret, int expiryHours, @DefaultValue("v1") String activeKid) {
}
