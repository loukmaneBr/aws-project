package com.aulara.session.service;

import com.aulara.common.event.ChangeRequestDecidedEvent;
import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.security.CurrentUser;
import com.aulara.session.client.DomainGateway;
import com.aulara.session.domain.entity.Session;
import com.aulara.session.domain.entity.SessionChangeRequest;
import com.aulara.session.domain.enums.ChangeRequestStatus;
import com.aulara.session.domain.enums.ChangeRequestType;
import com.aulara.session.dto.request.CreateChangeRequestRequest;
import com.aulara.session.dto.request.RescheduleRequest;
import com.aulara.session.dto.response.ChangeRequestResponse;
import com.aulara.session.mapper.ChangeRequestMapper;
import com.aulara.session.messaging.SessionEventPublisher;
import com.aulara.session.repository.SessionChangeRequestRepository;
import com.aulara.session.repository.SessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * The teacher change-request workflow (spec §1.4/§5.7): teachers never mutate a session directly;
 * they file a PENDING request, and only an admin's approval applies the change — through the exact
 * same domain logic (and events) as an admin acting directly (Step 11's cancel/reschedule).
 */
@Service
public class ChangeRequestService {

    private final SessionChangeRequestRepository requests;
    private final SessionRepository sessions;
    private final SessionService sessionService;
    private final SessionEventPublisher publisher;
    private final DomainGateway domain;
    private final TenantResolver tenant;

    public ChangeRequestService(SessionChangeRequestRepository requests, SessionRepository sessions,
                                SessionService sessionService, SessionEventPublisher publisher, DomainGateway domain,
                                TenantResolver tenant) {
        this.requests = requests;
        this.sessions = sessions;
        this.sessionService = sessionService;
        this.publisher = publisher;
        this.domain = domain;
        this.tenant = tenant;
    }

    @Transactional
    public ChangeRequestResponse create(Long sessionId, CreateChangeRequestRequest request, CurrentUser teacher) {
        Session session = requireSession(sessionId);
        if (!session.getTeacherId().equals(teacher.userId())) {
            throw new ForbiddenException("Only the session's own teacher may request a change");
        }
        if (!session.isPlanned()) {
            throw new ConflictException("Session " + sessionId + " is " + session.getStatus()
                    + "; no change can be requested");
        }
        if (request.type() == ChangeRequestType.RESCHEDULE && request.proposedStartTime() == null) {
            throw new BadRequestException("proposedStartTime is required for a RESCHEDULE request");
        }
        if (request.type() == ChangeRequestType.SUBSTITUTION && request.proposedTeacherId() == null) {
            throw new BadRequestException("proposedTeacherId is required for a SUBSTITUTION request");
        }
        SessionChangeRequest saved = requests.save(new SessionChangeRequest(session.getOrganizationId(),
                sessionId, teacher.userId(), request.type(), request.proposedStartTime(),
                request.proposedTeacherId(), request.note()));
        return ChangeRequestMapper.toResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<ChangeRequestResponse> list(ChangeRequestStatus status) {
        long orgId = tenant.orgId();
        List<SessionChangeRequest> list = status == null
                ? requests.findByOrganizationIdOrderByCreatedAtDesc(orgId)
                : requests.findByOrganizationIdAndStatusOrderByCreatedAtAsc(orgId, status);
        return list.stream().map(ChangeRequestMapper::toResponse).toList();
    }

    @Transactional
    public ChangeRequestResponse approve(Long id, Long adminUserId) {
        SessionChangeRequest request = requirePending(id);
        // Apply through the same logic an admin uses directly — all its events fire.
        switch (request.getType()) {
            case CANCEL -> sessionService.cancel(request.getSessionId());
            case RESCHEDULE -> sessionService.reschedule(request.getSessionId(),
                    new RescheduleRequest(request.getProposedStartTime(), null, null));
            case SUBSTITUTION -> sessionService.substitute(request.getSessionId(),
                    request.getProposedTeacherId(), adminUserId);
        }
        request.decide(ChangeRequestStatus.APPROVED, adminUserId);
        publishDecision(request, ChangeRequestStatus.APPROVED);
        return ChangeRequestMapper.toResponse(request);
    }

    @Transactional
    public ChangeRequestResponse reject(Long id, Long adminUserId) {
        SessionChangeRequest request = requirePending(id);
        request.decide(ChangeRequestStatus.REJECTED, adminUserId);
        publishDecision(request, ChangeRequestStatus.REJECTED);
        return ChangeRequestMapper.toResponse(request);
    }

    @Transactional(readOnly = true)
    public long pendingCount() {
        return requests.countByOrganizationIdAndStatus(tenant.orgId(), ChangeRequestStatus.PENDING);
    }

    // ---------------------------------------------------------- internal

    private void publishDecision(SessionChangeRequest request, ChangeRequestStatus decision) {
        Session session = requireSession(request.getSessionId());
        String courseName = safeCourseName(session.getCourseId());
        publisher.publishChangeRequestDecided(new ChangeRequestDecidedEvent(
                request.getId(), session.getId(), session.getCourseId(), courseName,
                request.getRequestedByUserId(), request.getType().name(), decision.name()));
    }

    private SessionChangeRequest requirePending(Long id) {
        SessionChangeRequest request = requests.findByIdAndOrganizationId(id, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("ChangeRequest", id));
        if (!request.isPending()) {
            throw new ConflictException("Change request " + id + " was already " + request.getStatus());
        }
        return request;
    }

    private Session requireSession(Long id) {
        return sessions.findByIdAndOrganizationId(id, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("Session", id));
    }

    private String safeCourseName(Long courseId) {
        try {
            return domain.requireCourse(courseId).name();
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
