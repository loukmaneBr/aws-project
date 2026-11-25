package com.aulara.notification.domain;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Per-user delivery toggles (the teacher profile switches, prototype §4.4). Suppression applies to
 * DISPATCH only — the notification record itself is always persisted.
 */
@Document(collection = "notification_preferences")
public class NotificationPreferences {

    @Id
    private Long userId;

    private Long organizationId;
    /**
     * The always-on in-app bell — the mandatory-channel floor (Phase 24 §916). Defaults true on
     * pre-Phase-24 documents (the getter treats absence as true) and cannot be turned off; the
     * preference-write path rejects any attempt, so a minor's safety alerts always have one channel.
     */
    private Boolean inAppEnabled;
    private boolean pushEnabled;
    private boolean emailEnabled;
    private boolean attendanceReminders;

    protected NotificationPreferences() {
        // for the mapping framework
    }

    public NotificationPreferences(Long userId, Long organizationId) {
        this.userId = userId;
        this.organizationId = organizationId;
        this.inAppEnabled = true;
        this.pushEnabled = true;
        this.emailEnabled = true;
        this.attendanceReminders = true;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    /** Absent on pre-Phase-24 documents means on — the bell has always been the floor. */
    public boolean isInAppEnabled() {
        return inAppEnabled == null || inAppEnabled;
    }

    public boolean isPushEnabled() {
        return pushEnabled;
    }

    public boolean isEmailEnabled() {
        return emailEnabled;
    }

    public boolean isAttendanceReminders() {
        return attendanceReminders;
    }

    /**
     * Applies only the non-null fields. {@code inAppEnabled} is accepted for symmetry but the floor
     * rule (enforced by the caller before this runs) means it can never arrive as {@code false}.
     */
    public void update(Boolean inAppEnabled, Boolean pushEnabled, Boolean emailEnabled, Boolean attendanceReminders) {
        if (inAppEnabled != null) {
            this.inAppEnabled = inAppEnabled;
        }
        if (pushEnabled != null) {
            this.pushEnabled = pushEnabled;
        }
        if (emailEnabled != null) {
            this.emailEnabled = emailEnabled;
        }
        if (attendanceReminders != null) {
            this.attendanceReminders = attendanceReminders;
        }
    }
}
