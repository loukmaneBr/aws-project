package com.aulara.organization.service;

import com.aulara.common.export.TenantEntities;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Completeness guard (Phase 26): every tenant-owned {@code @Entity} in organization_db — one carrying
 * an {@code organizationId} — must have its table in {@link OrgExportService#FAMILIES}. The
 * {@code organizations} row itself (keyed by id, no {@code organizationId} field) and the global
 * catalog ({@code saas_plans}, {@code plan_bands}) are intentionally not tenant-scoped, so they are
 * neither required here nor swept by purge.
 */
class OrgExportCompletenessTest {

    @Test
    void everyTenantEntityTableIsExported() {
        Set<String> familyTables = OrgExportService.FAMILIES.values().stream()
                .map(OrgExportCompletenessTest::table)
                .collect(Collectors.toSet());

        Set<String> missing = new TreeSet<>(TenantEntities.tenantTables("com.aulara.organization"));
        missing.removeAll(familyTables);

        assertThat(missing)
                .as("tenant @Entity tables missing from OrgExportService.FAMILIES — add them to export (and purge)")
                .isEmpty();
    }

    private static String table(String spec) {
        int colon = spec.indexOf(':');
        return colon >= 0 ? spec.substring(0, colon) : spec;
    }
}
