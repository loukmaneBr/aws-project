package com.aulara.notification.dto.response;

import com.aulara.notification.domain.NotificationPreferences;

public record PreferencesResponse(Long userId, boolean inAppEnabled, boolean pushEnabled, boolean emailEnabled,
                                  boolean attendanceReminders) {
    public static PreferencesResponse of(NotificationPreferences p) {
        return new PreferencesResponse(p.getUserId(), p.isInAppEnabled(), p.isPushEnabled(), p.isEmailEnabled(),
                p.isAttendanceReminders());
    }
}
