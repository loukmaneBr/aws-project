package com.aulara.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * HS256 signing keys shared with the issuers (user-service, organization-service). Bound from
 * {@code aulara.security.jwt}.
 *
 * <p>Key rotation (Phase 29, PR-C) is dual-accept: {@code secret}/{@code activeKid} is the current key;
 * during a rotation window {@code previousSecret}/{@code previousKid} is the retiring key that the
 * gateway keeps accepting until every token it signed has expired. A token's {@code kid} header selects
 * which key verifies it. Leave {@code previous-*} blank outside a rotation.
 */
@ConfigurationProperties(prefix = "aulara.security.jwt")
public record JwtProperties(String secret,
                            @DefaultValue("v1") String activeKid,
                            @DefaultValue("") String previousSecret,
                            @DefaultValue("") String previousKid) {
}
