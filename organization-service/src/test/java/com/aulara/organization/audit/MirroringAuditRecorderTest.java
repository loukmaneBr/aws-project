package com.aulara.organization.audit;

import com.aulara.common.audit.AuditRecorder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * The DynamoDB mirror must never weaken the audit contract: Postgres is always written, the mirror
 * runs only after a commit (never for a rolled-back mutation), and a mirror failure never reaches the
 * caller.
 */
class MirroringAuditRecorderTest {

    private final List<String> jdbcWrites = new ArrayList<>();
    private final AuditRecorder jdbc = (org, action, type, id, summary, reason) -> jdbcWrites.add(action);

    /** Captures puts instead of calling DynamoDB. */
    private static final class CapturingMirror extends DynamoDbAuditMirror {
        final List<Entry> puts = new ArrayList<>();
        boolean fail;

        CapturingMirror() {
            super(null, "test-table");
        }

        @Override
        public void put(Entry e) {
            if (fail) {
                throw new IllegalStateException("dynamo down");
            }
            puts.add(e);
        }
    }

    @AfterEach
    void clearSync() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void outsideATransactionMirrorsImmediatelyAndAlwaysWritesPostgres() {
        CapturingMirror mirror = new CapturingMirror();
        new MirroringAuditRecorder(jdbc, mirror).recordFor(7L, "invoice.voided", "Invoice", "42", "void", "dup");

        assertThat(jdbcWrites).containsExactly("invoice.voided");
        assertThat(mirror.puts).singleElement().satisfies(e -> {
            assertThat(e.organizationId()).isEqualTo(7L);
            assertThat(e.action()).isEqualTo("invoice.voided");
            assertThat(e.entityId()).isEqualTo("42");
            assertThat(e.reason()).isEqualTo("dup");
        });
    }

    @Test
    void insideATransactionTheMirrorWaitsForCommit() {
        CapturingMirror mirror = new CapturingMirror();
        TransactionSynchronizationManager.initSynchronization();

        new MirroringAuditRecorder(jdbc, mirror).recordFor(1L, "organization.archived", "Organization", "1", "s", null);

        assertThat(jdbcWrites).containsExactly("organization.archived");
        assertThat(mirror.puts).as("nothing mirrored before commit").isEmpty();

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        assertThat(mirror.puts).as("mirrored after commit").hasSize(1);
    }

    @Test
    void aRolledBackMutationIsNeverMirrored() {
        CapturingMirror mirror = new CapturingMirror();
        TransactionSynchronizationManager.initSynchronization();

        new MirroringAuditRecorder(jdbc, mirror).recordFor(1L, "invoice.discounted", "Invoice", "9", "s", null);
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        assertThat(mirror.puts).isEmpty();
    }

    @Test
    void aMirrorFailureNeverReachesTheCaller() {
        CapturingMirror mirror = new CapturingMirror();
        mirror.fail = true;

        assertThatCode(() -> new MirroringAuditRecorder(jdbc, mirror)
                .recordFor(3L, "organization.exported", "Organization", "3", "s", null))
                .doesNotThrowAnyException();
        assertThat(jdbcWrites).containsExactly("organization.exported");
    }
}
