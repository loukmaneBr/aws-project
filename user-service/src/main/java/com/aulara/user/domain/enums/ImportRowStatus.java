package com.aulara.user.domain.enums;

/**
 * Per-row verdict shown in the preview. Only {@code VALID} rows are created on confirm; {@code INVALID}
 * (failed validation) and {@code DUPLICATE} (email already exists in the tenant, or repeated within the
 * file) rows are reported and skipped — never silently turned into unintended duplicates.
 */
public enum ImportRowStatus {
    VALID,
    INVALID,
    DUPLICATE
}
