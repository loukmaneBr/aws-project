package com.aulara.user.dto.response;

import com.aulara.user.domain.entity.ImportJob;

import java.time.LocalDateTime;

/**
 * One line of import history: who ({@code uploadedBy}) imported what, when, and how it ended. Carries no
 * row-level PII — the staged rows are long gone by the time an import is COMMITTED/FAILED/EXPIRED.
 */
public record ImportJobSummary(
        long jobId,
        String type,
        String filename,
        String status,
        int totalRows,
        int validRows,
        int createdRows,
        Long uploadedBy,
        LocalDateTime createdAt,
        LocalDateTime committedAt
) {
    public static ImportJobSummary of(ImportJob j) {
        return new ImportJobSummary(j.getId(), j.getType().name(), j.getFilename(), j.getStatus().name(),
                j.getTotalRows(), j.getValidRows(), j.getCreatedRows(), j.getUploadedBy(),
                j.getCreatedAt(), j.getCommittedAt());
    }
}
