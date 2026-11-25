import { cn } from '@/utils/cn';

/** A pulsing placeholder block for content that is still loading. Purely visual: hidden from assistive tech. */
export function Skeleton({ className }) {
  return <div aria-hidden="true" className={cn('animate-pulse rounded-md bg-slate-100', className)} />;
}
