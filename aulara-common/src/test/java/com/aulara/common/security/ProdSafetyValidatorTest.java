package com.aulara.common.security;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A7 / M4: the startup net refuses to boot with row-level security disabled unless an explicit
 * {@code dev}/{@code test} profile is active — fail-closed, so a deploy that forgot
 * {@code SPRING_PROFILES_ACTIVE=prod} with RLS off is still refused rather than silently degraded.
 */
class ProdSafetyValidatorTest {

    private static StandardEnvironment env(String... profiles) {
        StandardEnvironment e = new StandardEnvironment();
        e.setActiveProfiles(profiles);
        return e;
    }

    @Test
    void noProfileWithRlsDisabledAbortsFailClosed() {
        assertThatThrownBy(() -> new ProdSafetyValidator(false, env()).validate())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void prodWithRlsDisabledAborts() {
        assertThatThrownBy(() -> new ProdSafetyValidator(false, env("prod")).validate())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void devOrTestProfileWithRlsDisabledIsAllowed() {
        assertThatCode(() -> new ProdSafetyValidator(false, env("dev")).validate())
                .doesNotThrowAnyException();
        assertThatCode(() -> new ProdSafetyValidator(false, env("test")).validate())
                .doesNotThrowAnyException();
    }

    @Test
    void rlsEnabledBootsRegardlessOfProfile() {
        assertThatCode(() -> new ProdSafetyValidator(true, env()).validate())
                .doesNotThrowAnyException();
        assertThatCode(() -> new ProdSafetyValidator(true, env("prod")).validate())
                .doesNotThrowAnyException();
    }
}
