package com.aulara.common.messaging;

import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * M12 (stage 1 — tolerant reader): the shared RabbitMQ JSON converter for domain events. Every
 * messaging service builds its {@code MessageConverter} from this one factory so the evolution policy
 * is defined once:
 * <ul>
 *   <li><b>Unknown properties are ignored</b> ({@code FAIL_ON_UNKNOWN_PROPERTIES} disabled explicitly),
 *       so a producer can add a field to a shared event record and older consumers keep deserializing it
 *       — removing the additive-change lockstep. Spring's default converter is lenient today too, but
 *       setting it here makes the guarantee explicit and independent of the framework default (a plain
 *       {@code JsonMapper.builder().build()} <em>does</em> fail on unknown fields).</li>
 *   <li>Deserialization is restricted to the {@code com.aulara.common.event} package (the trusted-type
 *       allow-list), unchanged from the per-service converters it replaces.</li>
 * </ul>
 * java.time support is auto-registered by Jackson 3. Shared payload records still mean a <em>renamed or
 * retyped</em> field is a breaking change — that is the subject of the later M12 stages (logical event
 * types instead of the FQCN {@code __TypeId__}, and reconsidering shared vs per-consumer payloads).
 */
public final class EventMessageConverter {

    private EventMessageConverter() {
    }

    /**
     * @param extraTrustedPackages additional packages to trust beyond {@code com.aulara.common.event}
     *                             (e.g. a service's own local event types)
     * @return a tolerant-reader {@link JacksonJsonMessageConverter} scoped to the trusted packages
     */
    public static JacksonJsonMessageConverter tolerant(String... extraTrustedPackages) {
        JsonMapper mapper = JsonMapper.builder()
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        String[] trusted = new String[extraTrustedPackages.length + 1];
        trusted[0] = "com.aulara.common.event";
        System.arraycopy(extraTrustedPackages, 0, trusted, 1, extraTrustedPackages.length);
        return new JacksonJsonMessageConverter(mapper, trusted);
    }
}
