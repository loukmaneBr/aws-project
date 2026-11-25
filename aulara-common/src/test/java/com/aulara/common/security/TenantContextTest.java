package com.aulara.common.security;

import com.aulara.common.exception.ForbiddenException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class TenantContextTest {

    @AfterEach
    void cleanup() {
        TenantContext.clear();
    }

    @Test
    void setGetClear() {
        assertThat(TenantContext.orgIdOrNull()).isNull();
        TenantContext.set(99L);
        assertThat(TenantContext.orgIdOrNull()).isEqualTo(99L);
        assertThat(TenantContext.require()).isEqualTo(99L);
        TenantContext.clear();
        assertThat(TenantContext.orgIdOrNull()).isNull();
    }

    @Test
    void requireThrowsWhenAbsent() {
        Throwable thrown = catchThrowable(TenantContext::require);
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
    }
}
