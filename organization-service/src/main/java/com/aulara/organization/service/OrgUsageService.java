package com.aulara.organization.service;

import com.aulara.organization.domain.entity.OrgActiveEnrollment;
import com.aulara.organization.domain.entity.OrgUsage;
import com.aulara.organization.repository.OrgActiveEnrollmentRepository;
import com.aulara.organization.repository.OrgUsageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Maintains the active-student usage counter from the enrollment stream (Phase 18), and answers the
 * owner's "how many of my allowance am I using?" question.
 *
 * <p>The counter is advisory-fast: it moves as events arrive, recomputed as distinct students over the
 * mirrored active-enrollment set. {@link #reconcile} is the authority — it overwrites the number with
 * course-service's truth and logs any drift, which should trend to zero.
 */
@Service
public class OrgUsageService {

    private static final Logger log = LoggerFactory.getLogger(OrgUsageService.class);

    private final OrgActiveEnrollmentRepository mirror;
    private final OrgUsageRepository usage;

    public OrgUsageService(OrgActiveEnrollmentRepository mirror, OrgUsageRepository usage) {
        this.mirror = mirror;
        this.usage = usage;
    }

    @Transactional
    public void applyActivated(Long organizationId, Long studentId, Long courseId) {
        // M9: refcount the backing group-enrollments so sibling groups of one course don't collapse.
        mirror.findByOrganizationIdAndStudentIdAndCourseId(organizationId, studentId, courseId)
                .ifPresentOrElse(OrgActiveEnrollment::increment,
                        () -> mirror.save(new OrgActiveEnrollment(organizationId, studentId, courseId)));
        recompute(organizationId);
    }

    @Transactional
    public void applyEnded(Long organizationId, Long studentId, Long courseId) {
        // M9: only drop the student from the course (and the usage count) once their LAST group ends.
        mirror.findByOrganizationIdAndStudentIdAndCourseId(organizationId, studentId, courseId)
                .ifPresent(row -> {
                    if (row.decrement() <= 0) {
                        mirror.delete(row);
                    }
                });
        recompute(organizationId);
    }

    private void recompute(Long organizationId) {
        int distinct = (int) mirror.countDistinctStudents(organizationId);
        setUsage(organizationId, distinct);
    }

    private void setUsage(Long organizationId, int activeStudents) {
        OrgUsage row = usage.findById(organizationId).orElseGet(() -> new OrgUsage(organizationId, 0));
        row.setActiveStudents(activeStudents);
        usage.save(row);
    }

    @Transactional(readOnly = true)
    public int usedStudents(Long organizationId) {
        return usage.findById(organizationId).map(OrgUsage::getActiveStudents).orElse(0);
    }

    /**
     * Heals the counter against course-service's authoritative count (called by the nightly job). The
     * delta should be zero; a non-zero delta is logged as an integrity signal, and the truth wins.
     */
    @Transactional
    public void reconcile(Long organizationId, long authoritativeCount) {
        int current = usedStudents(organizationId);
        if (current != authoritativeCount) {
            log.warn("usage reconciliation: org {} drift {} -> {} (delta {})",
                    organizationId, current, authoritativeCount, authoritativeCount - current);
            setUsage(organizationId, (int) authoritativeCount);
        }
    }
}
