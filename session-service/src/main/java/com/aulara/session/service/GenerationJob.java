package com.aulara.session.service;

import com.aulara.common.observability.JobRunRecorder;
import com.aulara.session.dto.response.GenerationRunSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The nightly generator (Phase 22) — the plan's second real scheduled job. Materializes every org's
 * horizon, isolated per org so one org's failure never blocks the rest, and logs a per-org run summary
 * (created / skipped-holiday / conflict) as the ops view of scheduling health. Idempotent: overlapping or
 * repeated runs create no duplicates (the ledger UNIQUE is the lock).
 */
@Component
public class GenerationJob {

    private static final Logger log = LoggerFactory.getLogger(GenerationJob.class);

    private final GenerationService generation;
    private final JobRunRecorder jobRuns;

    public GenerationJob(GenerationService generation, JobRunRecorder jobRuns) {
        this.generation = generation;
        this.jobRuns = jobRuns;
    }

    @Scheduled(cron = "${aulara.generation.cron:0 30 2 * * *}")
    @SchedulerLock(name = "session.generation", lockAtLeastFor = "PT5M")
    public void run() {
        jobRuns.record("session-generation", () -> {
            log.info("scheduled generation run starting");
            List<GenerationRunSummary> summaries = generation.generateAll();
            int created = summaries.stream().mapToInt(GenerationRunSummary::created).sum();
            log.info("scheduled generation run complete: {} orgs, {} sessions created", summaries.size(), created);
        });
    }
}
