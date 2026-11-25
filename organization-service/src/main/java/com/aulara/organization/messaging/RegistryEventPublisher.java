package com.aulara.organization.messaging;

import com.aulara.common.event.BranchCreatedEvent;
import com.aulara.common.event.BranchUpdatedEvent;
import com.aulara.common.event.OrganizationCreatedEvent;
import com.aulara.common.event.OrganizationUpdatedEvent;
import com.aulara.common.event.SaasBillingReminderEvent;
import com.aulara.common.event.SaasSubscriptionChangedEvent;
import com.aulara.common.messaging.EventChannels;
import com.aulara.common.outbox.OutboxPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Publishes registry events so other services can maintain a local read-model of the tenant registry
 * (Phase 03+). Every append is logged — no registry change is silent. Publishing goes through the
 * transactional outbox (Phase 12): the append shares the provisioning transaction, so a registry
 * change and its event commit or roll back together and no committed change is lost to a broker outage.
 */
@Component
public class RegistryEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(RegistryEventPublisher.class);

    private final OutboxPublisher outbox;

    public RegistryEventPublisher(OutboxPublisher outbox) {
        this.outbox = outbox;
    }

    public void publishOrganizationCreated(OrganizationCreatedEvent event) {
        log.info("outbox <- {} : {}", EventChannels.RK_ORGANIZATION_CREATED, event);
        outbox.publish(EventChannels.RK_ORGANIZATION_CREATED, event);
    }

    public void publishOrganizationUpdated(OrganizationUpdatedEvent event) {
        log.info("outbox <- {} : {}", EventChannels.RK_ORGANIZATION_UPDATED, event);
        outbox.publish(EventChannels.RK_ORGANIZATION_UPDATED, event);
    }

    public void publishBranchCreated(BranchCreatedEvent event) {
        log.info("outbox <- {} : {}", EventChannels.RK_BRANCH_CREATED, event);
        outbox.publish(EventChannels.RK_BRANCH_CREATED, event);
    }

    public void publishBranchUpdated(BranchUpdatedEvent event) {
        log.info("outbox <- {} : {}", EventChannels.RK_BRANCH_UPDATED, event);
        outbox.publish(EventChannels.RK_BRANCH_UPDATED, event);
    }

    /**
     * Commercial state change (Phase 17). On the outbox for the same reason money events are: Phase
     * 18's entitlement cache is derived from these, so a committed transition that never reached the
     * broker would leave a tenant's entitlements permanently wrong.
     */
    public void publishSaasSubscriptionChanged(SaasSubscriptionChangedEvent event) {
        log.info("outbox <- {} : {}", EventChannels.RK_SAAS_SUBSCRIPTION_CHANGED, event);
        outbox.publish(EventChannels.RK_SAAS_SUBSCRIPTION_CHANGED, event);
    }

    /** Owner-facing billing reminder (Phase H): trial-ending countdown or the locked notice. */
    public void publishSaasBillingReminder(SaasBillingReminderEvent event) {
        log.info("outbox <- {} : {}", EventChannels.RK_SAAS_BILLING_REMINDER, event);
        outbox.publish(EventChannels.RK_SAAS_BILLING_REMINDER, event);
    }
}
