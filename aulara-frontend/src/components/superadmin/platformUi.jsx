import { Badge } from '@/components/ui/Badge';
import { useI18n } from '@/hooks/useI18n';

/** The school lifecycle (Organization.status) as the API names it → badge tone + label. */
const SCHOOL_TONE = { ACTIVE: 'success', TRIAL: 'info', PAST_DUE: 'warning', SUSPENDED: 'danger', ARCHIVED: 'neutral', PENDING_VERIFICATION: 'warning' };

export function SchoolStatusBadge({ status }) {
  const { t } = useI18n();
  const labels = {
    ACTIVE: t('school.status.active', 'Active'),
    TRIAL: t('school.status.trial', 'Trial'),
    PAST_DUE: t('school.status.pastDue', 'Past due'),
    SUSPENDED: t('school.status.suspended', 'Suspended'),
    ARCHIVED: t('school.status.archived', 'Archived'),
    PENDING_VERIFICATION: t('school.status.pending', 'Awaiting signup'),
  };
  return (
    <Badge tone={SCHOOL_TONE[status] ?? 'neutral'} dot>
      {labels[status] ?? status}
    </Badge>
  );
}

/** The school's commercial subscription status. */
const SUB_TONE = { TRIALING: 'info', ACTIVE: 'success', PAST_DUE: 'warning', SUSPENDED: 'danger', CANCELLED: 'neutral' };

export function SubscriptionBadge({ status }) {
  const { t } = useI18n();
  if (!status) return <span className="text-slate-400">—</span>;
  const labels = {
    TRIALING: t('sub.status.trialing', 'Trialing'),
    ACTIVE: t('sub.status.active', 'Active'),
    PAST_DUE: t('sub.status.pastDue', 'Past due'),
    SUSPENDED: t('sub.status.suspended', 'Suspended'),
    CANCELLED: t('sub.status.cancelled', 'Cancelled'),
  };
  return (
    <Badge tone={SUB_TONE[status] ?? 'neutral'} dot>
      {labels[status] ?? status}
    </Badge>
  );
}

/**
 * A platform audit action ("PATCH organizations/{organizationId}/slug") in words an operator reads, or null for one we
 * do not know (the raw action is then shown as it is). The action is "METHOD path-template", so the tail decides.
 */
/** What an alert from `GET /api/platform/stats` says, in the reader's language (the server's own sentence is English only). */
export function alertText(alert, t) {
  return (
    {
      TRIAL_ENDING: alert.message,
      PAST_DUE: t('alert.pastDue', 'Subscription is past due'),
      SUSPENDED: t('alert.suspended', 'School is suspended'),
      SIGNUP_REVIEW: t('alert.signupReview', 'Signup waiting for review'),
      OFFBOARDING: t('alert.offboarding', 'Owner asked to leave; confirm to archive'),
    }[alert.kind] ?? alert.message
  );
}

export function auditActionLabel(action, t) {
  const V = String.raw`\{[^}]+\}`; // a path variable, whatever the controller named it
  const rules = [
    [/^POST organizations$/, t('audit.act.schoolCreated', 'School created')],
    [new RegExp(`^POST organizations/${V}/owner$`), t('audit.act.ownerAdded', 'Owner added')],
    [new RegExp(`^PATCH organizations/${V}$`), t('audit.act.profileEdited', 'Profile or branding edited')],
    [new RegExp(`^PATCH organizations/${V}/slug$`), t('audit.act.slugChanged', 'Slug changed')],
    [new RegExp(`^PATCH organizations/${V}/status$`), t('audit.act.statusChanged', 'Status changed')],
    [new RegExp(`^PATCH organizations/${V}/directory$`), t('audit.act.directoryChanged', 'Directory listing changed')],
    [new RegExp(`^(PUT|POST|DELETE) organizations/${V}/(logo|cover|gallery)`), t('audit.act.imageChanged', 'Logo, cover or photo changed')],
    [new RegExp(`^PUT organizations/${V}/subscription/band$`), t('audit.act.planChanged', 'Plan changed')],
    [new RegExp(`^PUT organizations/${V}/subscription/interval$`), t('audit.act.cadenceChanged', 'Billing cadence changed')],
    [new RegExp(`^POST organizations/${V}/subscription/intro-price$`), t('audit.act.introSet', 'Introductory price set')],
    [new RegExp(`^POST organizations/${V}/subscription/suspend$`), t('audit.act.subSuspended', 'Subscription suspended')],
    [new RegExp(`^POST organizations/${V}/subscription/restore$`), t('audit.act.subRestored', 'Access restored')],
    [new RegExp(`^POST organizations/${V}/subscription/cancel$`), t('audit.act.subCancelled', 'Subscription cancelled')],
    [new RegExp(`^POST organizations/${V}/invoices$`), t('audit.act.invoiceDrafted', 'Invoice drafted')],
    [new RegExp(`^POST organizations/${V}/invoices/${V}/issue$`), t('audit.act.invoiceIssued', 'Invoice issued')],
    [new RegExp(`^POST organizations/${V}/invoices/${V}/pay$`), t('audit.act.invoicePaid', 'Invoice marked as paid')],
    [new RegExp(`^POST organizations/${V}/invoices/${V}/void$`), t('audit.act.invoiceVoided', 'Invoice voided')],
    [new RegExp(`^POST organizations/${V}/offboard/confirm$`), t('audit.act.offboardConfirmed', 'Offboarding confirmed')],
    [new RegExp(`^POST organizations/${V}/purge$`), t('audit.act.purged', 'School purged')],
    [new RegExp(`^POST signups/${V}/verify$`), t('audit.act.signupVerified', 'Signup email vouched for')],
    [new RegExp(`^POST signups/${V}/approve$`), t('audit.act.signupApproved', 'Signup approved')],
    [new RegExp(`^POST signups/${V}/reject$`), t('audit.act.signupRejected', 'Signup rejected')],
    [/^POST notices$/, t('audit.act.noticeSent', 'Notice sent to schools')],
    [new RegExp(`^POST plans/${V}/bands$`), t('audit.act.bandCreated', 'Plan band created')],
    [new RegExp(`^PATCH plans/bands/${V}$`), t('audit.act.bandEdited', 'Plan band edited')],
    [new RegExp(`^POST plans/bands/${V}/retire$`), t('audit.act.bandRetired', 'Plan band retired')],
    [new RegExp(`^POST plans/bands/${V}/default$`), t('audit.act.bandDefault', 'Default plan band changed')],
  ];
  const hit = rules.find(([pattern]) => pattern.test(action ?? ''));
  return hit ? hit[1] : null;
}

/** "HTTP 200" / "note (HTTP 400)" → what the operator cares about: done, or refused (and why, when there is a note). */
export function auditSummaryText(summary, t) {
  if (!summary) return '—';
  const bare = summary.match(/^HTTP (\d{3})$/);
  const noted = summary.match(/^(.*?)\s*\(HTTP (\d{3})\)$/);
  const [note, code] = bare ? ['', bare[1]] : noted ? [noted[1], noted[2]] : [summary, '200'];
  const refused = Number(code) >= 400 ? t('audit.refused', 'Refused ({code})', { code }) : '';
  if (!note) return refused || t('audit.done', 'Done');
  return refused ? `${note} — ${refused}` : note;
}

/** "12 / 50" — a used/allowed pair where either side may be unknown (the API omits what it could not read). */
export function UsedOfAllowed({ used, allowed }) {
  const { formatNumber } = useI18n();
  const left = used === null || used === undefined ? '—' : formatNumber(used);
  const right = allowed === null || allowed === undefined ? '∞' : formatNumber(allowed);
  return (
    <span dir="ltr" className="tabular-nums">
      {left} / {right}
    </span>
  );
}

/** Progress tone for a limit: calm under 80 %, warning to 100 %, danger over. */
export function limitTone(used, allowed) {
  if (!allowed || used === null || used === undefined) return 'lime';
  const ratio = used / allowed;
  return ratio > 1 ? 'danger' : ratio >= 0.8 ? 'warning' : 'lime';
}
