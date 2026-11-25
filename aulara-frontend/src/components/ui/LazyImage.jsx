import { useEffect, useRef, useState } from 'react';
import { ImageOff } from 'lucide-react';
import { cn } from '@/utils/cn';

/**
 * Lazy-loaded <img> that fades in and degrades gracefully if the photo is missing or fails to load. `alt` is
 * required — pass alt="" only for purely decorative images.
 *
 * When there is no `src`, or it fails, the placeholder shows: by default a tinted tile with an icon, or — if given —
 * the `fallback` node (e.g. a school's initials), which then fills the box. `bare` drops the placeholder tint and the
 * error tile entirely, so whatever sits behind the image shows instead.
 */
export function LazyImage({ src, alt, eager = false, bare = false, fallback = null, className, imgClassName, ...props }) {
  const ref = useRef(null);
  const [state, setState] = useState(src ? 'loading' : 'error');
  // `relative` would beat a caller's `absolute` (Tailwind emits it later), so only add it when the caller sets no position.
  const positioned = /(^|\s)(absolute|fixed|sticky|relative)(\s|$)/.test(className ?? '');

  useEffect(() => {
    setState(src ? 'loading' : 'error');
  }, [src]);

  useEffect(() => {
    const image = ref.current;
    if (image?.complete && image.naturalWidth > 0) setState('loaded');
  }, [src]);

  const failed = state === 'error';

  return (
    <div className={cn('overflow-hidden', !positioned && 'relative', !bare && !(failed && fallback) && 'bg-primary-50 dark:bg-primary-500/10', className)}>
      {!failed && (
        <img
          ref={ref}
          src={src}
          alt={alt}
          loading={eager ? 'eager' : 'lazy'}
          decoding="async"
          fetchPriority={eager ? 'high' : undefined}
          onLoad={() => setState('loaded')}
          onError={() => setState('error')}
          className={cn('h-full w-full object-cover transition-opacity duration-500', state === 'loaded' ? 'opacity-100' : 'opacity-0', imgClassName)}
          {...props}
        />
      )}
      {failed && fallback && (
        <div className="absolute inset-0" role="img" aria-label={alt}>
          {fallback}
        </div>
      )}
      {failed && !fallback && !bare && (
        <div className="absolute inset-0 grid place-items-center bg-gradient-to-br from-primary-100 to-primary-200 text-primary-600 dark:from-primary-500/15 dark:to-primary-500/25 dark:text-primary-400" role="img" aria-label={alt}>
          <ImageOff className="h-8 w-8" aria-hidden="true" />
        </div>
      )}
    </div>
  );
}
