package com.aulara.notification.exception;

import com.aulara.common.exception.AbstractGlobalExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Exposes the shared exception-to-ApiError mapping in this service. */
@RestControllerAdvice
public class GlobalExceptionHandler extends AbstractGlobalExceptionHandler {
}
