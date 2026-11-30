package com.aulara.common.outbox;

import com.aulara.common.messaging.EventChannels;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * The outbox drainer: on a fixed cadence it publishes {@code PENDING} rows to the broker and marks
 * them {@code SENT} — but only once the broker has <b>confirmed</b> receipt (publisher confirms).
 * A row whose publish fails or is nacked (broker down, connection lost, timeout) is left {@code
 * PENDING} with its attempt count bumped, so it is retried on a later pass: nothing is lost, and
 * because delivery is at-least-once the consumer inboxes (Phase 11) make the eventual duplicate
 * harmless — exactly-once <i>effectively</i>.
 *
 * <p>Requires {@code spring.rabbitmq.publisher-confirm-type: correlated}; without it a send's confirm
 * future never completes and every row would be treated as unconfirmed. Each adopting service sets it
 * (its {@code application.yml}) and wires this bean under {@code @EnableScheduling}.
 *
 * <p>M6: a row is retried at most {@code maxAttempts} times. A row that still cannot be published after
 * that (a poison/undeserializable payload, or a routing key with no binding) is parked as {@code FAILED}
 * with an error log, so it stops re-selecting every tick and crowding the oldest-first window; the
 * {@code aulara.outbox.failed} gauge surfaces parked rows for alerting and operator replay.
 */
public class OutboxRepublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxRepublisher.class);

    private static final String SELECT_PENDING = """
            SELECT id, event_id, event_type, routing_key, payload
            FROM outbox_events
            WHERE status = 'PENDING' AND attempts < ?
            ORDER BY created_at
            LIMIT ?
            FOR UPDATE SKIP LOCKED""";
    private static final String MARK_SENT =
            "UPDATE outbox_events SET status = 'SENT', sent_at = now() WHERE id = ?";
    private static final String BUMP_ATTEMPTS =
            "UPDATE outbox_events SET attempts = attempts + 1 WHERE id = ?";
    /** Park a row that has used up its attempts so it stops re-selecting (M6). */
    private static final String PARK_IF_EXHAUSTED =
            "UPDATE outbox_events SET status = 'FAILED' WHERE id = ? AND status = 'PENDING' AND attempts >= ?";

    private final JdbcTemplate jdbc;
    private final RabbitTemplate rabbit;
    private final ObjectMapper mapper;
    private final int batchSize;
    private final long confirmTimeoutMs;
    private final int maxAttempts;

    public OutboxRepublisher(JdbcTemplate jdbc, RabbitTemplate rabbit, ObjectMapper mapper,
                             int batchSize, long confirmTimeoutMs, int maxAttempts) {
        this.jdbc = jdbc;
        this.rabbit = rabbit;
        this.mapper = mapper;
        this.batchSize = batchSize;
        this.confirmTimeoutMs = confirmTimeoutMs;
        this.maxAttempts = maxAttempts;
        // Replica safety: the claim (SELECT … FOR UPDATE SKIP LOCKED), the publishes and the SENT/attempt
        // updates run in ONE local transaction, so the claimed rows stay row-locked until this pass commits.
        // A second replica draining concurrently skips them instead of publishing them again. The manager is
        // built on the JdbcTemplate's own DataSource, so no wiring changes in the adopting services.
        this.tx = new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
    }

    private final TransactionTemplate tx;

    @Scheduled(fixedDelayString = "${aulara.outbox.poll-interval-ms:1000}")
    public void drain() {
        try {
            tx.executeWithoutResult(status -> drainClaimed());
        } catch (Exception pollFailed) {
            // The datasource is momentarily unavailable (e.g. during shutdown, or a transient blip):
            // skip this pass quietly — committed rows are still PENDING and drain on the next tick. A row
            // confirmed by the broker but whose SENT update was lost here is simply republished later;
            // the consumer inbox de-duplicates it.
            log.debug("outbox pass skipped: {}", pollFailed.toString());
        }
    }

    /** One pass, inside the claiming transaction (rows locked until commit). */
    private void drainClaimed() {
        List<Map<String, Object>> rows = jdbc.queryForList(SELECT_PENDING, maxAttempts, batchSize);
        // L3: send the whole batch first, then collect confirms in a second pass. Publisher confirms
        // arrive asynchronously, so awaiting them serially (one blocking get() per message before sending
        // the next) made the scheduler thread wait for the SUM of the batch's confirm latencies; pipelining
        // the sends makes it wait for roughly the MAX instead. Correctness is unchanged — a row is marked
        // SENT only once its own confirm acks, else bumped/parked.
        List<Pending> pending = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Pending p = send(row);
            if (p != null) {
                pending.add(p);
            }
        }
        for (Pending p : pending) {
            awaitConfirm(p);
        }
    }

    /** A sent-but-not-yet-confirmed outbox row. */
    private record Pending(long id, CorrelationData confirmToken) {
    }

    /** Publish one row; returns its pending confirm, or {@code null} if the send itself failed (parked/retried). */
    private Pending send(Map<String, Object> row) {
        long id = ((Number) row.get("id")).longValue();
        try {
            Class<?> type = Class.forName((String) row.get("event_type"));
            Object event = mapper.readValue((String) row.get("payload"), type);
            CorrelationData confirmToken = new CorrelationData(String.valueOf(row.get("event_id")));
            rabbit.convertAndSend(EventChannels.EXCHANGE, (String) row.get("routing_key"), event, confirmToken);
            return new Pending(id, confirmToken);
        } catch (Exception failed) {
            // Broker unreachable / (unexpectedly) undeserializable payload: retain PENDING and retry next
            // pass. The domain fact is already durably committed.
            bumpOrPark(id, "publish failed: " + failed);
            return null;
        }
    }

    private void awaitConfirm(Pending p) {
        try {
            CorrelationData.Confirm confirm = p.confirmToken().getFuture().get(confirmTimeoutMs, TimeUnit.MILLISECONDS);
            if (confirm != null && confirm.isAck()) {
                jdbc.update(MARK_SENT, p.id());
            } else {
                bumpOrPark(p.id(), "not confirmed by broker (nack)");
            }
        } catch (Exception failed) {
            // Confirm timeout / interrupted: retain PENDING and retry next pass.
            bumpOrPark(p.id(), "confirm wait failed: " + failed);
        }
    }

    /**
     * Bump the attempt count and, once a row has used up {@code maxAttempts}, park it as {@code FAILED}
     * so it stops re-selecting every tick (M6). A parked row keeps its payload for operator replay and
     * is surfaced by the {@code aulara.outbox.failed} gauge; everything else stays {@code PENDING} and
     * retries on a later pass.
     */
    private void bumpOrPark(long id, String reason) {
        jdbc.update(BUMP_ATTEMPTS, id);
        if (jdbc.update(PARK_IF_EXHAUSTED, id, maxAttempts) > 0) {
            log.error("outbox row {} parked as FAILED after {} attempts — needs operator attention "
                    + "(component=outbox): {}", id, maxAttempts, reason);
        } else {
            log.warn("outbox row {} retained for retry — {}", id, reason);
        }
    }
}
