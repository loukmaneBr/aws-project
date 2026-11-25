import { useSearchParams } from 'react-router-dom';
import { publicDirectoryApi } from '@/api/publicDirectoryApi';
import { useAsync } from '@/hooks/useAsync';
import { usePublicSchools } from '@/hooks/usePublicSchools';
import { PLATFORM_SLUG } from '@/utils/constants';

/**
 * "Which school is signing in?" — shared by the login and forgot-password pages. The choice lives in the URL
 * (`?school=<slug>`), so a school's public page can link straight to its login and the choice survives a reload.
 * `allowPlatform` adds the platform operator's "no school" choice (login only).
 *
 * Two different things read from two different places on purpose:
 *   - the BROWSABLE dropdown (`schools`) is only ever the public directory — a school that stays private
 *     must not be discoverable by scrolling a list on the login page;
 *   - the CHOSEN school (`school`, from `?school=<slug>` already in hand — typed, bookmarked, or linked
 *     from the school's own site) resolves independently via `publicDirectoryApi.forLogin`, which finds any existing,
 *     non-archived school whether or not it opted into the directory. A school's own members must always be
 *     able to find and sign in to it even when it chose to stay out of public marketing.
 */
export function useSchoolChoice({ allowPlatform = true } = {}) {
  const [params, setParams] = useSearchParams();
  const slug = params.get('school') ?? '';
  const platform = allowPlatform && slug === PLATFORM_SLUG;
  const { schools, loading, error, reload } = usePublicSchools();

  const lookupSlug = !platform && slug ? slug : null;
  const { data: resolved, loading: resolving, error: resolveError, reload: reloadLookup } = useAsync(
    (signal) => (lookupSlug ? publicDirectoryApi.forLogin(lookupSlug, { signal }) : Promise.resolve(null)),
    [lookupSlug],
  );
  const school = resolved?.slug === lookupSlug ? resolved : null; // never show the previously chosen school
  const lookupDone = Boolean(lookupSlug) && !resolving && !school;
  // Only the server's own 404 means "no such school". A network failure or a server fault (5xx) says nothing about the
  // school, so it is reported as an unreachable server instead, with a retry.
  const unreachable = lookupDone && Boolean(resolveError) && resolveError.status !== 404;
  const unavailable = lookupDone && !unreachable;
  const selected = platform ? PLATFORM_SLUG : school ? slug : '';

  const choose = (next) =>
    setParams(
      (current) => {
        const nextParams = new URLSearchParams(current);
        if (next) nextParams.set('school', next);
        else nextParams.delete('school');
        return nextParams;
      },
      { replace: true },
    );

  return { slug, platform, schools, loading, error, reload, reloadLookup, unavailable, unreachable, resolveError, selected, school, choose };
}
