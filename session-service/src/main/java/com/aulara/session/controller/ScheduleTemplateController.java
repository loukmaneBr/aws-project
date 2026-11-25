package com.aulara.session.controller;

import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.session.dto.request.CreateTemplateRequest;
import com.aulara.session.dto.request.UpdateTemplateRequest;
import com.aulara.session.dto.response.TemplateResponse;
import com.aulara.session.service.TemplateService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Schedule templates (Phase 22). Mutation is ORG_ADMIN/BRANCH_MANAGER (template rights); reads are
 * STAFF and above. Editing a template reconciles future unmarked generated sessions (see TemplateService).
 */
@RestController
@RequestMapping("/api/schedule-templates")
public class ScheduleTemplateController {

    private static final Role[] STAFF_PLUS = {Role.OWNER, Role.ORG_ADMIN, Role.BRANCH_MANAGER, Role.STAFF};

    private final TemplateService templates;
    private final CapabilityGuard capabilityGuard;

    public ScheduleTemplateController(TemplateService templates, CapabilityGuard capabilityGuard) {
        this.templates = templates;
        this.capabilityGuard = capabilityGuard;
    }

    @PostMapping
    public ResponseEntity<TemplateResponse> create(@Valid @RequestBody CreateTemplateRequest request) {
        CurrentUser me = CurrentUserContext.require();
        capabilityGuard.require(Capability.MANAGE_SCHEDULE_TEMPLATES);
        return ResponseEntity.status(HttpStatus.CREATED).body(templates.create(request, me.userId()));
    }

    @GetMapping
    public List<TemplateResponse> list() {
        CurrentUserContext.requireRole(STAFF_PLUS);
        return templates.list();
    }

    @GetMapping("/{id}")
    public TemplateResponse get(@PathVariable Long id) {
        CurrentUserContext.requireRole(STAFF_PLUS);
        return templates.get(id);
    }

    @PutMapping("/{id}")
    public TemplateResponse update(@PathVariable Long id, @Valid @RequestBody UpdateTemplateRequest request) {
        capabilityGuard.require(Capability.MANAGE_SCHEDULE_TEMPLATES);
        return templates.update(id, request);
    }
}
