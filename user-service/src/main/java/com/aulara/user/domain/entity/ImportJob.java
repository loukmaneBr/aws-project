package com.aulara.user.domain.entity;

import com.aulara.user.domain.enums.ImportStatus;
import com.aulara.user.domain.enums.ImportType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * The durable record of one bulk-import attempt (import history) and the transient home of its staged,
 * validated rows between preview and confirm. {@code organizationId} is the tenant boundary — every read
 * is org-scoped by the repository AND by RLS. {@code stagedRows} (JSON) holds the parsed rows only while
 * the import is PREVIEWED; it is cleared on commit/fail/expire so uploaded PII is not retained.
 */
@Entity
@Table(name = "import_jobs")
public class ImportJob {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ImportType type;

    @Column(length = 255)
    private String filename;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ImportStatus status;

    @Column(name = "total_rows", nullable = false)
    private int totalRows;

    @Column(name = "valid_rows", nullable = false)
    private int validRows;

    @Column(name = "invalid_rows", nullable = false)
    private int invalidRows;

    @Column(name = "duplicate_rows", nullable = false)
    private int duplicateRows;

    @Column(name = "created_rows", nullable = false)
    private int createdRows;

    @Column(name = "uploaded_by")
    private Long uploadedBy;

    /** JSON array of the validated rows. Present only while PREVIEWED; nulled on commit/fail/expire. */
    @Column(name = "staged_rows")
    private String stagedRows;

    @Column(name = "error_summary", length = 500)
    private String errorSummary;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "committed_at")
    private LocalDateTime committedAt;

    protected ImportJob() {
        // for JPA
    }

    /** A freshly parsed + validated upload, staged and awaiting the admin's confirm. */
    public ImportJob(Long organizationId, ImportType type, String filename, Long uploadedBy,
                     int totalRows, int validRows, int invalidRows, int duplicateRows, String stagedRows) {
        this.organizationId = organizationId;
        this.type = type;
        this.filename = filename;
        this.uploadedBy = uploadedBy;
        this.status = ImportStatus.PREVIEWED;
        this.totalRows = totalRows;
        this.validRows = validRows;
        this.invalidRows = invalidRows;
        this.duplicateRows = duplicateRows;
        this.stagedRows = stagedRows;
        this.createdAt = LocalDateTime.now();
    }

    /** The commit succeeded: record how many were created and drop the staged PII. */
    public void markCommitted(int createdRows) {
        this.status = ImportStatus.COMMITTED;
        this.createdRows = createdRows;
        this.committedAt = LocalDateTime.now();
        this.stagedRows = null;
    }

    /** The commit failed and was rolled back: record a short reason and drop the staged PII. */
    public void markFailed(String reason) {
        this.status = ImportStatus.FAILED;
        this.errorSummary = reason;
        this.stagedRows = null;
    }

    /** A preview the admin never confirmed: expire it and drop the staged PII. */
    public void expire() {
        this.status = ImportStatus.EXPIRED;
        this.stagedRows = null;
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public ImportType getType() {
        return type;
    }

    public String getFilename() {
        return filename;
    }

    public ImportStatus getStatus() {
        return status;
    }

    public int getTotalRows() {
        return totalRows;
    }

    public int getValidRows() {
        return validRows;
    }

    public int getInvalidRows() {
        return invalidRows;
    }

    public int getDuplicateRows() {
        return duplicateRows;
    }

    public int getCreatedRows() {
        return createdRows;
    }

    public Long getUploadedBy() {
        return uploadedBy;
    }

    public String getStagedRows() {
        return stagedRows;
    }

    public String getErrorSummary() {
        return errorSummary;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getCommittedAt() {
        return committedAt;
    }
}
