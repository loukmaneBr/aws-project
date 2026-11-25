package com.aulara.user.domain.enums;

/**
 * Lifecycle of an import job. {@code PREVIEWED} — parsed and validated, staged, awaiting the admin's
 * explicit confirmation (nothing written to the domain yet). {@code COMMITTED} — the valid rows were
 * created in one transaction. {@code FAILED} — the commit hit an unexpected error and was fully rolled
 * back (no records created). {@code EXPIRED} — a preview the admin never confirmed, swept away with its
 * staged rows.
 */
public enum ImportStatus {
    PREVIEWED,
    COMMITTED,
    FAILED,
    EXPIRED
}
