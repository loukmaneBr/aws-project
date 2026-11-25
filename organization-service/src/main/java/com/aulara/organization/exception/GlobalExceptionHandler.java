package com.aulara.organization.exception;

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

/** Exposes the shared exception-to-ApiError mapping, plus the platform-login 401. */
@RestControllerAdvice
public class GlobalExceptionHandler extends AbstractGlobalExceptionHandler {

    @ExceptionHandler(InvalidPlatformCredentialsException.class)
    public ResponseEntity<ApiError> handleInvalidPlatformCredentials(InvalidPlatformCredentialsException ex,
                                                                     HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiError.of(HttpStatus.UNAUTHORIZED.value(), ex.getMessage(), request.getRequestURI()));
    }

    /** A school image over its size limit (our own check) or over the servlet multipart ceiling: 413. */
    @ExceptionHandler({MediaTooLargeException.class, MaxUploadSizeExceededException.class})
    public ResponseEntity<ApiError> handleTooLarge(Exception ex, HttpServletRequest request) {
        String message = ex instanceof MediaTooLargeException ? ex.getMessage() : "The uploaded file is too large";
        return build(HttpStatus.CONTENT_TOO_LARGE, message, request);
    }

    /** Branding upload: a missing or mangled multipart 'file' part is a 400, not a 500. */
    @ExceptionHandler({MissingServletRequestPartException.class, MultipartException.class})
    public ResponseEntity<ApiError> handleMultipart(Exception ex, HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "A multipart 'file' is required", request);
    }

    /** Signup-funnel failures carry a machine-readable code (slug_taken, verification_expired, …). */
    @ExceptionHandler(SignupException.class)
    public ResponseEntity<ApiError> handleSignup(SignupException ex, HttpServletRequest request) {
        return ResponseEntity.status(ex.getStatus())
                .body(ApiError.coded(ex.getStatus().value(), ex.getMessage(), request.getRequestURI(), ex.getCode()));
    }
}
