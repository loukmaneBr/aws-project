package com.aulara.organization.audit;

import com.aulara.common.audit.AuditRecorder;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;

/**
 * Decorates the JDBC {@link AuditRecorder}: the Postgres {@code audit_log} write is unchanged (same
 * transaction, still the source of truth), and the entry is additionally mirrored to DynamoDB.
 *
 * <p>Two guarantees keep the mirror from weakening the audit contract:
 * <ul>
 *   <li><b>After commit only.</b> Inside a transaction the mirror is deferred to {@code afterCommit},
 *       so a rolled-back mutation (whose Postgres audit line also rolls back) never leaves a phantom
 *       DynamoDB item. Outside a transaction it is written immediately.</li>
 *   <li><b>Never fails the caller.</b> A DynamoDB error is logged and swallowed — the business
 *       mutation and its authoritative Postgres audit record are already safe.</li>
 * </ul>
 * The actor is captured on the request thread at record time.
 */
public class MirroringAuditRecorder implements AuditRecorder {

    private static final Logger log = LoggerFactory.getLogger(MirroringAuditRecorder.class);

    private final AuditRecorder delegate;
    private final DynamoDbAuditMirror mirror;

    public MirroringAuditRecorder(AuditRecorder delegate, DynamoDbAuditMirror mirror) {
        this.delegate = delegate;
        this.mirror = mirror;
    }

    @Override
    public void recordFor(Long organizationId, String action, String entityType, String entityId,
                          String summary, String reason) {
        delegate.recordFor(organizationId, action, entityType, entityId, summary, reason);

        CurrentUser actor = CurrentUserContext.get();
        DynamoDbAuditMirror.Entry entry = new DynamoDbAuditMirror.Entry(
                organizationId,
                actor != null ? actor.userId() : null,
                actor != null && actor.role() != null ? actor.role().name() : null,
                action, entityType, entityId, summary, reason, Instant.now());

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    mirrorSafely(entry);
                }
            });
        } else {
            mirrorSafely(entry);
        }
    }

    private void mirrorSafely(DynamoDbAuditMirror.Entry entry) {
        try {
            mirror.put(entry);
        } catch (RuntimeException ex) {
            log.warn("DynamoDB audit mirror failed for {} {} (Postgres audit_log is unaffected): {}",
                    entry.action(), entry.entityId(), ex.toString());
        }
    }
}
