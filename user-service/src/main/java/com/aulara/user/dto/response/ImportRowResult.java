package com.aulara.user.dto.response;

import com.aulara.user.domain.enums.ImportRowStatus;

import java.util.List;
import java.util.Map;

/**
 * One parsed row and its verdict, shown in the preview and used as the staged representation the confirm
 * reads back. {@code values} is the cleaned input (name, email, role, phone, subjectArea) — deliberately
 * never a password: none is read from the file, and imported accounts get a generated one at commit.
 * {@code errors} lists why an INVALID/DUPLICATE row will be skipped, so the admin can fix and re-upload.
 *
 * @param rowNumber 1-based row number in the file (the header is row 1), for the admin to locate it
 */
public record ImportRowResult(
        int rowNumber,
        ImportRowStatus status,
        Map<String, String> values,
        List<String> errors
) {
}
