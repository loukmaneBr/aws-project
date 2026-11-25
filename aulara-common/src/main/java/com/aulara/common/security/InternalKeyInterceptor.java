package com.aulara.common.security;

import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;

/**
 * H6 — attaches the {@link SecurityHeaders#INTERNAL_KEY} shared secret to outgoing inter-service
 * {@code RestClient} calls so a sibling service's {@link InternalAuthFilter} can prove the call came
 * from a trusted service rather than a direct network caller. Attached to every {@code RestClient.Builder}
 * by {@link com.aulara.common.security.InternalKeyRestClientPostProcessor}. A no-op when no secret is
 * configured, so with the control off nothing changes; the header is never overwritten if already set.
 */
public class InternalKeyInterceptor implements ClientHttpRequestInterceptor {

    private final String secret;
    private final boolean enabled;

    public InternalKeyInterceptor(String secret) {
        this.secret = secret;
        this.enabled = secret != null && !secret.isBlank();
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        if (enabled && !request.getHeaders().containsHeader(SecurityHeaders.INTERNAL_KEY)) {
            request.getHeaders().set(SecurityHeaders.INTERNAL_KEY, secret);
        }
        return execution.execute(request, body);
    }
}
