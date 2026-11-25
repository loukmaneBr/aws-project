package com.aulara.common.autoconfigure;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Low-precedence observability defaults (Phase 27 PR-B) applied to every service with the kernel on its
 * classpath — including under test. Spans are always created and propagated (so a flow is one trace
 * across HTTP and AMQP, and trace ids appear in logs), but OTLP <b>export</b> is off by default, so a
 * dev run and the CI test suite never try to POST telemetry to a collector that isn't running. The OTel
 * starter also brings an OTLP <em>metrics</em> registry — kept off here too (metrics are Phase 27 PR-C;
 * turning them on is a deliberate, later choice). Production enables export with a real endpoint
 * (config-repo, {@code prod} profile). Added last, so anything a service sets explicitly still wins.
 */
public class AularaObservabilityDefaults implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("management.otlp.tracing.export.enabled", false);
        defaults.put("management.otlp.metrics.export.enabled", false);
        defaults.put("management.tracing.sampling.probability", 1.0);
        environment.getPropertySources().addLast(new MapPropertySource("aularaObservabilityDefaults", defaults));
    }
}
