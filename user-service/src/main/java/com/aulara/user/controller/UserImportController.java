package com.aulara.user.controller;

import com.aulara.common.security.CurrentUserContext;
import com.aulara.user.domain.enums.ImportType;
import com.aulara.user.dto.response.ImportJobSummary;
import com.aulara.user.dto.response.ImportPreviewResponse;
import com.aulara.user.dto.response.ImportResultResponse;
import com.aulara.user.dto.response.PageResponse;
import com.aulara.user.service.imports.ImportService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Admin bulk-import API (Excel/CSV personnel onboarding). Every endpoint is admin-only (OWNER/ORG_ADMIN,
 * via {@link CurrentUserContext#requireAdmin()}) and tenant-scoped — the organization is always the
 * caller's, taken from the request context, never from the file — so an admin can only ever import into
 * their own school. Upload returns a <b>preview</b>; a separate <b>confirm</b> commits (requirement 5).
 */
@RestController
@RequestMapping("/api/users/imports")
public class UserImportController {

    private final ImportService imports;

    public UserImportController(ImportService imports) {
        this.imports = imports;
    }

    /**
     * Upload an .xlsx/.csv file and receive a preview: which rows are valid, invalid (with reasons), or
     * duplicates. Nothing is written to the domain until {@link #confirm}.
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ImportPreviewResponse> upload(
            @RequestParam(name = "type", defaultValue = "STAFF") ImportType type,
            @RequestPart("file") MultipartFile file) {
        CurrentUserContext.requireAdmin();
        return ResponseEntity.status(HttpStatus.CREATED).body(imports.preview(type, file));
    }

    /** Re-fetch a preview by id (another tenant's job is an indistinguishable 404). */
    @GetMapping("/{jobId}")
    public ImportPreviewResponse get(@PathVariable long jobId) {
        CurrentUserContext.requireAdmin();
        return imports.getPreview(jobId);
    }

    /** Confirm a previewed import: create its valid rows in one transaction (all-or-nothing). */
    @PostMapping("/{jobId}/confirm")
    public ImportResultResponse confirm(@PathVariable long jobId) {
        CurrentUserContext.requireAdmin();
        return imports.confirm(jobId);
    }

    /** Import history for the caller's organization — who imported what, when, and the outcome. */
    @GetMapping
    public PageResponse<ImportJobSummary> history(@RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        CurrentUserContext.requireAdmin();
        return imports.history(page, size);
    }
}
