import { Avatar } from './Avatar';

/** Avatar + name + secondary line, the standard first column of people tables. */
export function PersonCell({ name, subtitle, size = 'md' }) {
  return (
    <div className="flex min-w-0 items-center gap-3">
      <Avatar name={name} size={size} />
      <div className="min-w-0">
        <p className="truncate font-semibold text-slate-900">{name}</p>
        {subtitle && <p className="truncate text-xs text-slate-500">{subtitle}</p>}
      </div>
    </div>
  );
}
