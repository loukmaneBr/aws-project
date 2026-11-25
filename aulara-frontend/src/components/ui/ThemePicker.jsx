import { useId } from 'react';
import { Check, Palette } from 'lucide-react';
import { useI18n } from '@/hooks/useI18n';
import { contrastRatio } from '@/theme/scale';
import { PRESET_KEYS, SCHOOL_THEME_PRESETS, scaleFor } from '@/theme/schoolTheme';
import { cn } from '@/utils/cn';

const themeLabels = (t) => ({
  default: t('theme.default', 'Ocean (default)'),
  teal: t('theme.teal', 'Teal'),
  emerald: t('theme.emerald', 'Emerald'),
  amber: t('theme.amber', 'Amber'),
});

/**
 * Chooses a school's own colour, which replaces `primary` across its app (the shared accents stay).
 * value = { theme: preset key | null, brandColor: '#rrggbb' | null }; both null means the default Ocean.
 * Custom colours get a live contrast check, since buttons put text on the chosen colour.
 */
export function ThemePicker({ value, onChange, label }) {
  const { t } = useI18n();
  const groupId = useId();
  const labels = themeLabels(t);
  const custom = Boolean(value.brandColor);
  const activeHex = value.brandColor ?? SCHOOL_THEME_PRESETS[value.theme] ?? null;
  // Two things must be readable: the text on a filled button, and link text (the 700 step on white).
  const scale = activeHex ? scaleFor(activeHex) : null;
  const buttonRatio = scale ? scale.onRatio : null;
  const linkRatio = scale ? contrastRatio(scale.rgb[700], [255, 255, 255]) : null;
  const readable = scale ? buttonRatio >= 4.5 && linkRatio >= 4.5 : true;
  const ratios = scale ? { button: buttonRatio.toFixed(1), link: linkRatio.toFixed(1) } : {};

  const swatch = 'grid h-10 w-10 place-items-center rounded-full transition focus-visible:ring-2 focus-visible:ring-primary-500 focus-visible:ring-offset-2';
  const ringOn = 'ring-2 ring-slate-900 ring-offset-2';

  return (
    <div>
      <div role="radiogroup" aria-label={label} className="flex flex-wrap items-center gap-3">
        <button
          type="button"
          role="radio"
          aria-checked={!value.theme && !custom}
          aria-label={labels.default}
          title={labels.default}
          onClick={() => onChange({ theme: null, brandColor: null })}
          className={cn(swatch, 'bg-ocean-500 text-on-light', !value.theme && !custom ? ringOn : 'hover:scale-110')}
        >
          {!value.theme && !custom && <Check className="h-4 w-4" aria-hidden="true" />}
        </button>

        {PRESET_KEYS.map((key) => {
          const selected = value.theme === key && !custom;
          return (
            <button
              key={key}
              type="button"
              role="radio"
              aria-checked={selected}
              aria-label={labels[key] ?? key}
              title={labels[key] ?? key}
              onClick={() => onChange({ theme: key, brandColor: null })}
              style={{ backgroundColor: SCHOOL_THEME_PRESETS[key] }}
              className={cn(swatch, 'text-on-dark', selected ? ringOn : 'hover:scale-110')}
            >
              {selected && <Check className="h-4 w-4" aria-hidden="true" />}
            </button>
          );
        })}

        {/* Custom colour: a native colour input dressed as a swatch. */}
        <label
          title={t('theme.custom', 'Custom colour')}
          className={cn(swatch, 'relative cursor-pointer border border-dashed border-slate-300 bg-surface text-slate-600 focus-within:ring-2 focus-within:ring-primary-500 focus-within:ring-offset-2', custom ? ringOn : 'hover:scale-110')}
          style={custom ? { backgroundColor: value.brandColor, borderStyle: 'solid' } : undefined}
        >
          {custom ? <Check className={cn('h-4 w-4', scale?.on === 'light' ? 'text-on-light' : 'text-on-dark')} aria-hidden="true" /> : <Palette className="h-4 w-4" aria-hidden="true" />}
          <input
            id={groupId}
            type="color"
            aria-label={t('theme.custom', 'Custom colour')}
            value={value.brandColor ?? SCHOOL_THEME_PRESETS.teal}
            onChange={(event) => onChange({ theme: null, brandColor: event.target.value })}
            className="absolute inset-0 h-full w-full cursor-pointer opacity-0"
          />
        </label>
      </div>

      <p className="mt-2 text-xs text-slate-600" aria-live="polite">
        <span className="font-medium text-slate-800">{custom ? t('theme.custom', 'Custom colour') : labels[value.theme ?? 'default']}</span>
        {scale && (
          <>
            {' · '}
            {readable
              ? t('theme.contrastGood', 'Good contrast: buttons {button}:1, links {link}:1.', ratios)
              : t('theme.contrastLow', 'Low contrast (buttons {button}:1, links {link}:1) — text may be hard to read. Try a deeper shade.', ratios)}
          </>
        )}
      </p>
    </div>
  );
}
