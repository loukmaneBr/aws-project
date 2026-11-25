package com.aulara.session.exception;

import java.time.LocalDateTime;

/**
 * A booking was refused because it would double-book a teacher or a room (Phase 21). Carries the
 * details of the <b>blocking</b> session so the 409 payload is actionable — the desk sees exactly what
 * is in the way, not a bare "conflict".
 */
public class ScheduleConflictException extends RuntimeException {

    public enum Resource {
        TEACHER,
        ROOM
    }

    private final Resource resource;
    private final Long resourceId;
    private final Long conflictingSessionId;
    private final LocalDateTime conflictStart;
    private final LocalDateTime conflictEnd;

    public ScheduleConflictException(Resource resource, Long resourceId, Long conflictingSessionId,
                                     LocalDateTime conflictStart, LocalDateTime conflictEnd) {
        super(resource.name().charAt(0) + resource.name().substring(1).toLowerCase() + " " + resourceId
                + " is already booked by session " + conflictingSessionId
                + " from " + conflictStart + " to " + conflictEnd);
        this.resource = resource;
        this.resourceId = resourceId;
        this.conflictingSessionId = conflictingSessionId;
        this.conflictStart = conflictStart;
        this.conflictEnd = conflictEnd;
    }

    public Resource getResource() {
        return resource;
    }

    public Long getResourceId() {
        return resourceId;
    }

    public Long getConflictingSessionId() {
        return conflictingSessionId;
    }

    public LocalDateTime getConflictStart() {
        return conflictStart;
    }

    public LocalDateTime getConflictEnd() {
        return conflictEnd;
    }
}
