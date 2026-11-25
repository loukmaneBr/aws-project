# Observability (BUILD_PLAN_V3 Phase 27)

Making the backend diagnosable in production. Phase 27 landed in three focused PRs:

- **PR-A** — structured logs, the correlation id, PII discipline, and the liveness/readiness health
  split.
- **PR-B** — distributed tracing (OpenTelemetry/OTLP) across HTTP and AMQP, and the trace/span ids in
  every log line.
- **PR-C** — Micrometer metrics, `job_runs` visibility, and alert rules + dashboards as config.

The governing rule (the council's): **every signal answers a named operational question.** Anything
that doesn't earn a dashboard line or an alert isn't emitted.

## The log field set

Every service logs with a small, uniform set of fields, so a line names its flow, actor, and tenant.
The canonical MDC keys live in the kernel (`com.aulara.common.observability.LogFields`):

| Field | Source | Meaning |
|---|---|---|
| `correlationId` | `CorrelationIdFilter` / AMQP header | one id per originating request, followed across services |
| `userId` | `IdentityFilter` (from `X-User-Id`) | the acting user |
| `orgId` | `IdentityFilter` (from `X-Org-Id`) | the tenant |
| `service` | `spring.application.name` | which service emitted the line |
| `eventId` | *(PR-B)* | the domain event a consumer line belongs to |

`userId`/`orgId` are populated only when the gateway has injected the trusted identity headers; an
unauthenticated request still carries a `correlationId`.

## Console: readable in dev, JSON in prod

Logging is **profile-gated** (config in `config-repo/application.yml`), using Spring Boot 4's built-in
structured logging — no extra encoder dependency, and the format is collector-agnostic.

- **dev / default** — a human-readable line that includes the correlation id:
  `… WARN [user-service] [b1f2…] c.a.u.service.RefreshTokenService : …`
- **prod** (`SPRING_PROFILES_ACTIVE=prod`) — **ECS JSON** to the console, one object per line, with the
  MDC fields as structured fields and `service.name` from the application name. A log shipper tails
  stdout; nothing writes log files.

```
logging.structured.format.console = ecs   # prod profile only
```

## Correlation id

One id ties a request's log lines together across every hop (seeded from Phase 11, completed here):

- **HTTP** — `X-Correlation-Id`. `CorrelationIdFilter` accepts a valid inbound id (sanitized against a
  strict pattern — a log-injection guard) or generates one, stores it in the MDC, and echoes it on the
  response so a client or a support ticket can quote it. Ordered ahead of auth, so even a `401` carries
  the id.
- **Service → service** — `RestClientCorrelationPostProcessor` attaches the id as an outbound header on
  every `RestClient.Builder`, so a downstream call keeps the same id.
- **Broker** — publishes stamp the `x-correlation-id` AMQP header (`CorrelationMessagePostProcessor`);
  consumers restore it into the MDC for the listener invocation (`CorrelationListenerAdvice`, outside
  retry, so retries keep the id). The id also rides in the event envelope.

The net effect: one `grep <correlationId>` reconstructs a flow across services and the broker.

## PII discipline

Structured logs are shipped and retained, so an email or token in a log outlives the request as a
data-protection leak. The kernel `LogSanitizer` masks personal data before it is logged:

- `maskEmail("jane@example.com")` → `j***@example.com` — enough to correlate a bounce, never enough to
  identify.
- `maskToken(...)` → a short prefix only; refresh/reset/JWT tokens go through this if logged at all.

Applied at the known PII sites (owner bootstrap, email dispatch), proven by `LogSanitizerTest`. The
rule: **no raw emails or tokens in logs** — mask, or log an id instead.

## Health: liveness vs readiness

The single `/actuator/health` is split into Kubernetes-style probes (`probes.enabled=true`):

- **`/actuator/health/liveness`** — *is the process up?* Process-level state only. It **never** gates on
  a dependency: a broker blip must not make an orchestrator kill an otherwise-healthy service.
- **`/actuator/health/readiness`** — *is it safe to route traffic?* Gates on **this service's own
  dependencies**, so a service with an unreachable DB or broker is pulled from rotation until it
  recovers. Compose/deploy health-gates consume readiness.

Each service declares its dependencies in the readiness group (`config-repo/{service}.yml`):

| Service | Readiness gates on (besides `readinessState`) |
|---|---|
| user-service | db, redis, rabbit |
| course / session / payment / subscription / organization | db, rabbit |
| notification-service | mongo, rabbit |
| api-gateway | redis |

Proven on real dependencies by `HealthProbesIntegrationTest` (liveness stays process-only; readiness
reports db + rabbit UP).

**Actuator is not publicly routed.** The gateway proxies only `/api/**` (every route is a `Path=/api/…`
predicate); `/actuator/**` matches no route, so health and, later, metrics endpoints are reachable only
inside the cluster — never through the public edge.

## Distributed tracing (PR-B)

A request is followable as **one trace** across process and broker boundaries. Micrometer Tracing over
the OpenTelemetry SDK (Boot 4's `spring-boot-starter-opentelemetry`) turns the observations Boot already
makes into spans, and propagates the trace context so a flow stays one trace even after it crosses
RabbitMQ.

- **Where spans come from** — HTTP server + client (RestClient) observations, and AMQP publish + consume
  observations. AMQP observation is switched on centrally in the kernel (`AmqpCorrelationBeanPostProcessor`
  enables it on every `RabbitTemplate` and listener factory), so no service repeats the flags.
- **Propagation** — HTTP carries W3C `traceparent`; AMQP carries the trace context in message headers
  (injected on publish, extracted on consume). So an HTTP request that publishes an event, and the
  consumer that handles it, share one trace id — **proven** by `TraceContinuityIntegrationTest` on real
  RabbitMQ: the SERVER, PRODUCER and CONSUMER spans all carry the same trace id.
- **The outbox is a deliberate trace break** — the money/entitlement producers publish from the outbox
  drainer on a scheduled thread, so their publish is a *new* trace (the request's trace ended at commit).
  The event's own id and the correlation id still tie the two together; the trace does not, by design.

### correlationId ↔ traceId

Both ids sit on **every log line** — the kernel `correlationId` (ours, human-quotable, stable across the
whole flow including the async outbox hop) and the `traceId`/`spanId` (the tracing backbone). An operator
greps a log by the correlation id from a support ticket, reads its trace id, and opens the trace. The dev
console pattern shows `[correlationId] [traceId/spanId]`; the prod ECS JSON carries `trace.id`/`span.id`
as fields.

### Sampling & export

- Spans are **always created and propagated** (so trace ids are in every log and the continuity holds),
  but **OTLP export is off by default** — a kernel `EnvironmentPostProcessor` disables trace *and* metric
  OTLP export, so dev runs and the CI suite never dial a collector that isn't there.
- **Production** (config-repo, `prod` profile) turns trace export on and points OTLP at the deploy stack's
  collector (`OTLP_TRACES_ENDPOINT`). Head sampling keeps a tunable fraction of successful traces
  (`TRACING_SAMPLE_PROBABILITY`); **"100% of errors" is a tail-sampling policy at the collector** in Phase
  28 — head sampling here can't retroactively keep a trace that only turned out to be an error at the end.
- OTLP is collector-agnostic; the concrete backend is chosen with the hosting decision in Phase 28.

## Metrics, job runs & alerts (PR-C)

Micrometer meters, each tied to the operational question it answers, exported over OTLP (the same
transport as traces). The auto-instrumented signals come free with actuator — HTTP `http.server.requests`
(p95, error rate), Hikari `hikaricp.connections.*` (pool saturation), JVM/system; these are the custom
ones the kernel adds:

| Meter | Question it answers | Source |
|---|---|---|
| `aulara.job.runs{job,outcome}` counter · `aulara.job.duration{job}` timer · `aulara.job.last.success.seconds{job}` gauge | did the nightly job run, and succeed? | `JobRunRecorder` |
| `aulara.outbox.pending` · `aulara.outbox.oldest.age.seconds` gauges | are money/entitlement events stuck? | `OutboxMetrics` |
| `aulara.events.duplicate.suppressed{consumer}` counter | is the network flapping / are we getting duplicate deliveries? | inbox store |

### job_runs

Every scheduled job is wrapped by the kernel `JobRunRecorder`, which makes each run answer its question
**twice**: a queryable row in the per-service `job_runs` table (job, scope, start, finish, outcome,
detail — the ops view, and the audit that it ran) *and* the meters above (the alert). A failure is
recorded `FAILED` then rethrown, so the scheduler still logs it and both the row and the failure counter
reflect reality; the bookkeeping insert is best-effort, so a job never fails because its own accounting
did. The `last.success.seconds` gauge's staleness is exactly "the nightly job is late" — the lateness
alert. Adopted across all seven business jobs: refresh-token purge (user), subscription recompute
(subscription), session generation (session), and usage-reconciliation / trial-sweep / offboarding-purge
/ never-activated-purge (organization).

### Export

Meters export over OTLP, gated exactly like traces: **off by default** (kernel `EnvironmentPostProcessor`)
so dev and CI never dial a collector, **on in prod** (config-repo) at `OTLP_METRICS_ENDPOINT`. The
`/actuator/metrics` endpoint is exposed for internal inspection but, like all actuator, is never
gateway-routed.

### Alerts & dashboards, as config

`monitoring/alerts.yml` is the rule set — service down, outbox oldest-age > 10m, outbox backlog, nightly
job missed (> 26h) / failing, duplicate-delivery storm, DB pool > 90%, HTTP 5xx > 5%. The council's rule
is encoded literally: **every rule carries a `runbook` annotation naming the action** — anything without
an action is a dashboard line, not an alert. `monitoring/dashboards/aulara-overview.json` is the
starting-point golden-signals + money/job board. Both wire to the live stack and get tuned against real
data in Phase 28.

### Deferred (documented, not dropped)

- **DLQ depth** ("is anything dying?") is best read broker-side; it arrives with the RabbitMQ exporter in
  Phase 28. Until then a poison message is visible as a `FAILED` email send-status (Phase 24) and a
  parked DLQ message.
- **Dispatch-failure and gate-rejection counters** are high-value but each needs a single-site meter
  injection; deferred as a small follow-up. Dispatch failures already surface via send-status; gate
  rejections via the HTTP 4xx rate and the audit trail.

---

**Phase 27 is complete**: JSON logs + correlation + PII masking (PR-A), end-to-end tracing (PR-B), and
the metric set + `job_runs` + alerts/dashboards (PR-C). The backend is born observable ahead of staging
(Phase 28).
