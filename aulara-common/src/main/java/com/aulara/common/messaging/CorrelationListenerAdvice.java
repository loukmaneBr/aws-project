package com.aulara.common.messaging;

import com.aulara.common.observability.CorrelationIds;
import com.aulara.common.observability.LogFields;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;

/**
 * Restores the publisher's correlation id ({@code x-correlation-id} AMQP header) into the MDC for
 * the duration of a listener invocation, so consumer-side log lines join the originating flow.
 * Prepended to every listener container factory's advice chain (outside retry, so retries keep the
 * id) by {@code AularaMessagingAutoConfiguration}.
 */
public class CorrelationListenerAdvice implements MethodInterceptor {

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        String correlationId = extractCorrelationId(invocation.getArguments());
        if (correlationId == null) {
            return invocation.proceed();
        }
        String previous = MDC.get(LogFields.CORRELATION_ID);
        MDC.put(LogFields.CORRELATION_ID, correlationId);
        try {
            return invocation.proceed();
        } finally {
            if (previous != null) {
                MDC.put(LogFields.CORRELATION_ID, previous);
            } else {
                MDC.remove(LogFields.CORRELATION_ID);
            }
        }
    }

    private String extractCorrelationId(Object[] arguments) {
        for (Object argument : arguments) {
            if (argument instanceof Message message) {
                Object header = message.getMessageProperties().getHeader(CorrelationIds.AMQP_HEADER);
                if (header != null) {
                    return header.toString();
                }
            }
        }
        return null;
    }
}
