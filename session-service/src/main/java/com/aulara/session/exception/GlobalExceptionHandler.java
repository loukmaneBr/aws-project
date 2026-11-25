package com.aulara.session.exception;

import com.aulara.common.exception.AbstractGlobalExceptionHandler;
import com.aulara.session.dto.response.ScheduleConflictResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Exposes the shared exception-to-ApiError mapping, plus the actionable scheduling-conflict 409. */
@RestControllerAdvice
public class GlobalExceptionHandler extends AbstractGlobalExceptionHandler {

    /**
     * A double-booking (Phase 21): 409 with a structured payload naming the blocking session and the
     * teacher/room in the way — distinct from the generic conflict body so a client can act on it.
     */
    @ExceptionHandler(ScheduleConflictException.class)
    public ResponseEntity<ScheduleConflictResponse> handleScheduleConflict(ScheduleConflictException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ScheduleConflictResponse(
                HttpStatus.CONFLICT.value(), "schedule_conflict", ex.getMessage(),
                ex.getResource().name(), ex.getResourceId(), ex.getConflictingSessionId(),
                ex.getConflictStart(), ex.getConflictEnd()));
    }
}
