import { useState } from 'react';
import { ChevronLeft, ChevronRight, CreditCard, ReceiptText } from 'lucide-react';
import { paymentMethodLabels } from '@/components/fees/labels';
import { ReceiptDialog } from '@/components/fees/ReceiptDialog';
import { useUserNames } from '@/components/plans/lookups';
import { AsyncView } from '@/components/ui/AsyncView';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Card } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { paymentApi } from '@/api/paymentApi';

const PAGE_SIZE = 15;

/**
 * Payments, newest first, a page at a time (VIEW_FINANCE). For one student (their balance page) or for the whole school
 * (the Payments tab), optionally within a date range. A payment is immutable, so the only action is its receipt: staff who
 * can record payments issue it (or reopen the one that exists). Student names for the school-wide list are read where the
 * server allows it (owners and administrators); everyone else sees the student's number.
 */
export function PaymentsTable({ studentId, from, to, canReceipt, isOwnerOrAdmin, currency, showStudent = false, reloadKey = 0 }) {
  const { t, formatDate, formatCurrency, formatNumber } = useI18n();
  const [page, setPage] = useState(0);
  const [receiptFor, setReceiptFor] = useState(null);
  // The receipt ids issued on this screen, so reopening one reads it (`GET /api/receipts/{id}`) instead of issuing again.
  const [issued, setIssued] = useState({});
  const payments = useAsync((signal) => paymentApi.list({ studentId, from, to, page, size: PAGE_SIZE, signal }), [studentId, from, to, page, reloadKey]);
  const rows = payments.data?.content ?? [];
  const names = useUserNames(showStudent && isOwnerOrAdmin ? rows.map((payment) => payment.studentId) : []);
  const pages = payments.data ? Math.max(1, payments.data.totalPages) : 1;

  return (
    <>
      <AsyncView state={payments} rows={3}>
        {(data) =>
          data.content.length === 0 ? (
            <Card>
              <EmptyState icon={CreditCard} title={t('payments.none', 'No payments yet')} description={t('payments.noneHint', 'Payments recorded for this selection appear here.')} />
            </Card>
          ) : (
            <Card padded={false}>
              <ul className="divide-y divide-slate-100">
                {data.content.map((payment) => (
                  <li key={payment.id} className="flex flex-wrap items-center justify-between gap-3 px-4 py-3">
                    <div className="min-w-0">
                      <p className="font-medium text-slate-900">{formatCurrency(payment.amount, currency)}</p>
                      <p className="text-xs text-slate-500">
                        {showStudent && (
                          <span className="me-2">{names.data?.get(payment.studentId) ?? t('fees.studentId', 'Student #{id}', { id: payment.studentId })} ·</span>
                        )}
                        {formatDate(payment.paidAt, { day: 'numeric', month: 'short', year: 'numeric' })}
                      </p>
                    </div>
                    <div className="flex shrink-0 items-center gap-2">
                      <Badge tone="neutral">{paymentMethodLabels(t)[payment.method] ?? payment.method}</Badge>
                      {canReceipt && (
                        <Button size="sm" variant="ghost" icon={ReceiptText} onClick={() => setReceiptFor(payment)}>
                          {t('receipt.title', 'Receipt')}
                        </Button>
                      )}
                    </div>
                  </li>
                ))}
              </ul>
              <div className="flex items-center justify-between gap-3 border-t border-slate-100 px-4 py-3 text-sm text-slate-600">
                <span>{t('payments.count', '{count} payment(s)', { count: formatNumber(data.totalElements) })}</span>
                <div className="flex items-center gap-2">
                  <Button size="sm" variant="outline" icon={ChevronLeft} disabled={page === 0} onClick={() => setPage((current) => current - 1)} aria-label={t('common.previous', 'Previous')} />
                  <span>{t('audit.page', 'Page {page} of {pages}', { page: page + 1, pages })}</span>
                  <Button size="sm" variant="outline" icon={ChevronRight} disabled={page + 1 >= pages} onClick={() => setPage((current) => current + 1)} aria-label={t('common.next', 'Next')} />
                </div>
              </div>
            </Card>
          )
        }
      </AsyncView>
      <ReceiptDialog
        key={receiptFor?.id ?? 'none'}
        open={Boolean(receiptFor)}
        onClose={() => setReceiptFor(null)}
        paymentId={receiptFor && !issued[receiptFor.id] ? receiptFor.id : undefined}
        receiptId={receiptFor ? issued[receiptFor.id] : undefined}
        onReceipt={(receipt) => setIssued((previous) => ({ ...previous, [receipt.paymentId]: receipt.id }))}
        isOwnerOrAdmin={isOwnerOrAdmin}
      />
    </>
  );
}
