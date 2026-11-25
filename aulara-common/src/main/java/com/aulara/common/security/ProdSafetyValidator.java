package com.aulara.common.security;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;

/**
 * Startup safety net for production (A7), complementing {@link JwtSecretValidator}. It refuses to boot with
 * row-level security turned off: RLS is the second tenant-isolation lock, so disabling it in production
 * would silently expose cross-tenant data — a fail-fast is far safer than a silent degrade. M4: the check
 * is <b>fail-closed</b> (see {@link SafetyProfiles}) — it relaxes only under an explicit {@code dev}/
 * {@code test} profile, so a deployment that forgets {@code SPRING_PROFILES_ACTIVE=prod} is still guarded
 * rather than silently booting with the isolation lock off. Services that never consume the shared config
 * read the safe default ({@code enabled}) and this is a no-op there too.
 */
public class ProdSafetyValidator {

    private static final Logger log = LoggerFactory.getLogger(ProdSafetyValidator.class);

    private final boolean rlsEnabled;
    private final Environment environment;

    public ProdSafetyValidator(boolean rlsEnabled, Environment environment) {
        this.rlsEnabled = rlsEnabled;
        this.environment = environment;
    }

    @PostConstruct
    void validate() {
        if (SafetyProfiles.isRelaxed(environment)) {
            return;
        }
        if (!rlsEnabled) {
            throw new IllegalStateException("Refusing to start with row-level security disabled "
                    + "(aulara.rls.enabled=false) outside an explicit dev/test profile: RLS is the "
                    + "tenant-isolation lock and must stay on in production. Remove the override (or set "
                    + "RLS_ENABLED=true), and set SPRING_PROFILES_ACTIVE=prod in deployed environments.");
        }
        log.info("safety check passed: row-level security is enabled");
    }
}
