package com.aulara.session.controller;

import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.session.dto.response.SessionStatsResponse;
import com.aulara.session.service.ChangeRequestService;
import com.aulara.session.service.SessionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Dashboard KPIs owned by session-service: today's sessions + the pending-change-request queue. */
@RestController
@RequestMapping("/api/sessions")
public class SessionStatsController {

    private final SessionService sessions;
    private final ChangeRequestService changeRequests;
    private final CapabilityGuard capabilityGuard;

    public SessionStatsController(SessionService sessions, ChangeRequestService changeRequests,
                                  CapabilityGuard capabilityGuard) {
        this.sessions = sessions;
        this.changeRequests = changeRequests;
        this.capabilityGuard = capabilityGuard;
    }

    @GetMapping("/stats")
    public SessionStatsResponse stats() {
        capabilityGuard.require(Capability.RUN_REPORTS);
        return new SessionStatsResponse(sessions.sessionsToday(), changeRequests.pendingCount());
    }

    /** Teacher-profile quick stat: the calling teacher's sessions in the current week. */
    @GetMapping("/my-stats")
    public java.util.Map<String, Long> myStats() {
        com.aulara.common.security.CurrentUser me = CurrentUserContext.require();
        CurrentUserContext.requireRole(Role.TEACHER);
        return java.util.Map.of("sessionsThisWeek", sessions.sessionsThisWeekOf(me.userId()));
    }
}
