package com.aulara.user.dto.response;

import java.util.Map;

/** Dashboard KPI numbers owned by user-service (prototype §3.1). */
public record UserStatsResponse(long activeStudents, Map<String, Long> countsByRole) {
}
