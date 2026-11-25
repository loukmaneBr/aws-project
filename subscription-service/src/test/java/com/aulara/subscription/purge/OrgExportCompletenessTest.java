package com.aulara.subscription.purge;

import com.aulara.common.export.TenantEntities;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Completeness guard (Phase 26): every tenant-owned {@code @Entity} in this service — one carrying an
 * {@code organizationId} — must have its table in {@link OrgExportService#FAMILIES}. Add a new
 * org-scoped entity without wiring it into export, and this turns red: a missed entity becomes a build
 * failure, not a silent data-portability (and, since export and purge share the footprint, erasure) gap.
 */
class OrgExportCompletenessTest {

    @Test
    void everyTenantEntityTableIsExported() {
        Set<String> familyTables = OrgExportService.FAMILIES.values().stream()
                .map(OrgExportCompletenessTest::table)
                .collect(Collectors.toSet());

        Set<String> missing = new TreeSet<>(TenantEntities.tenantTables("com.aulara.subscription"));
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
