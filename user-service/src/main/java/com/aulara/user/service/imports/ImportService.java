package com.aulara.user.service.imports;

import com.aulara.common.audit.AuditRecorder;
import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.user.domain.entity.ImportJob;
import com.aulara.user.domain.enums.ImportStatus;
import com.aulara.user.domain.enums.ImportType;
import com.aulara.user.dto.response.ImportCounts;
import com.aulara.user.dto.response.ImportJobSummary;
import com.aulara.user.dto.response.ImportPreviewResponse;
import com.aulara.user.dto.response.ImportResultResponse;
import com.aulara.user.dto.response.ImportRowResult;
import com.aulara.user.dto.response.PageResponse;
import com.aulara.user.repository.ImportJobRepository;
import com.aulara.user.service.TenantResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.List;

/**
 * The admin bulk-import workflow: <b>upload → preview</b> (parse + validate + stage; nothing written to
 * the domain), then an explicit <b>confirm</b> (create the valid rows in one transaction), with import
 * history and a stale-preview purge. Authorization (admin-only) and tenant scoping are enforced upstream
 * by the controller and here by {@link TenantResolver} + RLS — the org is always the caller's, never the
 * file's, so an admin can only ever import into their own tenant.
 */
@Service
public class ImportService {

    private static final Logger log = LoggerFactory.getLogger(ImportService.class);
    private static final int MAX_PAGE_SIZE = 100;

    private final ImportJobRepository jobs;
    private final SpreadsheetReader reader;
    private final StaffImportValidator staffValidator;
    private final PeopleImportValidator peopleValidator;
    private final ImportCommitter committer;
    private final ObjectMapper objectMapper;
    private final AuditRecorder audit;
    private final TenantResolver tenant;

    public ImportService(ImportJobRepository jobs, SpreadsheetReader reader,
                         StaffImportValidator staffValidator, PeopleImportValidator peopleValidator,
                         ImportCommitter committer,
                         ObjectMapper objectMapper, AuditRecorder audit, TenantResolver tenant) {
        this.jobs = jobs;
        this.reader = reader;
        this.staffValidator = staffValidator;
        this.peopleValidator = peopleValidator;
        this.committer = committer;
        this.objectMapper = objectMapper;
        this.audit = audit;
        this.tenant = tenant;
    }

    /** Parse + validate the upload and stage it for review. Writes nothing to the domain yet. */
    @Transactional
    public ImportPreviewResponse preview(ImportType type, MultipartFile file) {
        long orgId = tenant.orgId();
        Long uploadedBy = CurrentUserContext.require().userId();
        String filename = sanitizeFilename(file == null ? null : file.getOriginalFilename());

        byte[] content;
        try {
            content = file == null ? null : file.getBytes();
        } catch (Exception e) {
            throw new BadRequestException("The uploaded file could not be read");
        }

        SpreadsheetReader.ParsedSheet sheet = reader.read(filename, content);
        List<ImportRowResult> rows = validate(type, orgId, sheet);
        ImportCounts counts = tally(rows);

        ImportJob job = jobs.save(new ImportJob(orgId, type, filename, uploadedBy,
                counts.total(), counts.valid(), counts.invalid(), counts.duplicate(),
                objectMapper.writeValueAsString(rows)));

        // Audit records only counts + filename + actor — never the row contents (they may hold PII).
        audit.record("import.previewed", "ImportJob", job.getId(),
                "previewed " + type + " import '" + filename + "': " + counts.valid() + " valid, "
                        + counts.invalid() + " invalid, " + counts.duplicate() + " duplicate of "
                        + counts.total());
        return new ImportPreviewResponse(job.getId(), type.name(), filename,
                ImportStatus.PREVIEWED.name(), counts, rows);
    }

    /** Re-fetch a preview by id (org-scoped: another tenant's job is a 404). */
    @Transactional(readOnly = true)
    public ImportPreviewResponse getPreview(long jobId) {
        ImportJob job = require(jobId);
        ImportCounts counts = new ImportCounts(job.getTotalRows(), job.getValidRows(),
                job.getInvalidRows(), job.getDuplicateRows());
        return new ImportPreviewResponse(job.getId(), job.getType().name(), job.getFilename(),
                job.getStatus().name(), counts, readStaged(job.getStagedRows()));
    }

    /**
     * The explicit confirmation: create the valid rows in one transaction. Any unexpected failure rolls
     * the whole import back (no partial writes) and the job is recorded FAILED.
     */
    public ImportResultResponse confirm(long jobId) {
        long orgId = tenant.orgId();
        ImportJob job = require(jobId);
        if (job.getStatus() != ImportStatus.PREVIEWED) {
            throw new ConflictException("Import " + jobId + " has already been processed ("
                    + job.getStatus() + ")");
        }
        try {
            return committer.commit(jobId, orgId);
        } catch (RuntimeException e) {
            // The commit's transaction has already rolled back — record the failure in a fresh one. The
            // reason is deliberately generic: it never echoes a row's PII.
            committer.markFailed(jobId, orgId,
                    "a record could not be created (e.g. a duplicate created since preview)");
            log.warn("import {} rolled back during commit: {}", jobId, e.getClass().getSimpleName());
            throw new BadRequestException(
                    "The import failed and was fully rolled back; no records were created. "
                            + "Review the file and re-upload.");
        }
    }

    @Transactional(readOnly = true)
    public PageResponse<ImportJobSummary> history(int page, int size) {
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE));
        return PageResponse.from(
                jobs.findByOrganizationIdOrderByCreatedAtDesc(tenant.orgId(), pageable), ImportJobSummary::of);
    }

    /** Sweeps previews the admin never confirmed, dropping their staged PII. Runs context-free (RLS bypass). */
    @Transactional
    public int purgeStalePreviews(LocalDateTime cutoff) {
        List<ImportJob> stale = jobs.findByStatusAndCreatedAtBefore(ImportStatus.PREVIEWED, cutoff);
        stale.forEach(ImportJob::expire);
        return stale.size();
    }

    private List<ImportRowResult> validate(ImportType type, long orgId, SpreadsheetReader.ParsedSheet sheet) {
        return switch (type) {
            case STAFF -> staffValidator.validate(orgId, sheet);
            case PARENT -> peopleValidator.validateParents(orgId, sheet);
            case STUDENT -> peopleValidator.validateStudents(orgId, sheet);
        };
    }

    private ImportJob require(long jobId) {
        return jobs.findByIdAndOrganizationId(jobId, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("ImportJob", jobId));
    }

    private ImportCounts tally(List<ImportRowResult> rows) {
        int valid = 0;
        int invalid = 0;
        int duplicate = 0;
        for (ImportRowResult row : rows) {
            switch (row.status()) {
                case VALID -> valid++;
                case INVALID -> invalid++;
                case DUPLICATE -> duplicate++;
            }
        }
        return new ImportCounts(rows.size(), valid, invalid, duplicate);
    }

    private List<ImportRowResult> readStaged(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        return objectMapper.readValue(json,
                objectMapper.getTypeFactory().constructCollectionType(List.class, ImportRowResult.class));
    }

    private static String sanitizeFilename(String name) {
        if (name == null || name.isBlank()) {
            return "upload";
        }
        String base = name.replaceAll(".*[/\\\\]", "").trim(); // strip any path component
        base = base.isBlank() ? "upload" : base;
        return base.length() > 255 ? base.substring(0, 255) : base;
    }
}
