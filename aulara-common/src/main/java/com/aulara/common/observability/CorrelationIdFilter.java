package com.aulara.common.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Establishes the request's correlation id before anything else runs: accepts a valid
 * {@code X-Correlation-Id} from the caller or generates one, stores it in the MDC for every log
 * line of the request, and echoes it on the response so clients can quote it. Ordered ahead of the
 * gateway's auth filter (HIGHEST+100) so even 401 responses carry the id.
 */
public class CorrelationIdFilter extends OncePerRequestFilter implements Ordered {

    public static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 10;

    @Override
    public int getOrder() {
        return ORDER;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String correlationId = CorrelationIds.sanitizeOrNew(request.getHeader(CorrelationIds.HTTP_HEADER));
        MDC.put(LogFields.CORRELATION_ID, correlationId);
        response.setHeader(CorrelationIds.HTTP_HEADER, correlationId);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(LogFields.CORRELATION_ID);
        }
    }
}
