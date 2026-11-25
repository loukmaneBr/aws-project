import { useEffect, useState } from 'react';
import { createPortal } from 'react-dom';
import { Printer } from 'lucide-react';
import { useUserNames } from '@/components/plans/lookups';
import { chargeTypeLabels, paymentMethodLabels } from '@/components/fees/labels';
import { PrintableReceipt } from '@/components/fees/PrintableReceipt';
import { Button } from '@/components/ui/Button';
import { ErrorState } from '@/components/ui/ErrorState';
import { Modal } from '@/components/ui/Modal';
import { Skeleton } from '@/components/ui/Skeleton';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { useTenant } from '@/hooks/useTenant';
import { useSchoolCurrency } from '@/hooks/useSchoolCurrency';
import { receiptApi } from '@/api/receiptApi';

/**
 * A receipt: the immutable proof of one payment (number, student, amount, method, date, and which charges it paid).
 * Two ways in. `paymentId` is for staff holding RECORD_PAYMENT: the receipt is issued on demand (and is the same one if it
 * already exists), after a short confirmation so issuing never happens by accident; `onReceipt` hears of the receipt so the caller can reopen it by id. `receiptId` is
 * for reading an existing receipt (`GET /api/receipts/{id}`) — staff, or the student / a guardian it belongs to. "Print" prints just the receipt, on its own clean layout (`PrintableReceipt`), not the page around it.
 */
export function ReceiptDialog({ open, onClose, paymentId, receiptId, confirmIssue = false, studentName, groupName, isOwnerOrAdmin = false, onReceipt }) {
  const { t } = useI18n();
  const [confirmed, setConfirmed] = useState(!confirmIssue);
  useEffect(() => {
    if (open) setConfirmed(!confirmIssue);
  }, [open, confirmIssue, paymentId, receiptId]);

  const receipt = useAsync(
    (signal) => {
      if (!open || !confirmed) return Promise.resolve(null);
      if (receiptId) return receiptApi.get(receiptId, { signal });
      return receiptApi.issue({ paymentId }).then((issued) => {
        onReceipt?.(issued);
        return issued;
      });
    },
    [open, confirmed, paymentId, receiptId],
  );

  return (
    <Modal
      open={open}
      onClose={onClose}
      title={t('receipt.title', 'Receipt')}
      size="lg"
      footer={
        <>
          <Button variant="outline" onClick={onClose}>
            {t('common.close', 'Close')}
          </Button>
          {receipt.data && (
            <Button icon={Printer} onClick={() => printReceipt()}>
              {t('receipt.print', 'Print')}
            </Button>
          )}
        </>
      }
    >
      {!confirmed ? (
        <div className="space-y-4">
          <p className="text-sm text-slate-600">{t('receipt.issueHint', 'The payment is recorded. A receipt is a numbered proof for the family and cannot be changed once issued. Issue it now?')}</p>
          <Button onClick={() => setConfirmed(true)}>{t('receipt.issue', 'Issue receipt')}</Button>
        </div>
      ) : receipt.error ? (
        <ErrorState error={receipt.error} onRetry={receipt.reload} />
      ) : !receipt.data ? (
        <div className="space-y-3" aria-busy="true">
          <Skeleton className="h-8 w-1/2" />
          <Skeleton className="h-24 w-full" />
        </div>
      ) : (
        <>
          <ReceiptBody receipt={receipt.data} studentName={studentName} isOwnerOrAdmin={isOwnerOrAdmin} />
          {/* The receipt laid out for paper (school and logo, student, plan, payment, what it covered, the balance left), only shown when printing. */}
          {createPortal(
            <div data-receipt-print className="hidden print:block">
              <PrintableReceipt receipt={receipt.data} studentName={studentName} groupName={groupName} />
            </div>,
            document.body,
          )}
        </>
      )}
    </Modal>
  );
}

/** Prints only the receipt: everything else on the page is hidden by the `printing-receipt` rule in index.css. */
function printReceipt() {
  document.body.classList.add('printing-receipt');
  const done = () => {
    document.body.classList.remove('printing-receipt');
    window.removeEventListener('afterprint', done);
  };
  window.addEventListener('afterprint', done);
  window.print();
}

function ReceiptBody({ receipt, studentName, isOwnerOrAdmin }) {
  const { t, formatCurrency, formatDate } = useI18n();
  const { currentSchool } = useTenant();
  const snapshot = receipt.snapshot ?? {};
  const payment = snapshot.payment ?? {};
  const allocations = snapshot.allocations ?? [];
  const currency = useSchoolCurrency();
  // Only an owner or administrator may read a person by id; for anyone else the receipt names the student by number.
  const names = useUserNames(isOwnerOrAdmin && !studentName ? [receipt.studentId] : []);
  const student = studentName ?? names.data?.get(receipt.studentId) ?? t('fees.studentId', 'Student #{id}', { id: receipt.studentId });

  return (
    <div className="space-y-4 text-slate-900">
      <div className="flex flex-wrap items-start justify-between gap-3 border-b border-slate-200 pb-3">
        <div>
          <p className="text-lg font-semibold">{currentSchool?.name ?? ''}</p>
          <p className="text-sm text-slate-500">{t('receipt.title', 'Receipt')}</p>
        </div>
        <div className="text-end">
          <p className="font-mono text-sm font-semibold" dir="ltr">
            {receipt.number}
          </p>
          <p className="text-xs text-slate-500">{formatDate(receipt.issuedAt, { day: 'numeric', month: 'long', year: 'numeric' })}</p>
        </div>
      </div>
      <dl className="grid grid-cols-2 gap-3 text-sm sm:grid-cols-4">
        <div>
          <dt className="text-xs text-slate-500">{t('receipt.student', 'Student')}</dt>
          <dd className="font-medium">{student}</dd>
        </div>
        <div>
          <dt className="text-xs text-slate-500">{t('fees.amount', 'Amount')}</dt>
          <dd className="font-semibold">{formatCurrency(receipt.amount, currency)}</dd>
        </div>
        <div>
          <dt className="text-xs text-slate-500">{t('fees.method', 'Method')}</dt>
          <dd className="font-medium">{paymentMethodLabels(t)[payment.method] ?? payment.method}</dd>
        </div>
        <div>
          <dt className="text-xs text-slate-500">{t('fees.paidOn', 'Paid on')}</dt>
          <dd className="font-medium">{payment.paidAt ? formatDate(payment.paidAt, { day: 'numeric', month: 'short', year: 'numeric' }) : '—'}</dd>
        </div>
      </dl>
      <div>
        <p className="mb-1 text-sm font-semibold text-slate-600">{t('receipt.covers', 'This payment covered')}</p>
        {allocations.length === 0 ? (
          <p className="text-sm text-slate-600">{t('receipt.noCharge', 'No charge yet — kept as credit on the account.')}</p>
        ) : (
          <ul className="divide-y divide-slate-100 rounded-lg border border-slate-200 text-sm">
            {allocations.map((allocation, index) => (
              <li key={`${allocation.chargeId}-${index}`} className="flex items-center justify-between gap-3 px-3 py-2">
                <span>
                  {chargeTypeLabels(t)[allocation.chargeType] ?? allocation.chargeType} <span className="text-slate-400">#{allocation.chargeId}</span>
                </span>
                <span className="font-medium">{formatCurrency(allocation.amount, currency)}</span>
              </li>
            ))}
          </ul>
        )}
        {Number(snapshot.unallocatedCredit) > 0 && (
          <p className="mt-2 text-sm text-slate-600">{t('receipt.credit', 'Kept as credit on the account: {amount}', { amount: formatCurrency(snapshot.unallocatedCredit, currency) })}</p>
        )}
      </div>
    </div>
  );
}
