package com.aulara.organization.service;

import com.aulara.common.event.BranchCreatedEvent;
import com.aulara.common.event.OrganizationCreatedEvent;
import com.aulara.organization.domain.entity.Branch;
import com.aulara.organization.messaging.RegistryEventPublisher;
import com.aulara.organization.repository.BranchRepository;
import com.aulara.organization.repository.OrganizationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Registry bootstrap for the SQL-seeded default organization (org #1).
 *
 * <p>Every organization normally announces itself to the fleet's registry read-models through an
 * {@code organization.created} event (see {@link SignupService#activate} and platform provisioning).
 * The default centre, however, is inserted directly by Flyway
 * ({@code V2__seed_default_organization.sql}) and so never emitted one — leaving every service's
 * {@code organizations_ref} read-model blind to it, which breaks slug-based login for that tenant.
 *
 * <p>This runner closes that gap through the <b>same</b> event-driven path, not a side channel: on
 * startup it republishes {@code organization.created} and {@code branch.created} for the default org via
 * {@link RegistryEventPublisher} (the transactional outbox), so the read-models converge exactly as they
 * do for an API-created org. It is idempotent — the registry consumers upsert by organization id and
 * dedupe by event id — so a fresh {@code docker compose up}, or any later restart, re-establishes the
 * read-model without duplication. Scoped to the default org only; every other org already evented at
 * its creation, so nothing else is republished.
 */
@Component
public class DefaultOrgRegistryBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DefaultOrgRegistryBootstrap.class);

    private final OrganizationRepository organizations;
    private final BranchRepository branches;
    private final RegistryEventPublisher events;
    private final TransactionTemplate tx;
    private final long defaultOrgId;

    public DefaultOrgRegistryBootstrap(OrganizationRepository organizations, BranchRepository branches,
                                       RegistryEventPublisher events, PlatformTransactionManager transactionManager,
                                       @Value("${aulara.default-org-id:1}") long defaultOrgId) {
        this.organizations = organizations;
        this.branches = branches;
        this.events = events;
        this.tx = new TransactionTemplate(transactionManager);
        this.defaultOrgId = defaultOrgId;
    }

    @Override
    public void run(ApplicationArguments args) {
        organizations.findById(defaultOrgId).ifPresentOrElse(org ->
                // One transaction: the outbox appends share it, so the events commit atomically and the
                // republisher delivers them after commit — the same guarantee the provisioning path has.
                tx.executeWithoutResult(status -> {
                    events.publishOrganizationCreated(new OrganizationCreatedEvent(
                            org.getId(), org.getSlug(), org.getName(), org.getTimezone(), org.getStatus().name()));
                    for (Branch branch : branches.findByOrganizationId(org.getId())) {
                        events.publishBranchCreated(new BranchCreatedEvent(
                                org.getId(), branch.getId(), branch.getName()));
                    }
                    log.info("registry bootstrap: republished organization.created + branch.created for "
                            + "default org {} ({})", org.getId(), org.getSlug());
                }),
                () -> log.info("registry bootstrap: default org {} absent — nothing to republish", defaultOrgId));
    }
}
