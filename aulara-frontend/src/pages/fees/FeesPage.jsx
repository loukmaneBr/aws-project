import { useEffect, useState } from 'react';
import { ChevronLeft, ChevronRight, CreditCard, Plus, Receipt, Search, UserPlus, Users } from 'lucide-react';
import { chargeApi } from '@/api/chargeApi';
import { financeApi } from '@/api/financeApi';
import { paymentApi } from '@/api/paymentApi';
import { receivablesApi } from '@/api/receivablesApi';
import { subscriptionApi } from '@/api/subscriptionApi';
import { userAdminApi } from '@/api/userAdminApi';
import { userLookupApi } from '@/api/userLookupApi';
import { AllocateModal } from '@/components/fees/AllocateModal';
import { ChargeRow } from '@/components/fees/ChargeRow';
import { FinanceSummary } from '@/components/fees/FinanceSummary';
import { ChargesTable } from '@/components/fees/ChargesTable';
import { InstallmentPlanModal } from '@/components/fees/InstallmentPlanModal';
import { PaymentsTable } from '@/components/fees/PaymentsTable';
import { ReceiptDialog } from '@/components/fees/ReceiptDialog';
import { UserFormModal } from '@/components/people/UserFormModal';
import { StudentPlan } from '@/components/fees/StudentPlan';
import { chargeTypeLabels, monthOf, monthRange, paymentMethodLabels } from '@/components/fees/labels';
import { plansOfStudent, useCourseNames, useUserNames } from '@/components/plans/lookups';
import { planStatusLabel, planTypeLabel } from '@/components/plans/labels';
import { Avatar } from '@/components/ui/Avatar';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Input, Select } from '@/components/ui/Input';
import { Modal } from '@/components/ui/Modal';
import { PageHeader } from '@/components/ui/PageHeader';
import { Skeleton } from '@/components/ui/Skeleton';
import { Tabs } from '@/components/ui/Tabs';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';
import { todayISO } from '@/utils/dates';
import { hasCapability, isAdminLevel } from '@/utils/permissions';
import { useSchoolCurrency } from '@/hooks/useSchoolCurrency';

/**
 * Real receivables (payment-service): a Charge is what's owed, a Payment is money received against a subscription,
 * a balance is always derived (charges − allocations), never stored. Genuinely different from the old mock
 * "invoice" — this page is built around the real model, not the old one. Voiding a charge, putting a payment on a charge by
 * hand and the finance history are owner/administrator only everywhere (never delegable, even with capabilities on);
 * everything else here needs RECORD_PAYMENT or VIEW_FINANCE, which the route itself doesn't check — this page does, and
 * shows a clear "not available" state rather than inviting a click that would 403.
 */
export default function FeesPage() {
  const { t } = useI18n();
  const { user } = useAuth();
  const isOwnerOrAdmin = isAdminLevel(user);
  const canView = hasCapability(user, 'VIEW_FINANCE');
  const canRecord = hasCapability(user, 'RECORD_PAYMENT');
  const canPlan = hasCapability(user, 'MANAGE_SUBSCRIPTIONS');
  // Renewing a plan and booking a payment against it both go by the plan's id; the server lets a holder of either capability read it.
  const canLookupPlan = isOwnerOrAdmin || canPlan || hasCapability(user, 'RECORD_PAYMENT');
  // Registering a student all the way to a first payment needs three things: enrolling, planning and recording.
  const canRegister = canRecord && canPlan && hasCapability(user, 'MANAGE_ENROLLMENTS');

  const [studentId, setStudentId] = useState(null);
  const [tab, setTab] = useState('debtors');
  const [quickPay, setQuickPay] = useState(false); // the page's own "Record payment" dialog (finds the student itself)
  const [registering, setRegistering] = useState(false); // new student → group → plan → first payment
  const [paid, setPaid] = useState(null); // { payment, name } a payment just recorded from that dialog: its receipt is offered
  const [reloadKey, setReloadKey] = useState(0);
  const toast = useToast();

  // A RECEPTION-preset clerk holds RECORD_PAYMENT but not VIEW_FINANCE — the reverse of "view only". They can
  // record a payment and issue a receipt but can't browse the ledger, debtors list or a student's balance
  // (all VIEW_FINANCE-gated on the backend), so the page must stay reachable for canRecord alone, not require
  // both.
  if (!canView && !canRecord) {
    return (
      <>
        <PageHeader title={t('fees.title', 'Payments')} />
        <Card>
          <EmptyState icon={CreditCard} title={t('fees.noAccess', 'Not available to your account')} description={t('fees.noAccessHint', 'Recording or viewing fees needs the "Record payments" or "See finance figures" capability.')} />
        </Card>
      </>
    );
  }

  const currency = useSchoolCurrency();
  const tabs = [
    ...(canView
      ? [
          { id: 'debtors', label: t('fees.debtors', 'Who owes money'), icon: Users },
          { id: 'charges', label: t('fees.chargesTab', 'Charges'), icon: Receipt },
          { id: 'payments', label: t('fees.paymentsTab', 'Payments'), icon: CreditCard },
        ]
      : []),
  ];

  return (
    <>
      <PageHeader
        title={t('fees.title', 'Payments')}
        actions={
          canRecord && !studentId ? (
            <>
              <Button icon={CreditCard} onClick={() => setQuickPay(true)}>
                {t('fees.recordPayment', 'Record payment')}
              </Button>
              {canRegister && (
                <Button variant="outline" icon={UserPlus} onClick={() => setRegistering(true)}>
                  {t('fees.newStudentPayment', 'New student + payment')}
                </Button>
              )}
            </>
          ) : undefined
        }
        description={isOwnerOrAdmin ? t('fees.subtitleOwner', "What families owe the school and what they have paid. The school's own plan with Aulara is under Billing.") : t('fees.subtitle', "The school's charges, payments and balances.")} />
      {studentId ? (
        <StudentBalance
          studentId={studentId}
          canRecord={canRecord}
          canView={canView}
          canPlan={canPlan}
          canLookupPlan={canLookupPlan}
          isOwnerOrAdmin={isOwnerOrAdmin}
          currency={currency}
          onBack={() => setStudentId(null)}
        />
      ) : (
        <>
          {isOwnerOrAdmin && <FinanceSummary currency={currency} />}
          <Card className="mb-6">
            <StudentSearch onSelect={setStudentId} />
          </Card>
          {tabs.length > 0 && (
            <div key={reloadKey}>
              <Tabs className="mb-4" label={t('fees.title', 'Payments')} value={tabs.some((item) => item.id === tab) ? tab : tabs[0].id} onChange={setTab} tabs={tabs} />
              {tab === 'debtors' && canView && <DebtorsList isOwnerOrAdmin={isOwnerOrAdmin} currency={currency} onSelect={setStudentId} />}
              {tab === 'charges' && canView && <ChargesTable isOwnerOrAdmin={isOwnerOrAdmin} currency={currency} onSelectStudent={setStudentId} />}
              {tab === 'payments' && canView && <PaymentsTab canReceipt={canRecord || canView} isOwnerOrAdmin={isOwnerOrAdmin} currency={currency} />}
            </div>
          )}
        </>
      )}

      {/* The page's own "Record payment": finds the student, picks the plan, records, then offers the receipt (with Print). */}
      <RecordPaymentModal
        open={quickPay}
        isOwnerOrAdmin={isOwnerOrAdmin}
        currency={currency}
        onClose={() => setQuickPay(false)}
        onRecorded={(payment, name) => {
          setQuickPay(false);
          toast.success(t('fees.paymentRecorded', 'Payment recorded.'));
          setPaid({ payment, name });
          setReloadKey((key) => key + 1);
        }}
      />
      <ReceiptDialog open={Boolean(paid)} onClose={() => setPaid(null)} paymentId={paid?.payment.id} confirmIssue studentName={paid?.name} isOwnerOrAdmin={isOwnerOrAdmin} />
      {/* A new student all the way to a first payment: the person, their group, their plan, the payment — resumable if a step fails. */}
      <UserFormModal
        flow
        open={registering}
        person={null}
        campuses={[]}
        onClose={() => setRegistering(false)}
        onSaved={(saved, created, count, extras) => {
          setRegistering(false);
          toast.success(extras?.payment ? t('fees.registeredPaid', '{name} was added, enrolled and the payment was recorded.', { name: saved.name }) : t('users.created', '{name} was added.', { name: saved.name }));
          setReloadKey((key) => key + 1);
        }}
      />
    </>
  );
}

/**
 * One box, either way of finding a student: a bare number opens that id directly (works for anyone, any student,
 * even one withdrawn or never placed in a class); anything else is a debounced name search through the real people
 * search (`/api/users?role=STUDENT`) — owners, administrators, branch managers and front desk may all list students.
 */
function StudentSearch({ onSelect }) {
  const { t } = useI18n();
  const [q, setQ] = useState('');
  const query = q.trim();
  const isId = /^\d+$/.test(query);

  const [results, setResults] = useState(null);
  const [forbidden, setForbidden] = useState(false); // the server lets only staff roles list students (a teacher holding RECORD_PAYMENT may not)
  useEffect(() => {
    if (isId || query.length < 2) {
      setResults(null);
      return undefined;
    }
    const controller = new AbortController();
    const timer = setTimeout(async () => {
      try {
        const page = await userAdminApi.search({ role: 'STUDENT', q: query, size: 8 }, { signal: controller.signal });
        setForbidden(false);
        setResults(page.content);
      } catch (error) {
        if (error?.name === 'AbortError') return;
        setForbidden(Boolean(error?.isForbidden));
        setResults([]);
      }
    }, 250);
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [isId, query]);

  const select = (id, student) => {
    setQ('');
    onSelect(id, student);
  };

  return (
    <div className="relative">
      <div className="relative">
        <Search className="pointer-events-none absolute start-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" aria-hidden="true" />
        <input
          type="search"
          value={q}
          onChange={(event) => setQ(event.target.value)}
          placeholder={t('fees.findStudent', 'Find a student by name or id…')}
          className="block w-full max-w-md rounded-lg border border-slate-300 bg-surface py-2.5 pe-3.5 ps-10 text-sm text-slate-900 shadow-sm placeholder:text-slate-500 focus:border-primary-500 focus:outline-none focus:ring-2 focus:ring-primary-500/30 disabled:opacity-60"
        />
      </div>
      {query.length >= 2 && (
        <ul className="mt-2 max-w-md space-y-1">
          {isId ? (
            <li>
              <button type="button" onClick={() => select(Number(query))} className="flex w-full items-center gap-3 rounded-lg px-3 py-2 text-start text-sm hover:bg-slate-50">
                <Search className="h-4 w-4 shrink-0 text-slate-400" aria-hidden="true" />
                <span className="text-slate-900">{t('fees.openStudentId', 'Open student #{id}', { id: query })}</span>
              </button>
            </li>
          ) : results === null ? (
            <li className="px-2 py-3 text-sm text-slate-500">{t('common.loading', 'Loading')}…</li>
          ) : forbidden ? (
            <li className="px-2 py-3 text-sm text-slate-500">{t('fees.searchNotAllowed', 'Searching for students by name is not available to your account. Type a student number to open one.')}</li>
          ) : results.length === 0 ? (
            <li className="px-2 py-3 text-sm text-slate-500">{t('fees.noStudentResults', 'No matching student.')}</li>
          ) : (
            results.map((student) => (
              <li key={student.id}>
                <button type="button" onClick={() => select(student.id, student)} className="flex w-full items-center gap-3 rounded-lg px-3 py-2 text-start text-sm hover:bg-slate-50">
                  <Avatar name={student.name} size="sm" />
                  <span className="min-w-0">
                    <span className="block truncate font-medium text-slate-900">{student.name}</span>
                    <span className="block truncate text-xs text-slate-500" dir="ltr">
                      {student.email || t('users.noLogin', 'No login — reached through a parent')}
                    </span>
                  </span>
                </button>
              </li>
            ))
          )}
        </ul>
      )}
    </div>
  );
}

const DEBTORS_PAGE = 15;

function DebtorsList({ isOwnerOrAdmin, currency, onSelect }) {
  const { t, formatCurrency, formatNumber } = useI18n();
  const [page, setPage] = useState(0);
  const [minInput, setMinInput] = useState('');
  const [min, setMin] = useState('');
  // Hold the typed minimum for a moment so each keystroke is not a request.
  useEffect(() => {
    const timer = setTimeout(() => {
      setMin(minInput);
      setPage(0);
    }, 400);
    return () => clearTimeout(timer);
  }, [minInput]);
  const debtors = useAsync((signal) => financeApi.debtors({ minOutstanding: min !== '' && Number(min) > 0 ? Number(min) : undefined, page, size: DEBTORS_PAGE, signal }), [page, min]);
  // Names come from People (the detail-by-id lookup), which is owner/administrator only — a branch manager/staff
  // sees the id instead of guessing at a workaround for an endpoint they genuinely cannot call.
  const names = useUserNames(isOwnerOrAdmin ? (debtors.data?.content ?? []).map((row) => row.studentId) : []);
  const pages = debtors.data ? Math.max(1, debtors.data.totalPages) : 1;

  return (
    <Card padded={false}>
      <div className="flex flex-wrap items-end justify-between gap-3 p-4">
        <CardHeader title={t('fees.debtors', 'Who owes money')} />
        <Input type="number" min="0" step="1" label={t('fees.minOwed', 'Owing at least')} value={minInput} onChange={(event) => setMinInput(event.target.value)} wrapperClassName="w-44" />
      </div>
      {debtors.error ? (
        <div className="p-4">
          <ErrorState error={debtors.error} onRetry={debtors.reload} />
        </div>
      ) : debtors.loading && debtors.data === null ? (
        <div className="space-y-3 p-4" aria-busy="true">
          {Array.from({ length: 4 }, (_, index) => (
            <Skeleton key={index} className="h-12 w-full" />
          ))}
        </div>
      ) : (debtors.data?.content ?? []).length === 0 ? (
        <div className="p-4">
          <EmptyState icon={Users} title={t('fees.noDebtors', 'Nobody owes money')} />
        </div>
      ) : (
        <>
          <ul className="divide-y divide-slate-100">
            {debtors.data.content.map((row) => (
              <li key={row.studentId}>
                <button type="button" onClick={() => onSelect(row.studentId)} className="flex w-full items-center justify-between gap-3 px-4 py-3 text-start transition hover:bg-slate-50">
                  <span className="font-medium text-slate-900">{names.data?.get(row.studentId) ?? t('fees.studentId', 'Student #{id}', { id: row.studentId })}</span>
                  <span className="font-semibold text-danger-700 dark:text-danger-300">{formatCurrency(row.outstanding, currency)}</span>
                </button>
              </li>
            ))}
          </ul>
          <div className="flex items-center justify-between gap-3 border-t border-slate-100 px-4 py-3 text-sm text-slate-600">
            <span>{t('fees.debtorCount', '{count} student(s)', { count: formatNumber(debtors.data.totalElements) })}</span>
            <div className="flex items-center gap-2">
              <Button size="sm" variant="outline" icon={ChevronLeft} disabled={page === 0} onClick={() => setPage((current) => current - 1)} aria-label={t('common.previous', 'Previous')} />
              <span>{t('audit.page', 'Page {page} of {pages}', { page: page + 1, pages })}</span>
              <Button size="sm" variant="outline" icon={ChevronRight} disabled={page + 1 >= pages} onClick={() => setPage((current) => current + 1)} aria-label={t('common.next', 'Next')} />
            </div>
          </div>
        </>
      )}
    </Card>
  );
}

/** Payments for one month: the month's total, and the payments themselves (VIEW_FINANCE). */
function PaymentsTab({ canReceipt, isOwnerOrAdmin, currency }) {
  const { t, formatCurrency, formatNumber, formatDate } = useI18n();
  const [month, setMonth] = useState(monthOf(todayISO()));
  const summary = useAsync((signal) => paymentApi.summary({ month, signal }), [month]);
  const range = monthRange(month);
  const monthLabel = formatDate(`${month}-01`, { month: 'long', year: 'numeric' });

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <Input type="month" label={t('fees.period', 'Month')} value={month} max={monthOf(todayISO())} onChange={(event) => event.target.value && setMonth(event.target.value)} wrapperClassName="w-44" />
        {summary.data && (
          <p className="text-sm text-slate-600">
            {t('payments.collectedIn', 'Collected in {month}:', { month: monthLabel })} <span className="font-semibold text-slate-900">{formatCurrency(summary.data.totalCollected, currency)}</span> ·{' '}
            {t('payments.count', '{count} payment(s)', { count: formatNumber(summary.data.paymentCount) })}
          </p>
        )}
      </div>
      <PaymentsTable key={month} from={range.from} to={range.to} showStudent canReceipt={canReceipt} isOwnerOrAdmin={isOwnerOrAdmin} currency={currency} />
    </div>
  );
}

function StudentBalance({ studentId, canRecord, canView, canPlan, canLookupPlan, isOwnerOrAdmin, currency, onBack }) {
  const { t, formatCurrency } = useI18n();
  const toast = useToast();
  const [creating, setCreating] = useState(false);
  const [planning, setPlanning] = useState(false);
  const [paying, setPaying] = useState(false);
  const [voiding, setVoiding] = useState(null);
  const [allocating, setAllocating] = useState(null);
  const [receiptFor, setReceiptFor] = useState(null); // a payment just recorded
  const [paymentsKey, setPaymentsKey] = useState(0);

  const balance = useAsync((signal) => (canView ? receivablesApi.balance(studentId, { signal }) : Promise.resolve(null)), [studentId, canView]);
  const person = useAsync((signal) => (isOwnerOrAdmin ? userLookupApi.getUser(studentId, { signal }).catch(() => null) : Promise.resolve(null)), [studentId, isOwnerOrAdmin]);
  const name = person.data?.name ?? t('fees.studentId', 'Student #{id}', { id: studentId });

  const refresh = () => {
    balance.reload();
    setPaymentsKey((key) => key + 1);
  };
  const confirmVoid = async (reason) => {
    const charge = voiding;
    setVoiding(null);
    try {
      await chargeApi.voidCharge(charge.id, { reason });
      toast.success(t('fees.voided', 'Charge voided.'));
      refresh();
    } catch (error) {
      toast.error(t('fees.voidFailed', 'Could not void this charge.'), error.message);
    }
  };

  const recordActions = canRecord && (
    <div className="flex flex-wrap gap-2">
      <Button variant="outline" size="sm" icon={Plus} onClick={() => setCreating(true)}>
        {t('fees.newCharge', 'New charge')}
      </Button>
      <Button variant="outline" size="sm" icon={Plus} onClick={() => setPlanning(true)}>
        {t('fees.installmentTitle', 'Installment plan')}
      </Button>
      <Button size="sm" icon={CreditCard} onClick={() => setPaying(true)}>
        {t('fees.recordPayment', 'Record payment')}
      </Button>
    </div>
  );

  const modals = (
    <>
      <NewChargeModal open={creating} studentId={studentId} onClose={() => setCreating(false)} onCreated={() => { setCreating(false); toast.success(t('fees.chargeCreated', 'Charge created.')); refresh(); }} />
      <InstallmentPlanModal
        key={`plan-${planning}`}
        open={planning}
        studentId={studentId}
        currency={currency}
        onClose={() => setPlanning(false)}
        onCreated={(created) => {
          setPlanning(false);
          toast.success(t('fees.installmentsCreated', '{count} installments created.', { count: created.length }));
          refresh();
        }}
      />
      <RecordPaymentModal
        open={paying}
        studentId={studentId}
        isOwnerOrAdmin={isOwnerOrAdmin}
        currency={currency}
        onClose={() => setPaying(false)}
        onRecorded={(payment) => {
          setPaying(false);
          toast.success(t('fees.paymentRecorded', 'Payment recorded.'));
          setReceiptFor(payment);
          refresh();
        }}
      />
      <ReceiptDialog open={Boolean(receiptFor)} onClose={() => setReceiptFor(null)} paymentId={receiptFor?.id} confirmIssue studentName={person.data?.name} isOwnerOrAdmin={isOwnerOrAdmin} />
    </>
  );

  // No VIEW_FINANCE: the ledger, balance and debtors list are all closed to this account on the backend — this
  // is the record-only surface (record a payment, raise a charge) with nothing to browse.
  if (!canView) {
    return (
      <div className="space-y-4">
        <Button variant="ghost" size="sm" onClick={onBack}>
          {t('fees.backToDebtors', 'Back')}
        </Button>
        <Card>
          <div className="flex flex-wrap items-start justify-between gap-4">
            <h2 className="text-lg font-semibold text-slate-900">{name}</h2>
            {recordActions}
          </div>
          <p className="mt-2 text-sm text-slate-500">
            {t('fees.balanceHidden', 'You can record charges and payments for this student, but viewing their balance needs the "See finance figures" capability.')}
          </p>
        </Card>
        <StudentPlan studentId={studentId} isOwnerOrAdmin={isOwnerOrAdmin} canManage={canPlan} canLookup={canLookupPlan} currency={currency} />
        {modals}
      </div>
    );
  }

  return (
    <div className="space-y-4">
      <Button variant="ghost" size="sm" onClick={onBack}>
        {t('fees.backToDebtors', 'Back')}
      </Button>

      {balance.error ? (
        <ErrorState error={balance.error} onRetry={balance.reload} />
      ) : balance.loading && balance.data === null ? (
        <div className="space-y-3" aria-busy="true">
          {Array.from({ length: 3 }, (_, index) => (
            <Skeleton key={index} className="h-16 w-full" />
          ))}
        </div>
      ) : (
        <>
          <Card>
            <div className="flex flex-wrap items-start justify-between gap-4">
              <div>
                <h2 className="text-lg font-semibold text-slate-900">{name}</h2>
                <p className="text-sm text-slate-500">{t('fees.netBalance', 'Net balance: {amount}', { amount: formatCurrency(balance.data.netBalance, balance.data.currency ?? currency) })}</p>
              </div>
              {recordActions}
            </div>
            <dl className="mt-4 grid grid-cols-2 gap-3 sm:grid-cols-4">
              <div>
                <dt className="text-xs text-slate-500">{t('fees.payable', 'Total payable')}</dt>
                <dd className="font-semibold text-slate-900">{formatCurrency(balance.data.totalPayable, balance.data.currency ?? currency)}</dd>
              </div>
              <div>
                <dt className="text-xs text-slate-500">{t('fees.paidLabel', 'Total paid')}</dt>
                <dd className="font-semibold text-slate-900">{formatCurrency(balance.data.totalPaid, balance.data.currency ?? currency)}</dd>
              </div>
              <div>
                <dt className="text-xs text-slate-500">{t('fees.outstandingTotal', 'Outstanding')}</dt>
                <dd className="font-semibold text-danger-700 dark:text-danger-300">{formatCurrency(balance.data.outstanding, balance.data.currency ?? currency)}</dd>
              </div>
              <div>
                <dt className="text-xs text-slate-500">{t('fees.credit', 'Credit on account')}</dt>
                <dd className="font-semibold text-success-700 dark:text-success-300">{formatCurrency(balance.data.creditOnAccount, balance.data.currency ?? currency)}</dd>
              </div>
            </dl>
          </Card>

          <StudentPlan studentId={studentId} isOwnerOrAdmin={isOwnerOrAdmin} canManage={canPlan} canLookup={canLookupPlan} currency={balance.data.currency ?? currency} onChanged={refresh} />

          {balance.data.charges.length === 0 ? (
            <Card>
              <EmptyState icon={Receipt} title={t('fees.noCharges', 'No charges yet')} />
            </Card>
          ) : (
            <Card padded={false}>
              <ul className="divide-y divide-slate-100">
                {balance.data.charges.map((charge) => (
                  <ChargeRow
                    key={charge.id}
                    charge={charge}
                    currency={currency}
                    actions={
                      isOwnerOrAdmin && charge.status !== 'VOID' ? (
                        <>
                          {Number(charge.outstanding) > 0 && (
                            <Button size="sm" variant="ghost" onClick={() => setAllocating(charge)}>
                              {t('fees.allocate', 'Apply a payment')}
                            </Button>
                          )}
                          <Button size="sm" variant="ghost" className="text-danger-600 hover:bg-danger-50 dark:text-danger-300" onClick={() => setVoiding(charge)}>
                            {t('fees.voidAction', 'Void')}
                          </Button>
                        </>
                      ) : null
                    }
                  />
                ))}
              </ul>
            </Card>
          )}

          <div>
            <h3 className="mb-2 text-sm font-semibold text-slate-700">{t('fees.paymentsOfStudent', 'Payments')}</h3>
            <PaymentsTable studentId={studentId} canReceipt={canRecord || canView} isOwnerOrAdmin={isOwnerOrAdmin} currency={balance.data.currency ?? currency} reloadKey={paymentsKey} />
          </div>
        </>
      )}

      {modals}
      <VoidChargeDialog charge={voiding} onClose={() => setVoiding(null)} onConfirm={confirmVoid} />
      <AllocateModal key={`allocate-${allocating?.id ?? 'none'}`} open={Boolean(allocating)} charge={allocating} currency={currency} onClose={() => setAllocating(null)} onAllocated={() => { setAllocating(null); toast.success(t('fees.allocated', 'Payment applied to the charge.')); refresh(); }} />
    </div>
  );
}

function VoidChargeDialog({ charge, onClose, onConfirm }) {
  const { t } = useI18n();
  const [reason, setReason] = useState('');
  return (
    <Modal
      open={Boolean(charge)}
      onClose={() => {
        setReason('');
        onClose();
      }}
      title={t('fees.voidTitle', 'Void this charge?')}
      description={t('fees.voidHint', 'This writes a reversal — it never deletes the original record. Say why.')}
      footer={
        <>
          <Button variant="outline" onClick={onClose}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button
            variant="danger"
            disabled={!reason.trim()}
            onClick={() => {
              const r = reason.trim();
              setReason('');
              onConfirm(r);
            }}
          >
            {t('fees.voidAction', 'Void')}
          </Button>
        </>
      }
    >
      <Input label={t('fees.voidReason', 'Reason')} required value={reason} onChange={(event) => setReason(event.target.value)} />
    </Modal>
  );
}

const NEW_CHARGE = () => ({ type: 'TUITION', amount: '', dueDate: todayISO(), discountAmount: '', discountReason: '' });

function NewChargeModal({ open, studentId, onClose, onCreated }) {
  const { t } = useI18n();
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const required = t('form.required', 'This field is required');
  const validate = (v) => ({
    type: v.type ? '' : required,
    amount: Number(v.amount) > 0 ? '' : required,
    dueDate: v.dueDate ? '' : required,
    discountAmount: v.discountAmount !== '' && (Number(v.discountAmount) < 0 || Number(v.discountAmount) > Number(v.amount)) ? t('fees.discountInvalid', 'Between 0 and the amount.') : '',
  });
  const form = useForm(NEW_CHARGE(), validate);
  const close = () => {
    if (busy) return;
    form.reset(NEW_CHARGE());
    setFailure(null);
    onClose();
  };
  const submit = form.handleSubmit(async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      const discount = Number(v.discountAmount) > 0;
      await chargeApi.create({
        studentId,
        type: v.type,
        amount: Number(v.amount),
        dueDate: v.dueDate,
        discountAmount: discount ? Number(v.discountAmount) : undefined,
        discountReason: discount && v.discountReason.trim() ? v.discountReason.trim() : undefined,
      });
      form.reset(NEW_CHARGE());
      onCreated();
    } catch (error) {
      setFailure(error);
    } finally {
      setBusy(false);
    }
  });
  return (
    <Modal
      open={open}
      onClose={close}
      title={t('fees.newCharge', 'New charge')}
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="new-charge-form" loading={busy}>
            {t('fees.newCharge', 'New charge')}
          </Button>
        </>
      }
    >
      <form id="new-charge-form" onSubmit={submit} noValidate className="space-y-4">
        {failure && !failure.fieldErrors?.length && (
          <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            {failure.message}
          </p>
        )}
        <Select label={t('fees.chargeType', 'Type')} required {...form.bind('type')} options={Object.entries(chargeTypeLabels(t)).map(([value, label]) => ({ value, label }))} />
        <Input label={t('fees.amount', 'Amount')} type="number" step="0.01" min="0.01" required {...form.bind('amount')} error={form.errors.amount} />
        <Input label={t('fees.dueDate', 'Due date')} type="date" required {...form.bind('dueDate')} error={form.errors.dueDate} />
        <div className="grid gap-4 sm:grid-cols-2">
          <Input label={t('fees.discount', 'Discount (optional)')} type="number" step="0.01" min="0" {...form.bind('discountAmount')} error={form.errors.discountAmount} />
          <Input label={t('fees.discountWhy', 'Reason for the discount')} {...form.bind('discountReason')} disabled={!(Number(form.values.discountAmount) > 0)} />
        </div>
      </form>
    </Modal>
  );
}

/**
 * Records money received. A payment is booked against a plan (`subscriptionId`), and the server refuses one whose student is not the plan's own (400), so the student is taken
 * from the plan that is chosen, never typed separately. A student can have a plan per course: an owner or administrator picks among them (the center's plan list is theirs
 * alone); anyone else holding RECORD_PAYMENT can look up only the student's most recent plan, which is the one offered.
 */
/**
 * Records one payment against one plan of one student. With a `studentId` it is that student's; without one (the "Record payment" button of the page) the dialog
 * starts by finding the student, then shows their plans to pick from, then the amount and the method.
 */
function RecordPaymentModal({ open, studentId: fixedStudentId = null, isOwnerOrAdmin, currency, onClose, onRecorded }) {
  const { t, formatCurrency, formatDate } = useI18n();
  const [picked, setPicked] = useState(null); // { id, name } — the student found inside the dialog
  const studentId = fixedStudentId ?? picked?.id ?? null;
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const [planId, setPlanId] = useState('');
  // One key per payment being entered, kept across a retry of the same submit and replaced only once it has gone through. A
  // payment can never be undone, so a repeat of the same submit must come back as the same payment, not a second one.
  const [idempotencyKey, setIdempotencyKey] = useState(() => crypto.randomUUID());
  const plans = useAsync(
    async (signal) => {
      if (!open || studentId == null) return null;
      if (isOwnerOrAdmin) return (await plansOfStudent(studentId, signal)).sort((a, b) => b.id - a.id);
      return [await subscriptionApi.currentOf(studentId, { signal })];
    },
    [open, studentId, isOwnerOrAdmin],
  );
  const courseNames = useCourseNames((plans.data ?? []).map((plan) => plan.courseId));
  const courseName = (id) => courseNames.data?.get(id) ?? t('timetable.unknownCourse', 'Course #{id}', { id });
  const list = plans.data ?? [];
  // Until one is picked, the newest plan that is still running is offered (an expired one only when there is nothing else).
  const plan = list.find((entry) => String(entry.id) === planId) ?? list.find((entry) => entry.status !== 'EXPIRED') ?? list[0] ?? null;
  const required = t('form.required', 'This field is required');
  const validate = (v) => ({
    amount: Number(v.amount) > 0 ? '' : required,
    method: v.method ? '' : required,
  });
  const form = useForm({ amount: '', method: 'CASH', paidAt: todayISO() }, validate);
  const close = () => {
    if (busy) return;
    form.reset({ amount: '', method: 'CASH', paidAt: todayISO() });
    setFailure(null);
    setPicked(null);
    setPlanId('');
    onClose();
  };
  const submit = form.handleSubmit(async (v) => {
    if (!plan) return;
    setBusy(true);
    setFailure(null);
    try {
      const payment = await paymentApi.record(
        { subscriptionId: plan.id, studentId: plan.studentId, amount: Number(v.amount), method: v.method, paidAt: v.paidAt },
        { idempotencyKey },
      );
      form.reset({ amount: '', method: 'CASH', paidAt: todayISO() });
      setIdempotencyKey(crypto.randomUUID());
      const found = picked;
      setPicked(null);
      setPlanId('');
      onRecorded(payment, found?.name);
    } catch (error) {
      setFailure(error);
    } finally {
      setBusy(false);
    }
  });
  const noPlan = plans.error?.status === 404 || (plans.data && list.length === 0);

  return (
    <Modal
      open={open}
      onClose={close}
      title={t('fees.recordPayment', 'Record payment')}
      description={t('fees.recordPaymentHint', 'A recorded payment cannot be undone, so check the amount before saving.')}
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form="record-payment-form" loading={busy} disabled={!plan}>
            {t('fees.recordPayment', 'Record payment')}
          </Button>
        </>
      }
    >
      {fixedStudentId == null && studentId != null && (
        <div className="mb-4 flex items-center justify-between gap-3 rounded-lg bg-slate-50 px-3 py-2 text-sm">
          <span className="min-w-0 truncate font-medium text-slate-900">{picked?.name ?? t('fees.studentId', 'Student #{id}', { id: studentId })}</span>
          <Button variant="ghost" size="sm" onClick={() => { setPicked(null); setPlanId(''); }} disabled={busy}>
            {t('fees.changeStudent', 'Change')}
          </Button>
        </div>
      )}
      {studentId == null ? (
        <div className="space-y-3">
          <p className="text-sm text-slate-600">{t('fees.recordPickStudent', 'Find the student this payment is for, by name or by number.')}</p>
          <StudentSearch onSelect={(id, student) => setPicked({ id, name: student?.name })} />
        </div>
      ) : plans.error && !noPlan ? (
        <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
          {plans.error.status === 403
            ? t('fees.noSubscriptionAccess', "You don't have permission to look up this student's plan — ask an administrator to grant it.")
            : plans.error.message}
        </p>
      ) : noPlan ? (
        <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
          {t('fees.noSubscription', "This student has no subscription yet — a payment can't be recorded until one exists.")}
        </p>
      ) : (
        <form id="record-payment-form" onSubmit={submit} noValidate className="space-y-4">
          {failure && !failure.fieldErrors?.length && (
            <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
              {failure.message}
            </p>
          )}
          {list.length > 1 ? (
            <Select
              label={t('fees.paymentPlan', 'Plan')}
              required
              value={String(plan?.id ?? '')}
              onChange={(event) => setPlanId(event.target.value)}
              options={list.map((entry) => ({
                value: String(entry.id),
                label: `${courseName(entry.courseId)} · ${planTypeLabel(t, entry.type)} · ${formatDate(entry.startDate)} – ${formatDate(entry.endDate)} · ${planStatusLabel(t, entry.status)}`,
              }))}
            />
          ) : (
            plan && (
              <p className="text-sm text-slate-500">
                {t('fees.subscriptionPlan', 'Plan: {sessions} sessions left · {price}', { sessions: plan.type === 'PACK' ? plan.sessionsLeft : '—', price: formatCurrency(plan.price, currency) })} · {courseName(plan.courseId)}
              </p>
            )
          )}
          <Input label={t('fees.amount', 'Amount')} type="number" step="0.01" min="0.01" required {...form.bind('amount')} error={form.errors.amount} />
          <Select label={t('fees.method', 'Method')} required {...form.bind('method')} options={Object.entries(paymentMethodLabels(t)).map(([value, label]) => ({ value, label }))} />
          <Input label={t('fees.paidOn', 'Paid on')} type="date" max={todayISO()} required {...form.bind('paidAt')} />
        </form>
      )}
    </Modal>
  );
}
