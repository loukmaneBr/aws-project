package com.aulara.session.controller;

import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.session.dto.request.CreateHolidayRequest;
import com.aulara.session.dto.response.HolidayResponse;
import com.aulara.session.service.HolidayService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** The org holiday calendar (Phase 21). Mutation is ORG_ADMIN and above; reads are STAFF and above. */
@RestController
@RequestMapping("/api/holidays")
public class HolidayController {

    private static final Role[] STAFF_PLUS = {Role.OWNER, Role.ORG_ADMIN, Role.BRANCH_MANAGER, Role.STAFF};

    private final HolidayService holidays;
    private final CapabilityGuard capabilityGuard;

    public HolidayController(HolidayService holidays, CapabilityGuard capabilityGuard) {
        this.holidays = holidays;
        this.capabilityGuard = capabilityGuard;
    }

    @PostMapping
    public ResponseEntity<HolidayResponse> create(@Valid @RequestBody CreateHolidayRequest request) {
        capabilityGuard.require(Capability.MANAGE_SCHEDULE_TEMPLATES);
        return ResponseEntity.status(HttpStatus.CREATED).body(holidays.create(request));
    }

    @GetMapping
    public List<HolidayResponse> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        CurrentUserContext.requireRole(STAFF_PLUS);
        return holidays.list(from, to);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        capabilityGuard.require(Capability.MANAGE_SCHEDULE_TEMPLATES);
        holidays.delete(id);
        return ResponseEntity.noContent().build();
    }
}
