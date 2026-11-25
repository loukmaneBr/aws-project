package com.aulara.common.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

/** A service-to-service call must carry the caller's tenant, or the callee falls back to organization #1. */
class TenantForwardingInterceptorTest {

    private final TenantForwardingInterceptor interceptor = new TenantForwardingInterceptor();

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    private MockClientHttpRequest send() throws Exception {
        MockClientHttpRequest request = new MockClientHttpRequest(HttpMethod.GET, URI.create("http://user-service/api/users/5"));
        ClientHttpResponse response = interceptor.intercept(request, new byte[0], (req, body) -> new MockClientHttpResponse(new byte[0], 200));
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return request;
    }

    @Test
    void theCurrentTenantIsForwardedAsXOrgId() throws Exception {
        TenantContext.set(42L);
        assertThat(send().getHeaders().getFirst(SecurityHeaders.ORG_ID)).isEqualTo("42");
    }

    @Test
    void aLaterCallInAnotherTenantForwardsThatTenantNotTheEarlierOne() throws Exception {
        TenantContext.set(7L);
        assertThat(send().getHeaders().getFirst(SecurityHeaders.ORG_ID)).isEqualTo("7");
        TenantContext.set(8L);
        assertThat(send().getHeaders().getFirst(SecurityHeaders.ORG_ID)).isEqualTo("8");
    }

    @Test
    void withNoTenantContextNoHeaderIsAdded() throws Exception {
        assertThat(send().getHeaders().containsHeader(SecurityHeaders.ORG_ID)).isFalse();
    }
}
