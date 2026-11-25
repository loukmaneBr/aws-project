package com.aulara.common.messaging;

import org.aopalliance.aop.Advice;
import org.springframework.amqp.rabbit.config.AbstractRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.config.BeanPostProcessor;

/**
 * Wires correlation propagation into AMQP without any per-service code: every
 * {@code RabbitTemplate} gets {@link CorrelationMessagePostProcessor} (publish side) and every
 * listener container factory gets {@link CorrelationListenerAdvice} prepended to its advice chain —
 * outside Boot's retry advice, so redeliveries keep the original id.
 *
 * <p>It also switches on <b>observation</b> for both (Phase 27 PR-B): with a tracer on the classpath
 * this yields publish and consume spans that propagate trace context through the broker (a flow is one
 * trace across HTTP and AMQP); with no tracer it is a cheap no-op. Enabling it centrally means no
 * service repeats the {@code observation-enabled} flags.
 */
public class AmqpCorrelationBeanPostProcessor implements BeanPostProcessor {

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof RabbitTemplate template) {
            template.addBeforePublishPostProcessors(new CorrelationMessagePostProcessor());
            template.setObservationEnabled(true);
        } else if (bean instanceof AbstractRabbitListenerContainerFactory<?> factory) {
            factory.setObservationEnabled(true);
            Advice[] existing = factory.getAdviceChain();
            if (existing == null || existing.length == 0) {
                factory.setAdviceChain(new CorrelationListenerAdvice());
            } else if (!(existing[0] instanceof CorrelationListenerAdvice)) {
                Advice[] chain = new Advice[existing.length + 1];
                chain[0] = new CorrelationListenerAdvice();
                System.arraycopy(existing, 0, chain, 1, existing.length);
                factory.setAdviceChain(chain);
            }
        }
        return bean;
    }
}
