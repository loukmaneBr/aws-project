# Real Email Dispatch (BUILD_PLAN_V3 Phase 24)

Notifications finally leave the app. The in-app bell stays the **source of truth** — every notice is
persisted as a bell row first, exactly as before — and email is a channel that **fans out from it**.
The logging stub is retained as the dev/test channel; a flag turns on the real provider. This is
notification-service only; nothing upstream changed (the `NotificationSender` seam paid off).

## The pipeline

```
event consumer → notifyAll → persist bell row (source of truth)
                                  │
                                  ▼  NotificationSender.dispatch(...)
                    record IN_APP=SENT, EMAIL=PENDING, save
                                  │
                                  ▼  enqueue EmailDispatchTask(notificationId)
                     notification.dispatch.email  (internal work queue)
                                  │
                                  ▼  EmailDispatchListener
              resolve address + org name → render FR template → provider.send
                                  │
                        SENT  ·  FAILED(+reason)  ·  SKIPPED
```

- **The queue is the buffer.** Dispatch is asynchronous over an internal queue so a **provider outage
  never blocks the event consumers** — the bell is already delivered; only the email waits. This is
  the council's resilience rule.
- **Retry → DLQ.** The listener's failure is retried (the service-wide listener-retry policy); on
  exhaustion the task is rejected and dead-letters — the queue carries the shared DLX arguments — into
  the single parking `tutoring.events.dlq`. A permanently undeliverable email is an **audit row**,
  never an infinite loop.
- **Idempotent.** A redelivery after a successful send is a no-op (the EMAIL status is already SENT);
  the task carries only the id, so it can never send stale content.

## Send status (Mongo subdocument)

Each notification row carries a per-channel `sendStatuses` list — `{channel, state, attempts,
lastError, sentAt}`. `IN_APP` is recorded SENT (persisting the row *is* its delivery); `EMAIL` walks
`PENDING → SENT | FAILED | SKIPPED`. **SKIPPED is visible, never silent** — a recipient with no
address is a recorded skip, not a swallowed send. Status is exposed on notification reads for
**staff/ops only** — parents and students never see delivery internals.

## Recipient resolution

The recipient ids reaching `notifyAll` are already the right humans (a minor's guardians, an adult
themselves — resolved upstream). The listener resolves each recipient's **email from the user record**
(user-service, this service's one deliberate outbound dependency). An **unknown** user (404) or one
with **no address** → SKIPPED; a transient user-service failure propagates so the task retries rather
than skipping.

## Templating — FR-first

One layout wraps every message: the **organization's display name in the header** (from a local
`organizations_ref` read-model kept current by `organization.*` events — no synchronous control-plane
call), an FR greeting, the content, an optional CTA button, and an FR footer naming the org.
Per-type **subject prefixes** ("Alerte :", "Rappel :", "Information :") and the token-email copy live
in `email-templates_fr.properties`. Adding `email-templates_ar.properties` / `_en.properties` is the
whole of localization — **the seam is here; AR/EN content is deferred**. Every interpolated value is
HTML-escaped (UTF-8, so accented FR text stays literal) — template-injection prevention.

## The mandatory-channel floor

Preferences gain `inAppEnabled`. The in-app bell is the **minimum channel for safety alerts** and
**cannot be turned off** — the preference write rejects `inAppEnabled=false` with `400`. Push and
email remain freely toggleable (turning both off still leaves the bell). This is the council's rule
that a minor's guardian can never be dropped below one active channel.

## Verification & password-reset capability

The same renderer + provider adapter back **token emails** — email verification (for Phase 25 signup)
and password reset (R1-A) — rendered from FR templates with the tokenized action link. Exposed as a
service-to-service seam under `/internal/email/**` (not gateway-routed; trusted-network only), present
only when email is enabled. These are interactive, so they send **synchronously** (the caller waits on
the outcome) rather than through the bell queue.

## Configuration

Off by default — the logging stub stays the dev/test channel. Enable per environment via
config-server; the concrete provider (Open Decision 5) is a **config choice**, because the adapter
speaks the common `{from, to, subject, html}` JSON shape shared by Resend/Postmark/SendGrid-style APIs.

| Property (`aulara.email.*`) | Env | Meaning |
|---|---|---|
| `enabled` | `EMAIL_ENABLED` | `false` = log mode (default); `true` = real pipeline |
| `provider-base-url` | `EMAIL_PROVIDER_BASE_URL` | provider API origin |
| `send-path` | `EMAIL_SEND_PATH` | send endpoint path (default `/emails`) |
| `api-key` | `EMAIL_API_KEY` | bearer credential (env → secret store at Phase 28) |
| `from-address` | `EMAIL_FROM_ADDRESS` | platform sender identity |
| `from-name` | `EMAIL_FROM_NAME` | sender display name |

The address is **masked in logs** (`j***@example.com`) — no PII in the log stream.

## Deliverability runbook

Deliverability fails *silently* (spam-foldering) if the sending domain isn't authenticated. Before
enabling real send for a domain, publish these DNS records for the sending (sub)domain and verify them
with the provider's domain check:

- **SPF** — a `TXT` record authorizing the provider's sending hosts, e.g.
  `v=spf1 include:<provider-spf-domain> -all`. One SPF record per domain; merge includes, don't stack.
- **DKIM** — the provider issues a key; publish the given `CNAME`/`TXT` selector record(s) so the
  provider signs outbound mail and receivers can verify it.
- **DMARC** — a `_dmarc` `TXT` record, e.g. `v=DMARC1; p=none; rua=mailto:dmarc@<domain>` to start in
  monitoring, tightening to `p=quarantine`/`p=reject` once SPF+DKIM align cleanly.
- **Warm-up** — a fresh domain/IP has no reputation. Ramp volume gradually (start low, increase daily)
  and keep early sends to engaged recipients; a cold blast to a large list is a spam-folder sentence.

DNS execution and the secret store live in **Phase 28/30**; this runbook is what those phases run.

## Observability

The listener logs dispatch outcomes; failure-rate and **DLQ depth** are the health signals (a rising
DLQ = the provider or a domain is broken). Per-org send volume is logged as the seed for future credit
metering. Alert wiring is Phase 28.

## Out of scope (by design)

SMS / FCM / WhatsApp (P2 — the `NotificationSender` port and the `Channel`/`SendStatus` model are
already shaped for them), campaign scheduling, and per-org custom SMTP (platform sender identity
first; per-org *display* name only).
