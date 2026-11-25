import { CircleAlert, CircleCheck, Info, TriangleAlert, X } from 'lucide-react';
import { useI18n } from '@/hooks/useI18n';
import { cn } from '@/utils/cn';

/** Toasts speak in status colours (success / danger / warning / info), never brand accents. */
const TONES = {
  success: { icon: CircleCheck, color: 'text-success-600 dark:text-success-400' },
  error: { icon: CircleAlert, color: 'text-danger-600 dark:text-danger-400' },
  warning: { icon: TriangleAlert, color: 'text-warning-600 dark:text-warning-400' },
  info: { icon: Info, color: 'text-info-600 dark:text-info-400' },
};

/** Live region that renders the toast stack. Screen readers announce each new toast politely. */
export function ToastViewport({ toasts, onDismiss }) {
  const { t } = useI18n();
  return (
    <div
      aria-live="polite"
      className="pointer-events-none fixed inset-x-0 bottom-0 z-[60] flex flex-col items-center gap-2 p-4 sm:items-end sm:p-6"
    >
      {toasts.map((toast) => {
        const { icon: Icon, color } = TONES[toast.tone] ?? TONES.info;
        return (
          <div
            key={toast.id}
            role={toast.tone === 'error' ? 'alert' : 'status'}
            className="pointer-events-auto flex w-full max-w-sm animate-toast-in items-start gap-3 rounded-xl border border-slate-100 bg-surface p-4 shadow-soft-lg"
          >
            <Icon className={cn('mt-0.5 h-5 w-5 shrink-0', color)} aria-hidden="true" />
            <div className="min-w-0 flex-1">
              <p className="text-sm font-semibold text-slate-900">{toast.title}</p>
              {toast.description && <p className="mt-0.5 text-sm text-slate-600">{toast.description}</p>}
            </div>
            <button
              type="button"
              onClick={() => onDismiss(toast.id)}
              aria-label={t('common.dismiss', 'Dismiss')}
              className="-me-1 -mt-1 grid h-7 w-7 shrink-0 place-items-center rounded-md text-slate-500 hover:bg-slate-100 hover:text-slate-700"
            >
              <X className="h-4 w-4" aria-hidden="true" />
            </button>
          </div>
        );
      })}
    </div>
  );
}
