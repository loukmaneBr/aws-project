package com.aulara.common.observability;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Makes every scheduled job answer one operational question — <i>did the nightly job run, and did it
 * succeed?</i> — in two forms at once (BUILD_PLAN_V3 Phase 27 PR-C):
 *
 * <ul>
 *   <li><b>Queryable</b>: one row per run in the per-service {@code job_runs} table (job, scope, start,
 *       finish, outcome, detail) — the ops view, and the audit of "it ran".</li>
 *   <li><b>Alertable</b>: Micrometer meters — a {@code aulara.job.runs{job,outcome}} counter, a
 *       {@code aulara.job.duration{job}} timer, and a {@code aulara.job.last.success.seconds{job}} gauge
 *       whose staleness is exactly "the nightly job is late/missed".</li>
 * </ul>
 *
 * <p>Wrap a job body in {@link #record}: it times the run, writes the row, updates the meters, and — on
 * failure — records {@code FAILED} then rethrows, so the scheduler still logs the error and the row and
 * the failure counter both reflect reality. The row write is best-effort (a job must not fail because
 * its bookkeeping insert did), so a bookkeeping error is logged, not propagated.
 */
public class JobRunRecorder {

    private static final Logger log = LoggerFactory.getLogger(JobRunRecorder.class);

    private static final String INSERT = """
            INSERT INTO job_runs (job, scope, started_at, finished_at, outcome, detail)
            VALUES (?, ?, ?, ?, ?, ?)""";

    /** Whole-org-set jobs report this scope; per-org jobs can name the org instead. */
    public static final String SCOPE_ALL = "ALL";

    private final JdbcTemplate jdbc;
    private final MeterRegistry meters;
    private final ConcurrentHashMap<String, AtomicLong> lastSuccess = new ConcurrentHashMap<>();

    public JobRunRecorder(DataSource dataSource, MeterRegistry meters) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.meters = meters;
    }

    /** Records a void job over the whole org set. */
    public void record(String job, Runnable body) {
        record(job, SCOPE_ALL, () -> {
            body.run();
            return null;
        });
    }

    /** Records a job that returns a value; the value's {@code toString} is stored as the run detail. */
    public <T> T record(String job, String scope, Supplier<T> body) {
        Instant start = Instant.now();
        String outcome = "SUCCESS";
        String detail = null;
        try {
            T result = body.get();
            detail = result == null ? null : String.valueOf(result);
            return result;
        } catch (RuntimeException failure) {
            outcome = "FAILED";
            detail = failure.toString();
            throw failure;
        } finally {
            Instant end = Instant.now();
            writeRow(job, scope, start, end, outcome, detail);
            meters.counter("aulara.job.runs", "job", job, "outcome", outcome).increment();
            Timer.builder("aulara.job.duration").tag("job", job).register(meters)
                    .record(Duration.between(start, end));
            if ("SUCCESS".equals(outcome)) {
                lastSuccessGauge(job).set(end.getEpochSecond());
            }
        }
    }

    private void writeRow(String job, String scope, Instant start, Instant end, String outcome, String detail) {
        try {
            jdbc.update(INSERT, job, scope, Timestamp.from(start), Timestamp.from(end), outcome,
                    detail == null ? null : detail.substring(0, Math.min(detail.length(), 1000)));
        } catch (RuntimeException bookkeepingFailed) {
            // Never let the job's own accounting sink the job. The meters still fired.
            log.warn("job_runs insert failed for job {} ({}): {}", job, outcome, bookkeepingFailed.toString());
        }
    }

    /** Epoch-seconds of the last successful run — a gauge whose age is the job's lateness. */
    private AtomicLong lastSuccessGauge(String job) {
        return lastSuccess.computeIfAbsent(job, j -> {
            AtomicLong holder = new AtomicLong();
            meters.gauge("aulara.job.last.success.seconds", io.micrometer.core.instrument.Tags.of("job", j),
                    holder, AtomicLong::get);
            return holder;
        });
    }
}
