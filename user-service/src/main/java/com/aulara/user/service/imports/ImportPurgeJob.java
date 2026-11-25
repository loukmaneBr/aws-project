package com.aulara.user.service.imports;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * Sweeps import previews an administrator uploaded but never confirmed. Their staged rows may hold
 * personnel PII, so leaving them indefinitely would retain sensitive data with no purpose (requirement
 * 10): after the window they are marked EXPIRED and their staged rows dropped. Runs with no tenant
 * context — a trusted maintenance sweep across every organization (RLS bypass).
 */
@Component
public class ImportPurgeJob {

    private static final Logger log = LoggerFactory.getLogger(ImportPurgeJob.class);

    private final ImportService imports;
    private final int stalePreviewHours;

    public ImportPurgeJob(ImportService imports,
                          @Value("${aulara.imports.stale-preview-hours:24}") int stalePreviewHours) {
        this.imports = imports;
        this.stalePreviewHours = stalePreviewHours;
    }

    @Scheduled(cron = "${aulara.imports.purge-cron:0 30 3 * * *}")
    public void purge() {
        int expired = imports.purgeStalePreviews(LocalDateTime.now().minusHours(stalePreviewHours));
        if (expired > 0) {
            log.info("expired {} stale import preview(s)", expired);
        }
    }
}
