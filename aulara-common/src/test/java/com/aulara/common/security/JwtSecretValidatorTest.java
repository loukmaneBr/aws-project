package com.aulara.common.security;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SEC-006 / M4: the startup guard refuses an unsafe HS256 secret — too short always, and the committed dev
 * default unless an explicit {@code dev}/{@code test} profile is active (fail-closed, so a deploy that
 * forgets {@code SPRING_PROFILES_ACTIVE=prod} is still refused rather than booting with the public key).
 */
class JwtSecretValidatorTest {

    private static final String STRONG = "a-strong-unique-production-secret-0123456789abcdef"; // >= 32 bytes

    private static StandardEnvironment env(String... profiles) {
        StandardEnvironment e = new StandardEnvironment();
        e.setActiveProfiles(profiles);
        return e;
    }

    @Test
    void prodWithTheCommittedDevSecretAborts() {
        assertThatThrownBy(() -> new JwtSecretValidator(JwtSecretValidator.DEV_DEFAULT, env("prod")).validate())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void noExplicitProfileWithTheDevSecretAbortsFailClosed() {
        // The key M4 case: a deploy that forgot SPRING_PROFILES_ACTIVE must NOT boot with the public dev key.
        assertThatThrownBy(() -> new JwtSecretValidator(JwtSecretValidator.DEV_DEFAULT, env()).validate())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void unknownOrStagingProfileWithTheDevSecretAborts() {
        assertThatThrownBy(() -> new JwtSecretValidator(JwtSecretValidator.DEV_DEFAULT, env("staging")).validate())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void devOrTestProfileWithTheDevSecretIsAllowed() {
        assertThatCode(() -> new JwtSecretValidator(JwtSecretValidator.DEV_DEFAULT, env("dev")).validate())
                .doesNotThrowAnyException();
        assertThatCode(() -> new JwtSecretValidator(JwtSecretValidator.DEV_DEFAULT, env("test")).validate())
                .doesNotThrowAnyException();
    }

    @Test
    void aShortSecretAbortsInAnyProfile() {
        assertThatThrownBy(() -> new JwtSecretValidator("too-short", env("test")).validate())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtSecretValidator(null, env("test")).validate())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aStrongUniqueSecretBootsRegardlessOfProfile() {
        assertThatCode(() -> new JwtSecretValidator(STRONG, env("prod")).validate())
                .doesNotThrowAnyException();
        assertThatCode(() -> new JwtSecretValidator(STRONG, env()).validate()) // no profile, but not the dev key
                .doesNotThrowAnyException();
    }
}
