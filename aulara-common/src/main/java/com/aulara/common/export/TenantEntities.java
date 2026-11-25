package com.aulara.common.export;

import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;

import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.util.Set;
import java.util.TreeSet;

/**
 * The tenant-entity inventory (BUILD_PLAN_V3 Phase 26): scans a package for JPA {@code @Entity}
 * classes that carry an {@code organizationId} field — i.e. rows a tenant owns — and returns their
 * table names. The offboarding/export completeness guard checks each service's export (and, via the
 * zero-residue sweep, purge) covers exactly this set, so a future tenant entity cannot silently miss
 * export or purge — the omission becomes a build failure.
 *
 * <p>Annotations are matched by name (no {@code jakarta.persistence} dependency in the kernel), so
 * this stays usable from every service without dragging JPA onto the common classpath.
 */
public final class TenantEntities {

    private static final String ENTITY = "jakarta.persistence.Entity";
    private static final String TABLE = "jakarta.persistence.Table";

    private TenantEntities() {
    }

    /** @return the table names of every tenant-owned {@code @Entity} under {@code basePackage}. */
    public static Set<String> tenantTables(String basePackage) {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter((reader, factory) -> reader.getAnnotationMetadata().hasAnnotation(ENTITY));

        Set<String> tables = new TreeSet<>();
        scanner.findCandidateComponents(basePackage).forEach(definition -> {
            try {
                Class<?> entity = Class.forName(definition.getBeanClassName());
                if (hasOrganizationField(entity)) {
                    tables.add(tableName(entity));
                }
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException("scanned entity not loadable: " + definition.getBeanClassName(), e);
            }
        });
        return tables;
    }

    private static boolean hasOrganizationField(Class<?> entity) {
        for (Class<?> type = entity; type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if ("organizationId".equals(field.getName())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String tableName(Class<?> entity) {
        for (Annotation annotation : entity.getAnnotations()) {
            if (annotation.annotationType().getName().equals(TABLE)) {
                try {
                    Object name = annotation.annotationType().getMethod("name").invoke(annotation);
                    if (name instanceof String value && !value.isBlank()) {
                        return value;
                    }
                } catch (ReflectiveOperationException ignored) {
                    // fall through to the class-name default
                }
            }
        }
        return entity.getSimpleName();
    }
}
