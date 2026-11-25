import { ErrorState } from './ErrorState';
import { Skeleton } from './Skeleton';

/**
 * The loading / error / content states of an API-backed block in one place, so no screen forgets one of them:
 *
 *   const state = useAsync((signal) => getSchoolOverview(id, { signal }), [id]);
 *   <AsyncView state={state}>{(overview) => <Overview data={overview} />}</AsyncView>
 *
 * Skeletons show only for the first load; a reload keeps the last good content on screen (useAsync keeps `data`).
 */
export function AsyncView({ state, children, rows = 4, rowClassName = 'h-14 w-full' }) {
  if (state.error) return <ErrorState error={state.error} onRetry={state.reload} />;
  if (state.data === null || state.data === undefined) {
    return (
      <div className="space-y-3" aria-busy="true" aria-live="polite">
        {Array.from({ length: rows }, (_, index) => (
          <Skeleton key={index} className={rowClassName} />
        ))}
      </div>
    );
  }
  return children(state.data);
}
