package com.aulara.organization.service;

import com.aulara.common.purge.OrgPurge;
import com.aulara.organization.domain.entity.Organization;
import com.aulara.organization.media.SchoolMediaStorage;
import com.aulara.organization.repository.OrganizationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Deletes one organization's footprint from organization_db (Phase 26 offboarding purge) — the org's
 * own children, then the infra, then the {@code organizations} row itself LAST. The global catalog
 * ({@code saas_plans}, {@code plan_bands}) is shared across tenants and is never touched. One
 * transaction.
 */
@Service
public class OrgPurgeService {

    private static final Logger log = LoggerFactory.getLogger(OrgPurgeService.class);

    private final OrgPurge purge;
    private final OrganizationRepository organizations;
    private final SchoolMediaStorage media;

    public OrgPurgeService(DataSource dataSource, OrganizationRepository organizations, SchoolMediaStorage media) {
        this.purge = new OrgPurge(dataSource);
        this.organizations = organizations;
        this.media = media;
    }

    @Transactional
    public Map<String, Integer> purgeLocal(long organizationId) {
        // The school's images live on the media volume, not in the database: erase them too (zero residue), but only
        // once the purge has committed. The slug must be read before the tenant row is deleted.
        String slug = organizations.findById(organizationId).map(Organization::getSlug).orElse(null);
        if (slug != null && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    media.deleteAll(slug);
                }
            });
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("invoices", purge.deleteBy(organizationId, "invoices", "organization_id"));
        counts.put("branches", purge.deleteBy(organizationId, "branches", "organization_id"));
        counts.put("org_active_enrollments", purge.deleteBy(organizationId, "org_active_enrollments", "organization_id"));
        counts.put("org_usage", purge.deleteBy(organizationId, "org_usage", "organization_id"));
        counts.put("saas_subscriptions", purge.deleteBy(organizationId, "saas_subscriptions", "organization_id"));
        counts.put("signup_verification_tokens", purge.deleteBy(organizationId, "signup_verification_tokens", "organization_id"));
        counts.put("organization_slug_history", purge.deleteBy(organizationId, "organization_slug_history", "organization_id"));
        counts.put("processed_events", purge.deleteBy(organizationId, "processed_events", "organization_id"));
        counts.put("outbox_events", purge.deleteBy(organizationId, "outbox_events", "organization_id"));
        counts.put("audit_log", purge.deleteBy(organizationId, "audit_log", "organization_id"));
        counts.put("organizations", purge.deleteBy(organizationId, "organizations", "id")); // the tenant row, last
        log.info("PURGE org {} organization_db: {}", organizationId, counts);
        return counts;
    }
}
