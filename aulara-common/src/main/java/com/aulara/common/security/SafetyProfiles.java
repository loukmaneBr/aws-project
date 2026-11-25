package com.aulara.common.security;

import org.springframework.core.env.Environment;

import java.util.Arrays;
import java.util.Set;

/**
 * M4: the shared fail-closed profile gate for the startup safety validators ({@link JwtSecretValidator},
 * {@link ProdSafetyValidator}). The relaxed, developer-friendly checks apply <b>only</b> when a {@code dev}
 * or {@code test} profile is <b>explicitly</b> active. Every other case — {@code prod}, {@code staging}, an
 * unknown profile, or <b>none at all</b> (a deployment that forgot {@code SPRING_PROFILES_ACTIVE=prod}) —
 * is treated as production and the guards enforce. This closes the gap where the safety nets only fired
 * under {@code prod} and so stayed silent in the one misconfiguration that needed them.
 */
public final class SafetyProfiles {

    private static final Set<String> RELAXED = Set.of("dev", "test");

    private SafetyProfiles() {
    }

    /** @return {@code true} only when a {@code dev}/{@code test} profile is explicitly active. */
    public static boolean isRelaxed(Environment environment) {
        return Arrays.stream(environment.getActiveProfiles()).anyMatch(RELAXED::contains);
    }
}
