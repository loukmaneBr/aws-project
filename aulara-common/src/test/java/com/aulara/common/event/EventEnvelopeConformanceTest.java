package com.aulara.common.event;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.lang.reflect.RecordComponent;
import java.net.URL;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Structural conformance for the event contract (BUILD_PLAN_V3 Phase 10, the tenant-isolation gate).
 * ArchUnit-style, but reflective against loaded classes rather than bytecode: on Java 25 the compiled
 * class-file version outruns the ASM shipped by the static-analysis libraries, whereas the running JVM
 * reads its own classes natively.
 *
 * <p>The rule it enforces is the tenancy propagation invariant: <b>every</b> {@link DomainEvent} is an
 * immutable record whose leading five components are the envelope — {@code eventId, occurredAt,
 * organizationId, correlationId, eventVersion} — so no event can cross a service boundary without
 * carrying its owning tenant. A new event that forgets the envelope (and therefore the organization)
 * fails this test at build time, before it can silently break isolation downstream.
 */
class EventEnvelopeConformanceTest {

    /** The envelope contract: the first five record components, by name and (boxed) type, in order. */
    private static final List<Map.Entry<String, Class<?>>> ENVELOPE = List.of(
            Map.entry("eventId", UUID.class),
            Map.entry("occurredAt", Instant.class),
            Map.entry("organizationId", Long.class),
            Map.entry("correlationId", String.class),
            Map.entry("eventVersion", Integer.class));

    @Test
    @Tag("tenant-isolation")
    void everyDomainEventIsARecordCarryingTheOrgBearingEnvelope() throws Exception {
        List<Class<?>> events = discoverDomainEvents();

        // Guard against a vacuous pass: if the scan finds nothing, the rule proves nothing.
        assertThat(events)
                .as("DomainEvent implementations discovered on the classpath")
                .hasSizeGreaterThanOrEqualTo(10);

        assertThat(events).allSatisfy(event -> {
            assertThat(event.isRecord())
                    .as("%s must be an (immutable) record", event.getSimpleName())
                    .isTrue();

            RecordComponent[] components = event.getRecordComponents();
            assertThat(components.length)
                    .as("%s must declare the 5-field envelope before its payload", event.getSimpleName())
                    .isGreaterThanOrEqualTo(ENVELOPE.size());

            for (int i = 0; i < ENVELOPE.size(); i++) {
                Map.Entry<String, Class<?>> expected = ENVELOPE.get(i);
                RecordComponent actual = components[i];
                assertThat(actual.getName())
                        .as("%s envelope component #%d name", event.getSimpleName(), i)
                        .isEqualTo(expected.getKey());
                assertThat(actual.getType())
                        .as("%s.%s type (reference type so a missing field maps to null, never a "
                                + "primitive-default that would forge tenant #0)", event.getSimpleName(),
                                expected.getKey())
                        .isEqualTo(expected.getValue());
            }
        });
    }

    /**
     * Enumerates every {@link DomainEvent} implementation in this package from the compiled output.
     * Scans <em>all</em> classpath roots for the package (both {@code classes} and {@code test-classes}),
     * since the classloader would otherwise resolve only the first — which need not be the one holding
     * the production event records.
     */
    private List<Class<?>> discoverDomainEvents() throws Exception {
        String pkg = getClass().getPackageName();
        Enumeration<URL> roots = getClass().getClassLoader().getResources(pkg.replace('.', '/'));
        Set<Class<?>> events = new LinkedHashSet<>();
        while (roots.hasMoreElements()) {
            URL root = roots.nextElement();
            if (!"file".equals(root.getProtocol())) {
                continue; // only directory-based roots are scanned; the build never jars these under test
            }
            File[] files = Path.of(root.toURI()).toFile()
                    .listFiles((d, name) -> name.endsWith(".class") && !name.contains("$"));
            if (files == null) {
                continue;
            }
            for (File file : files) {
                String className = pkg + '.' + file.getName().substring(0, file.getName().length() - ".class".length());
                Class<?> candidate = Class.forName(className);
                if (DomainEvent.class.isAssignableFrom(candidate) && !candidate.isInterface()) {
                    events.add(candidate);
                }
            }
        }
        return new ArrayList<>(events);
    }
}
