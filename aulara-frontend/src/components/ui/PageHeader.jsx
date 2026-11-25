import { createContext, useContext } from 'react';
import { Blobs } from './Decor';
import { usePageTitle } from '@/hooks/usePageTitle';

const Embedded = createContext(false);

/**
 * Wraps a whole page that is shown as one tab of another page (Schedule, Organization, Billing…): the page keeps working
 * unchanged, but its own header card is not drawn a second time — only its action buttons stay, in a slim row.
 */
export function EmbeddedPage({ children }) {
  return <Embedded.Provider value={true}>{children}</Embedded.Provider>;
}

/**
 * Page header: a white card washed with a soft Ocean → Violet gradient (the 50 tints, so white stays dominant),
 * and two faint blurred blobs.
 */
export function PageHeader({ title, description, actions }) {
  const embedded = useContext(Embedded);
  usePageTitle(embedded ? null : typeof title === 'string' ? title : undefined);
  if (embedded) return actions ? <div className="mb-4 flex flex-wrap items-center justify-end gap-3">{actions}</div> : null;
  return (
    <div className="relative mb-6 overflow-hidden rounded-xl border border-slate-100 bg-gradient-to-r from-primary-50 via-surface to-secondary-50 p-5 shadow-soft sm:p-6 rtl:bg-gradient-to-l dark:from-primary-500/10 dark:to-secondary-500/10">
      <Blobs layout="header" />
      <div className="relative flex flex-col gap-4 sm:flex-row sm:items-end sm:justify-between">
        <div className="min-w-0">
          <h1 className="text-2xl font-semibold text-slate-900 sm:text-3xl">{title}</h1>
          {description && <p className="mt-1 max-w-2xl text-sm text-slate-600 sm:text-base">{description}</p>}
        </div>
        {actions && <div className="flex flex-wrap items-center gap-3">{actions}</div>}
      </div>
    </div>
  );
}
