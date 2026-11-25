package com.aulara.common.error;

/**
 * A single field-level validation failure, carried in {@link ApiError#fieldErrors()}.
 */
public record FieldValidationError(String field, String message) {
}
