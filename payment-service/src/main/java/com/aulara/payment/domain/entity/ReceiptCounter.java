package com.aulara.payment.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * The per-organization receipt sequence (Phase 20). One row per org; {@code next} is the sequence to
 * assign to the next receipt. Numbering is <b>gap-averse and monotonic</b>: the issuing transaction
 * takes a pessimistic row lock on this row, reads {@code next}, and advances it — never {@code MAX+1}
 * over the receipts table (which would race and leave gaps). The lock serializes issuance per org; a
 * rolled-back issuance releases the lock and the sequence value with it, so no number is ever burned.
 */
@Entity
@Table(name = "receipt_counters")
public class ReceiptCounter {

    @Id
    @Column(name = "organization_id")
    private Long organizationId;

    @Column(nullable = false, length = 20)
    private String prefix;

    @Column(nullable = false)
    private Long next;

    protected ReceiptCounter() {
        // for JPA
    }

    public ReceiptCounter(Long organizationId, String prefix, Long next) {
        this.organizationId = organizationId;
        this.prefix = prefix;
        this.next = next;
    }

    /** Returns the current sequence and advances the counter (call under the row lock). */
    public long takeNext() {
        long assigned = this.next;
        this.next = assigned + 1;
        return assigned;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public String getPrefix() {
        return prefix;
    }

    public Long getNext() {
        return next;
    }
}
