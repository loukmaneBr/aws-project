package com.aulara.payment.messaging;

import com.aulara.common.event.UnentitledAttendanceEvent;
import com.aulara.common.inbox.ProcessedEventStore;
import com.aulara.common.security.TenantContext;
import com.aulara.common.security.TenantFallbackPolicy;
import com.aulara.common.messaging.EventChannels;
import com.aulara.payment.service.ChargeService;
import com.aulara.payment.service.OrgTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
/**
 * Phase C (optional) — for centres that bill drop-ins automatically, turn an {@code attendance.unentitled}
 * event (a PRESENT mark the plan couldn't cover) into an ad-hoc charge at a configured flat rate. OFF by
 * default ({@code aulara.attendance.auto-charge}); notification-service always flags the admins regardless,
 * so nothing is silent whether or not this is on.
 *
 * <p>Idempotent by the shared consumer inbox on {@code eventId} — a student is marked at most once per
 * session, so there is one unentitled event per (session, student). If the rate is unset the event is a
 * no-op (the admin still sees the notification and can bill manually).
 */
@Component
@ConditionalOnProperty(name = "aulara.attendance.auto-charge", havingValue = "true")
public class UnentitledAttendanceChargeConsumer {

    private static final Logger log = LoggerFactory.getLogger(UnentitledAttendanceChargeConsumer.class);
    private static final String CONSUMER = "payment-service.unentitled-attendance";

    private final ProcessedEventStore inbox;
    private final ChargeService charges;
    private final BigDecimal dropInAmount;

    private final TenantFallbackPolicy tenantFallback;
    private final OrgTime orgTime;

    public UnentitledAttendanceChargeConsumer(ProcessedEventStore inbox, ChargeService charges,
                                              TenantFallbackPolicy tenantFallback, OrgTime orgTime,
                                              @Value("${aulara.attendance.drop-in-amount:0}") BigDecimal dropInAmount) {
        this.inbox = inbox;
        this.charges = charges;
        this.tenantFallback = tenantFallback;
        this.orgTime = orgTime;
        this.dropInAmount = dropInAmount;
    }

    @RabbitListener(queues = EventChannels.Q_UNENTITLED_ATTENDANCE_CHARGE)
    @Transactional
    public void handle(UnentitledAttendanceEvent event) {
        log.info("consuming attendance.unentitled (auto-charge) -> {}", event);
        if (dropInAmount.signum() <= 0) {
            log.info("auto-charge is on but aulara.attendance.drop-in-amount is unset — no drop-in charge raised");
            return;
        }
        long orgId = tenantFallback.resolve(event.organizationId());
        // M2: scope this charge-writing consumer to the event's org so RLS also applies on this money path.
        TenantContext.set(orgId);
        try {
            if (event.eventId() != null && !inbox.markProcessed(CONSUMER, event.eventId(), orgId)) {
                log.info("duplicate delivery (eventId {}) — skipped by inbox", event.eventId());
                return;
            }
            charges.createDropIn(orgId, event.studentId(), dropInAmount, orgTime.today(orgId));
        } finally {
            TenantContext.clear();
        }
    }
}
