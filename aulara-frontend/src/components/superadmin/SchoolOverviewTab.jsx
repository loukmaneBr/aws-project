import { Building, CalendarClock, GraduationCap, Mail, UserRound, Users } from 'lucide-react';
import { limitTone, SubscriptionBadge, UsedOfAllowed } from '@/components/superadmin/platformUi';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { ProgressBar } from '@/components/ui/ProgressBar';
import { useI18n } from '@/hooks/useI18n';

function Fact({ label, children }) {
  return (
    <div className="flex items-start justify-between gap-4 border-b border-slate-100 py-2.5 last:border-0">
      <dt className="text-sm text-slate-500">{label}</dt>
      <dd className="min-w-0 text-end text-sm font-medium text-slate-900">{children ?? '—'}</dd>
    </div>
  );
}

export function LimitRow({ icon: Icon, label, used, allowed }) {
  const { t } = useI18n();
  const known = used !== null && used !== undefined;
  return (
    <div>
      <div className="mb-1.5 flex items-center justify-between gap-3 text-sm">
        <span className="inline-flex items-center gap-2 text-slate-700">
          <Icon className="h-4 w-4 text-slate-400" aria-hidden="true" />
          {label}
        </span>
        <UsedOfAllowed used={used} allowed={allowed} />
      </div>
      {known && allowed ? (
        <ProgressBar value={used} max={allowed} tone={limitTone(used, allowed)} label={label} />
      ) : (
        <p className="text-xs text-slate-400">{known ? t('school.noLimit', 'No limit on this plan.') : t('school.countUnknown', 'The count is unavailable right now.')}</p>
      )}
    </div>
  );
}

/** PA-07 / PA-15 / PA-22: the school on one screen. Read-only; every change lives in the other tabs. */
export function SchoolOverviewTab({ overview, onOpenTab }) {
  const { t, formatDate, formatDateTime } = useI18n();
  const { organization: org, subscription: sub, usage, owner, lifecycle, recentActivity } = overview;

  return (
    <div className="grid gap-6 lg:grid-cols-3">
      <Card className="lg:col-span-2">
        <CardHeader title={t('school.identity', 'Identity')} />
        <dl>
          <Fact label={t('school.slug', 'Slug')}>
            <span dir="ltr">{org.slug}</span>
          </Fact>
          <Fact label={t('school.timezone', 'Time zone')}>
            <span dir="ltr">{org.timezone}</span>
          </Fact>
          <Fact label={t('school.city', 'City')}>{[org.publicCity, org.publicCountry].filter(Boolean).join(', ') || null}</Fact>
          <Fact label={t('school.levels', 'Levels')}>
            {org.levels?.length ? (
              <span className="inline-flex flex-wrap justify-end gap-1.5">
                {org.levels.map((level) => (
                  <Badge key={level} tone="primary">
                    {level}
                  </Badge>
                ))}
              </span>
            ) : null}
          </Fact>
          <Fact label={t('school.branches', 'Branches')}>{org.branches?.map((branch) => branch.name).join(', ')}</Fact>
          <Fact label={t('common.created', 'Created')}>{formatDate(org.createdAt)}</Fact>
          <Fact label={t('school.directory', 'Public directory')}>
            {org.directoryBlocked ? (
              <Badge tone="danger" dot>
                {t('school.directory.blocked', 'Hidden by the platform')}
              </Badge>
            ) : org.publicListed ? (
              <Badge tone="success" dot>
                {org.directoryFeatured ? t('school.directory.featured', 'Listed · featured') : t('school.directory.listed', 'Listed')}
              </Badge>
            ) : (
              <Badge tone="neutral" dot>
                {t('school.directory.private', 'Private')}
              </Badge>
            )}
          </Fact>
        </dl>
      </Card>

      <Card>
        <CardHeader
          title={t('school.owner', 'Owner')}
          action={
            <Button variant="ghost" size="sm" onClick={() => onOpenTab('lifecycle')}>
              {t('common.manage', 'Manage')}
            </Button>
          }
        />
        {owner ? (
          <div className="space-y-2 text-sm">
            <p className="flex items-center gap-2 font-medium text-slate-900">
              <UserRound className="h-4 w-4 text-slate-400" aria-hidden="true" />
              {owner.name}
            </p>
            <p className="flex items-center gap-2 text-slate-600" dir="ltr">
              <Mail className="h-4 w-4 text-slate-400" aria-hidden="true" />
              {owner.email}
            </p>
            <Badge tone={owner.active ? 'success' : 'warning'} dot>
              {owner.active ? t('status.active', 'Active') : t('status.inactive', 'Inactive')}
            </Badge>
          </div>
        ) : (
          <p className="text-sm text-slate-500">{t('school.noOwner', 'No owner information is available.')}</p>
        )}
      </Card>

      <Card className="lg:col-span-2">
        <CardHeader
          title={t('school.usage', 'Usage against the plan')}
          description={sub ? t('school.usageHint', 'Plan {band}', { band: usage.bandCode ?? '—' }) : undefined}
          action={
            <Button variant="ghost" size="sm" onClick={() => onOpenTab('billing')}>
              {t('school.changePlan', 'Change plan')}
            </Button>
          }
        />
        <div className="grid gap-5 sm:grid-cols-2">
          <LimitRow icon={GraduationCap} label={t('school.studentsEnrolled', 'Enrolled students')} used={usage.studentsUsed} allowed={usage.studentsAllowed} />
          <LimitRow icon={UserRound} label={t('school.teachers', 'Teachers')} used={usage.teachersUsed} allowed={usage.teachersAllowed} />
        </div>
        <p className="mt-4 flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-slate-500">
          <span className="inline-flex items-center gap-1.5">
            <Users className="h-3.5 w-3.5" aria-hidden="true" />
            {t('school.usersTotal', '{count} active users', { count: usage.usersTotal ?? '—' })}
          </span>
          <span>{t('school.parentsCount', '{count} parents', { count: usage.parents ?? '—' })}</span>
          <span>{t('school.staffCount', '{count} admins & staff', { count: usage.staff ?? '—' })}</span>
        </p>
      </Card>

      <Card>
        <CardHeader title={t('school.subscription', 'Subscription')} />
        {sub ? (
          <dl>
            <Fact label={t('common.status', 'Status')}>
              <SubscriptionBadge status={sub.status} />
            </Fact>
            <Fact label={t('school.billingInterval', 'Billing')}>{sub.billingInterval === 'ANNUAL' ? t('billing.annual', 'Annual') : t('billing.monthly', 'Monthly')}</Fact>
            {sub.status === 'TRIALING' && <Fact label={t('school.trialEnds', 'Trial ends')}>{sub.trialEndsAt ? formatDate(sub.trialEndsAt) : null}</Fact>}
            <Fact label={t('school.periodEnd', 'Current period ends')}>{sub.periodEnd ? formatDate(sub.periodEnd) : null}</Fact>
          </dl>
        ) : (
          <p className="text-sm text-slate-500">{t('school.noSubscription', 'This school has no subscription yet.')}</p>
        )}
      </Card>

      <Card className="lg:col-span-3">
        <CardHeader
          title={t('school.recent', 'Recent platform activity')}
          action={
            <Button variant="ghost" size="sm" onClick={() => onOpenTab('activity')}>
              {t('common.viewAll', 'View all')}
            </Button>
          }
        />
        {recentActivity.length === 0 ? (
          <p className="text-sm text-slate-500">{t('school.noActivity', 'Nothing has been done to this school by the platform yet.')}</p>
        ) : (
          <ol className="space-y-3">
            {recentActivity.map((entry) => (
              <li key={entry.id} className="flex items-start gap-3 text-sm">
                <CalendarClock className="mt-0.5 h-4 w-4 shrink-0 text-slate-400" aria-hidden="true" />
                <div className="min-w-0">
                  <p className="font-medium text-slate-800">
                    <span dir="ltr">{entry.action}</span>
                  </p>
                  <p className="text-slate-500">
                    {entry.summary} · {entry.actor} · {formatDateTime(entry.occurredAt)}
                  </p>
                </div>
              </li>
            ))}
          </ol>
        )}
      </Card>
      {lifecycle.offboardRequestedAt && !lifecycle.archivedAt && (
        <Card className="border-warning-200 bg-warning-50 lg:col-span-3 dark:border-warning-500/30 dark:bg-warning-500/10">
          <p className="flex items-center gap-2 text-sm font-medium text-warning-800 dark:text-warning-200">
            <Building className="h-4 w-4" aria-hidden="true" />
            {t('school.offboardingPending', 'The owner asked to leave on {date}. Confirm the request in Lifecycle & support to archive the school.', { date: formatDate(lifecycle.offboardRequestedAt) })}
          </p>
        </Card>
      )}
    </div>
  );
}
