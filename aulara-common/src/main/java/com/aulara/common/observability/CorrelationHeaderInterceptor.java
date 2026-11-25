package com.aulara.common.observability;

import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;

/**
 * Forwards the current MDC correlation id on outgoing {@code RestClient} calls so a flow keeps one
 * id across service hops. Attached to every {@code RestClient.Builder} bean by
 * {@code AularaCommonAutoConfiguration}; does nothing when no id is in scope or one is already set.
 */
public class CorrelationHeaderInterceptor implements ClientHttpRequestInterceptor {

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        String correlationId = CorrelationIds.currentOrNull();
        if (correlationId != null && !request.getHeaders().containsHeader(CorrelationIds.HTTP_HEADER)) {
            request.getHeaders().set(CorrelationIds.HTTP_HEADER, correlationId);
        }
        return execution.execute(request, body);
    }
}
