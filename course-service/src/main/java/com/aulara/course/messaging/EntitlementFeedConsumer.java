package com.aulara.course.messaging;

import com.aulara.common.entitlement.EntitlementCache;
import com.aulara.common.event.SaasSubscriptionChangedEvent;
import com.aulara.common.messaging.EventChannels;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Feeds the {@link EntitlementCache} from the commercial state stream (Phase 18): every
 * {@code SaasSubscriptionChanged} carries the org's band and its active-student cap, which is exactly
 * what the enrollment gate needs to know.
 *
 * <p>No inbox here on purpose. Caching an allowance is idempotent — the last write wins and a
 * duplicate simply re-writes the same number — so deduplication would add machinery for no benefit.
 * A missed event is equally harmless: the gate fails open until the next event or the pull refresh
 * supplies the value.
 */
@Component
public class EntitlementFeedConsumer {

    private static final Logger log = LoggerFactory.getLogger(EntitlementFeedConsumer.class);

    private final EntitlementCache cache;

    public EntitlementFeedConsumer(EntitlementCache cache) {
        this.cache = cache;
    }

    @RabbitListener(queues = EventChannels.Q_SAAS_SUBSCRIPTION_CHANGED_ENTITLEMENT)
    public void onSaasSubscriptionChanged(SaasSubscriptionChangedEvent event) {
        if (event.organizationId() == null || event.maxActiveStudents() == null) {
            return;
        }
        cache.putAllowance(event.organizationId(), event.maxActiveStudents());
        log.info("entitlement cache updated: org {} allowance {} students (band {})",
                event.organizationId(), event.maxActiveStudents(), event.bandCode());
    }
}
