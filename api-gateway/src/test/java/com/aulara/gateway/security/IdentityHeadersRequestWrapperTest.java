package com.aulara.gateway.security;

import com.aulara.common.security.SecurityHeaders;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The wrapper must inject the derived {@code X-Org-Id} and always strip any client-supplied one. */
class IdentityHeadersRequestWrapperTest {

    @Test
    void injectsOrgIdAndOverridesClientSuppliedValue() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(SecurityHeaders.ORG_ID, "999"); // forged by the client

        IdentityHeadersRequestWrapper wrapped =
                new IdentityHeadersRequestWrapper(request, "7", "ADMIN", "5", "jti-1");

        assertThat(wrapped.getHeader(SecurityHeaders.ORG_ID)).isEqualTo("5");
        assertThat(Collections.list(wrapped.getHeaders(SecurityHeaders.ORG_ID))).containsExactly("5");
        assertThat(Collections.list(wrapped.getHeaderNames())).contains(SecurityHeaders.ORG_ID);
    }

    @Test
    void stripsClientOrgIdWhenNoneDerived() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(SecurityHeaders.ORG_ID, "999"); // forged on the open (login) path

        IdentityHeadersRequestWrapper wrapped =
                new IdentityHeadersRequestWrapper(request, null, null, null, null);

        assertThat(wrapped.getHeader(SecurityHeaders.ORG_ID)).isNull();
        assertThat(Collections.list(wrapped.getHeaders(SecurityHeaders.ORG_ID))).isEmpty();
        assertThat(Collections.list(wrapped.getHeaderNames()))
                .doesNotContain(SecurityHeaders.ORG_ID);
    }

    @Test
    void injectsCapabilitiesAndStripsClientSuppliedValue() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(SecurityHeaders.USER_CAPABILITIES, "MANAGE_USERS"); // forged by the client

        IdentityHeadersRequestWrapper wrapped = new IdentityHeadersRequestWrapper(
                request, "7", "STAFF", "5", "jti-1", "3,8", "RECORD_PAYMENT,VIEW_FINANCE");

        assertThat(wrapped.getHeader(SecurityHeaders.USER_CAPABILITIES)).isEqualTo("RECORD_PAYMENT,VIEW_FINANCE");
        assertThat(Collections.list(wrapped.getHeaders(SecurityHeaders.USER_CAPABILITIES)))
                .containsExactly("RECORD_PAYMENT,VIEW_FINANCE");
        assertThat(Collections.list(wrapped.getHeaderNames())).contains(SecurityHeaders.USER_CAPABILITIES);
    }

    @Test
    void stripsClientCapabilitiesWhenNoneDerived() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(SecurityHeaders.USER_CAPABILITIES, "MANAGE_USERS"); // forged on the open (login) path

        IdentityHeadersRequestWrapper wrapped =
                new IdentityHeadersRequestWrapper(request, null, null, null, null);

        assertThat(wrapped.getHeader(SecurityHeaders.USER_CAPABILITIES)).isNull();
        assertThat(Collections.list(wrapped.getHeaderNames())).doesNotContain(SecurityHeaders.USER_CAPABILITIES);
    }

    @Test
    void authorizationHeaderIsNeverForwarded() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer secret");

        IdentityHeadersRequestWrapper wrapped =
                new IdentityHeadersRequestWrapper(request, "7", "ADMIN", "5", "jti-1");

        assertThat(wrapped.getHeader("Authorization")).isNull();
        assertThat(Collections.list(wrapped.getHeaderNames())).doesNotContain("Authorization");
        // sanity: a normal header still passes through
        assertThat(List.of("X-User-Id", "X-User-Role", "X-Org-Id", "X-Auth-Jti"))
                .allSatisfy(h -> assertThat(wrapped.getHeader(h)).isNotNull());
    }
}
