package com.aulara.course.controller;

import com.aulara.common.audit.AbstractAuditController;
import com.aulara.common.audit.AuditQuery;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The course/group audit trail: courses, groups and enrollments. OWNER/ORG_ADMIN, org-scoped. */
@RestController
@RequestMapping("/api/academic/audit")
public class CourseAuditController extends AbstractAuditController {

    public CourseAuditController(AuditQuery audit) {
        super(audit);
    }
}
