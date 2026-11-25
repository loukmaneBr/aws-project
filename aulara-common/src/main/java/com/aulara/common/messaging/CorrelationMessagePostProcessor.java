package com.aulara.common.messaging;

import com.aulara.common.observability.CorrelationIds;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessagePostProcessor;

/**
 * Stamps the current MDC correlation id onto every published AMQP message
 * ({@code x-correlation-id} header) so consumers can restore it. Attached to every
 * {@code RabbitTemplate} by {@code AularaMessagingAutoConfiguration}; no-op when no id is in scope
 * or the header is already present.
 */
public class CorrelationMessagePostProcessor implements MessagePostProcessor {

    @Override
    public Message postProcessMessage(Message message) {
        String correlationId = CorrelationIds.currentOrNull();
        if (correlationId != null
                && message.getMessageProperties().getHeader(CorrelationIds.AMQP_HEADER) == null) {
            message.getMessageProperties().setHeader(CorrelationIds.AMQP_HEADER, correlationId);
        }
        return message;
    }
}
