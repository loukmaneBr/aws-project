import { cn } from '@/utils/cn';

/** Section title block: a short violet line, the heading, an optional lead. */
export function SectionHeading({ eyebrow, title, subtitle, className }) {
  return (
    <div className={cn('mx-auto max-w-2xl text-center', className)}>
      <p className="eyebrow">{eyebrow}</p>
      <h2 className="mt-2 text-3xl font-bold sm:text-4xl">{title}</h2>
      {subtitle && <p className="mt-4 text-lg text-slate-600">{subtitle}</p>}
    </div>
  );
}
