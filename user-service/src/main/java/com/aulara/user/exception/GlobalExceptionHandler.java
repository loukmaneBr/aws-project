package com.aulara.user.exception;

import com.aulara.common.error.ApiError;
import com.aulara.common.exception.AbstractGlobalExceptionHandler;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/** Adds the user-service-specific 401 mapping on top of the shared exception handling. */
@RestControllerAdvice
public class GlobalExceptionHandler extends AbstractGlobalExceptionHandler {

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<ApiError> handleInvalidCredentials(InvalidCredentialsException ex, HttpServletRequest request) {
        return build(HttpStatus.UNAUTHORIZED, ex.getMessage(), request);
    }

    /** A locked tenant (past-due subscription) is refused with a machine-readable {@code subscription_locked}. */
    @ExceptionHandler(SubscriptionLockedException.class)
    public ResponseEntity<ApiError> handleSubscriptionLocked(SubscriptionLockedException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiError.coded(HttpStatus.FORBIDDEN.value(), ex.getMessage(),
                        path(request), "subscription_locked"));
    }

    /** Bulk import: an oversized upload is a client error, not a 500. */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiError> handleTooLarge(MaxUploadSizeExceededException ex, HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "The uploaded file is too large", request);
    }

    /** Bulk import: a missing/mangled multipart 'file' part is a 400, not a 500. */
    @ExceptionHandler({MissingServletRequestPartException.class, MultipartException.class})
    public ResponseEntity<ApiError> handleMultipart(Exception ex, HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "A multipart 'file' is required", request);
    }

    /** Refresh failures carry a machine-readable code (refresh_reused, refresh_expired, …). */
    @ExceptionHandler(RefreshTokenException.class)
    public ResponseEntity<ApiError> handleRefreshToken(RefreshTokenException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiError.coded(HttpStatus.UNAUTHORIZED.value(), ex.getMessage(),
                        path(request), ex.code().code()));
    }
}
