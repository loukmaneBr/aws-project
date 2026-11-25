package com.aulara.common.exception;

import com.aulara.common.error.ApiError;
import com.aulara.common.error.FieldValidationError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;

import java.util.List;

/**
 * Shared exception-to-{@link ApiError} mapping. Each service exposes it by declaring a concrete,
 * empty subclass annotated with {@code @RestControllerAdvice}; the inherited {@code @ExceptionHandler}
 * methods then apply. This keeps the error envelope byte-for-byte identical across services.
 *
 * <p>No catch-all {@code Exception} handler is defined here on purpose, so framework-handled errors
 * (404 no-handler, 405, etc.) keep their native behaviour unless a service opts in.
 */
public abstract class AbstractGlobalExceptionHandler {

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiError> handleNotFound(ResourceNotFoundException ex, HttpServletRequest request) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage(), request);
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ApiError> handleConflict(ConflictException ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT, ex.getMessage(), request);
    }

    /**
     * The growth gate (Phase 18): a write refused because it would exceed the plan's allowance. 422
     * with {@code upgrade_required}, distinct from a 409 conflict — the request is well-formed, but
     * the plan does not permit it, and the resolution is commercial.
     */
    @ExceptionHandler(UpgradeRequiredException.class)
    public ResponseEntity<ApiError> handleUpgradeRequired(UpgradeRequiredException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(ApiError.coded(HttpStatus.UNPROCESSABLE_ENTITY.value(), ex.getMessage(),
                        path(request), "upgrade_required"));
    }

    /**
     * A write refused with a machine-readable reason (Phase 16): the offline client parks the queued
     * operation under this code instead of retrying it forever.
     */
    @ExceptionHandler(WriteRejectedException.class)
    public ResponseEntity<ApiError> handleWriteRejected(WriteRejectedException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiError.coded(HttpStatus.CONFLICT.value(), ex.getMessage(),
                        path(request), ex.code().code()));
    }

    /**
     * Optimistic-lock conflict (Phase 13, {@code @Version}): two writers raced and one lost. Mapped to
     * 409 uniformly so the client follows the standard retry-with-fresh-state playbook
     * ({@link com.aulara.common.error.WriteRejectionCode#VERSION_CONFLICT}).
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ApiError> handleOptimisticLock(OptimisticLockingFailureException ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT,
                "This record was changed by another operation; reload and retry.", request);
    }

    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<ApiError> handleBadRequest(BadRequestException ex, HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage(), request);
    }

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ApiError> handleForbidden(ForbiddenException ex, HttpServletRequest request) {
        return build(HttpStatus.FORBIDDEN, ex.getMessage(), request);
    }

    @ExceptionHandler(ServiceUnavailableException.class)
    public ResponseEntity<ApiError> handleServiceUnavailable(ServiceUnavailableException ex, HttpServletRequest request) {
        return build(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage(), request);
    }

    @ExceptionHandler(TooManyRequestsException.class)
    public ResponseEntity<ApiError> handleTooManyRequests(TooManyRequestsException ex, HttpServletRequest request) {
        return build(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage(), request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleBodyValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        List<FieldValidationError> fields = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> new FieldValidationError(fe.getField(), fe.getDefaultMessage()))
                .toList();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiError.of(HttpStatus.BAD_REQUEST.value(), "Validation failed", path(request), fields));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiError> handleConstraintViolation(ConstraintViolationException ex, HttpServletRequest request) {
        List<FieldValidationError> fields = ex.getConstraintViolations().stream()
                .map(v -> new FieldValidationError(v.getPropertyPath().toString(), v.getMessage()))
                .toList();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiError.of(HttpStatus.BAD_REQUEST.value(), "Validation failed", path(request), fields));
    }

    protected ResponseEntity<ApiError> build(HttpStatus status, String message, HttpServletRequest request) {
        return ResponseEntity.status(status)
                .body(ApiError.of(status.value(), message, path(request)));
    }

    protected String path(HttpServletRequest request) {
        return request != null ? request.getRequestURI() : null;
    }
}
