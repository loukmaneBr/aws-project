package com.aulara.user.dto.response;

import java.util.List;

/**
 * The preview returned from an upload (and re-fetchable by id): the job reference plus every row's
 * verdict, so the administrator can review valid rows, errors, and duplicates <b>before</b> confirming.
 * Nothing has been written to the domain at this point.
 */
public record ImportPreviewResponse(
        long jobId,
        String type,
        String filename,
        String status,
        ImportCounts counts,
        List<ImportRowResult> rows
) {
}
