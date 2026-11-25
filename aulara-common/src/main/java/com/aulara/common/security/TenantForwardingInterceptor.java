package com.aulara.common.security;

import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;

/**
 * Copies the current tenant ({@code X-Org-Id}, from {@link TenantContext}) onto an outbound service-to-service call.
 *
 * <p>Service-to-service calls do not go through the gateway, so they carry no identity headers of their own. Every
 * service resolves its tenant through a {@code TenantResolver} that falls back to the default organization (#1) when
 * no {@code X-Org-Id} arrives — so a client that does NOT forward the tenant silently reads (and, for
 * {@code getUser}, fails to find anything in) organization #1 instead of the caller's own school. That is exactly the
 * bug this fixes: creating a course in any school other than #1 answered "Teacher not found", because course-service
 * looked the teacher up in the wrong organization.
 *
 * <p>Install it on every {@code RestClient} that calls another Aulara service. Outside any tenant context (a
 * platform-level job) nothing is added, exactly as before.
 */
public final class TenantForwardingInterceptor implements ClientHttpRequestInterceptor {

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        Long orgId = TenantContext.orgIdOrNull();
        if (orgId != null) {
            request.getHeaders().set(SecurityHeaders.ORG_ID, orgId.toString());
        }
        return execution.execute(request, body);
    }
}
