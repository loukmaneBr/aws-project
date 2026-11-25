import { cn } from '@/utils/cn';

/**
 * Decorative background shapes. Always Ocean / Violet / Orchid at 10–20% opacity, on white or slate-50 —
 * colour as an accent, never as a page background. The parent must be `relative overflow-hidden`.
 */
const LAYOUTS = {
  a: [
    'bg-primary-500/15 -top-24 -end-16 h-72 w-72',
    'bg-secondary-500/10 top-1/2 -start-24 h-64 w-64',
    'bg-accent-1-500/15 -bottom-20 end-1/4 h-56 w-56',
  ],
  b: [
    'bg-secondary-500/10 -top-20 -start-20 h-72 w-72',
    'bg-accent-1-500/15 top-1/3 -end-24 h-64 w-64',
    'bg-primary-500/15 -bottom-24 start-1/3 h-60 w-60',
  ],
  /** A quieter pair for compact headers. */
  header: ['bg-accent-1-500/15 -top-12 -end-8 h-40 w-40', 'bg-primary-500/15 -bottom-16 start-1/3 h-36 w-36'],
};

export function Blobs({ layout = 'a', className }) {
  return (
    <div aria-hidden="true" className={cn('pointer-events-none absolute inset-0 overflow-hidden', className)}>
      {LAYOUTS[layout].map((shape) => (
        <span key={shape} className={cn('absolute rounded-full blur-3xl', shape)} />
      ))}
    </div>
  );
}

/**
 * Wave between two sections. Three translucent waves (Ocean, Violet, Orchid) rise into the next section,
 * whose background colour is the last, opaque layer — so the seam is seamless. Place it at the bottom of
 * the upper section; `to` is the background of the section below.
 */
const FINAL_FILL = { white: 'fill-surface', muted: 'fill-surface-muted' };

export function SectionDivider({ to = 'white', className }) {
  return (
    <div aria-hidden="true" className={cn('pointer-events-none relative -mb-px h-14 w-full sm:h-20', className)}>
      <svg viewBox="0 0 1440 80" preserveAspectRatio="none" className="absolute inset-0 h-full w-full">
        <path d="M0 46 C 240 6 480 70 720 38 C 960 6 1200 62 1440 22 V80 H0 Z" className="fill-primary-500/15" />
        <path d="M0 56 C 300 22 520 74 760 46 C 1000 18 1240 66 1440 38 V80 H0 Z" className="fill-secondary-500/15" />
        <path d="M0 64 C 320 40 560 76 800 58 C 1040 40 1260 72 1440 54 V80 H0 Z" className="fill-accent-1-500/20" />
        <path d="M0 72 C 340 56 600 80 860 68 C 1100 56 1290 76 1440 66 V80 H0 Z" className={FINAL_FILL[to]} />
      </svg>
    </div>
  );
}
