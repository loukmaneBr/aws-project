import { useEffect, useMemo, useState } from 'react';
import { Save } from 'lucide-react';
import { platformConsoleApi } from '@/api/platformConsoleApi';
import { SchoolMediaSection } from '@/components/superadmin/SchoolMediaSection';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { CheckboxGroup, Input, Switch, Textarea } from '@/components/ui/Input';
import { ConfirmDialog } from '@/components/ui/Modal';
import { ThemePicker } from '@/components/ui/ThemePicker';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';

const SLUG = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;

const initialValues = (org) => ({
  name: org.name ?? '',
  timezone: org.timezone ?? '',
  tagline: org.tagline ?? '',
  publicDescription: org.publicDescription ?? '',
  foundedYear: org.foundedYear ?? '',
  publicCity: org.publicCity ?? '',
  publicCountry: org.publicCountry ?? '',
  publicAddress: org.publicAddress ?? '',
  publicPhone: org.publicPhone ?? '',
  publicEmail: org.publicEmail ?? '',
  publicWebsite: org.publicWebsite ?? '',
  levels: org.levels ?? [],
  highlights: (org.highlights ?? []).join('\n'),
  theme: org.theme ?? null,
  brandColor: org.brandColor ?? null,
  accentColor: org.accentColor ?? '',
  adminsMayEditBranding: org.adminsMayEditBranding ?? true,
  publicListed: org.publicListed ?? false,
});

/**
 * A school's profile, public contact, colours and images. Two callers share it:
 *   - the platform operator, on a school's behalf (PA-04 / PA-05 / PA-08): the default, calling the platform API by
 *     school id, and the only one who may change the slug;
 *   - the school itself (OW-01 / OW-02 / OW-08): passes `actions` = { update(changes), media, listing, mayGrantBranding,
 *     brandingLocked }. `listing` shows the public-directory opt-in; `mayGrantBranding` is false for an admin (only the
 *     owner decides whether admins may edit the branding); `brandingLocked` is true for an admin the owner has barred:
 *     the branding controls are then disabled and left out of the request, because the server refuses the WHOLE request
 *     if it carries a branding field.
 */
export function SchoolProfileTab({ overview, onChanged, actions }) {
  const org = overview.organization;
  const api = actions ?? { update: (changes) => platformConsoleApi.update(org.id, changes), changeSlug: (slug) => platformConsoleApi.changeSlug(org.id, slug), mayGrantBranding: true };
  const locked = Boolean(api.brandingLocked);
  const { t } = useI18n();
  const toast = useToast();
  const [saving, setSaving] = useState(false);
  const [failure, setFailure] = useState(null);
  const initial = useMemo(() => initialValues(org), [org]);
  const form = useForm(initial, (v) => ({
    name: v.name.trim() ? '' : t('form.required', 'This field is required'),
    timezone: v.timezone.trim() ? '' : t('form.required', 'This field is required'),
    foundedYear: v.foundedYear && (Number(v.foundedYear) < 1800 || Number(v.foundedYear) > 2100) ? t('form.yearRange', 'Enter a year between 1800 and 2100.') : '',
    publicEmail: v.publicEmail && !/^\S+@\S+\.\S+$/.test(v.publicEmail) ? t('form.emailInvalid', 'Enter a valid email address.') : '',
    highlights: v.highlights.split('\n').filter((line) => line.trim()).length > 8 ? t('form.maxHighlights', 'At most 8 highlights, one per line.') : '',
  }));
  // The form is seeded once; after a save the school is re-read, so load the fresh values into it.
  // eslint-disable-next-line react-hooks/exhaustive-deps
  useEffect(() => form.reset(initial), [initial]);
  const [newSlug, setNewSlug] = useState('');
  const [slugError, setSlugError] = useState('');
  const [confirmSlug, setConfirmSlug] = useState(false);
  const [renaming, setRenaming] = useState(false);

  const levelOptions = [
    { value: 'Kindergarten', label: t('level.kindergarten', 'Kindergarten') },
    { value: 'Primary', label: t('level.primary', 'Primary') },
    { value: 'Middle', label: t('level.middle', 'Middle school') },
    { value: 'High', label: t('level.high', 'High school') },
    { value: 'Vocational', label: t('level.vocational', 'Vocational') },
  ];
  const v = form.values;
  const fieldError = (name) => form.errors[name] || failure?.fieldMessage?.(name) || '';

  const save = form.handleSubmit(async (values) => {
    setSaving(true);
    setFailure(null);
    try {
      await api.update({
        name: values.name.trim(),
        timezone: values.timezone.trim(),
        publicDescription: values.publicDescription,
        foundedYear: values.foundedYear ? Number(values.foundedYear) : undefined,
        publicCity: values.publicCity,
        publicCountry: values.publicCountry,
        publicAddress: values.publicAddress,
        publicPhone: values.publicPhone,
        publicEmail: values.publicEmail,
        publicWebsite: values.publicWebsite,
        ...(api.listing ? { publicListed: Boolean(values.publicListed) } : {}),
        ...(locked
          ? {}
          : {
              // Branding is the tagline, the colours, the levels and the highlights: the server refuses the whole request if a barred admin sends any.
              levels: values.levels,
              highlights: values.highlights.split('\n').map((line) => line.trim()).filter(Boolean),
              tagline: values.tagline,
              // Setting one of theme / colour clears the other: send both, blank meaning "not this one".
              theme: values.theme ?? '',
              brandColor: values.brandColor ?? '',
              accentColor: values.accentColor ?? '',
            }),
        ...(api.mayGrantBranding ? { adminsMayEditBranding: values.adminsMayEditBranding } : {}),
      });
      toast.success(t('school.saved', 'School saved.'));
      onChanged();
    } catch (error) {
      setFailure(error);
      toast.error(t('school.saveFailed', 'The school could not be saved.'), error.message);
    } finally {
      setSaving(false);
    }
  });

  const requestSlugChange = () => {
    if (!SLUG.test(newSlug) || newSlug.length < 3) {
      setSlugError(t('school.slugInvalid', 'Use lowercase letters, numbers and single hyphens (3–50 characters).'));
      return;
    }
    if (newSlug === org.slug) {
      setSlugError(t('school.slugSame', 'That is already the school’s slug.'));
      return;
    }
    setSlugError('');
    setConfirmSlug(true);
  };

  const doChangeSlug = async () => {
    setConfirmSlug(false);
    setRenaming(true);
    try {
      await api.changeSlug(newSlug);
      toast.success(t('school.slugChanged', 'The slug is now “{slug}”.', { slug: newSlug }));
      setNewSlug('');
      onChanged();
    } catch (error) {
      setSlugError(error.message);
    } finally {
      setRenaming(false);
    }
  };

  return (
    <div className="space-y-6">
      <form onSubmit={save} noValidate className="space-y-6">
        <Card>
          <CardHeader title={t('school.general', 'General')} />
          <div className="grid gap-4 sm:grid-cols-2">
            <Input label={t('school.name', 'School name')} required {...form.bind('name')} error={fieldError('name')} />
            <Input label={t('school.timezone', 'Time zone')} required dir="ltr" {...form.bind('timezone')} error={fieldError('timezone')} />
            <Input label={t('school.tagline', 'Tagline')} maxLength={255} wrapperClassName="sm:col-span-2" disabled={locked} {...form.bind('tagline')} error={fieldError('tagline')} />
            <Textarea label={t('school.description', 'Description')} rows={4} maxLength={1000} wrapperClassName="sm:col-span-2" {...form.bind('publicDescription')} error={fieldError('publicDescription')} />
            <Input label={t('school.founded', 'Founded (year)')} type="number" min="1800" max="2100" dir="ltr" {...form.bind('foundedYear')} error={fieldError('foundedYear')} />
          </div>
        </Card>

        <Card>
          <CardHeader title={t('school.contact', 'Public contact')} description={t('school.contactHint', 'Shown on the school’s public page. Leave a field empty to remove it.')} />
          <div className="grid gap-4 sm:grid-cols-2">
            <Input label={t('school.city', 'City')} {...form.bind('publicCity')} error={fieldError('publicCity')} />
            <Input label={t('school.country', 'Country')} {...form.bind('publicCountry')} error={fieldError('publicCountry')} />
            <Input label={t('school.address', 'Address')} wrapperClassName="sm:col-span-2" {...form.bind('publicAddress')} error={fieldError('publicAddress')} />
            <Input label={t('school.phone', 'Phone')} dir="ltr" {...form.bind('publicPhone')} error={fieldError('publicPhone')} />
            <Input label={t('school.email', 'Email')} type="email" dir="ltr" {...form.bind('publicEmail')} error={fieldError('publicEmail')} />
            <Input label={t('school.website', 'Website')} dir="ltr" wrapperClassName="sm:col-span-2" placeholder="https://" {...form.bind('publicWebsite')} error={fieldError('publicWebsite')} />
          </div>
        </Card>

        {api.listing && (
          <Card>
            <div className="flex items-center justify-between gap-4">
              <div>
                <CardHeader title={t('school.directoryTitle', 'Public directory')} />
                <p className="-mt-2 max-w-xl text-sm text-slate-600">
                  {t('school.directoryOptIn', 'List the school in the public directory so families can find it. Only what is on this page is shown, never students, staff or fees. You can switch it off at any time.')}
                </p>
                {org.directoryBlocked && (
                  <p role="status" className="mt-2 text-sm font-medium text-warning-700">
                    {t('school.directoryBlockedNote', 'The platform has hidden this school from the directory for now; your choice is kept.')}
                  </p>
                )}
              </div>
              <Switch checked={Boolean(v.publicListed)} onChange={(next) => form.setValue('publicListed', next)} label={t('school.directoryTitle', 'Public directory')} />
            </div>
          </Card>
        )}

        <Card>
          <CardHeader title={t('school.levelsTitle', 'Levels and highlights')} description={locked ? t('school.brandingLocked', 'The owner has reserved the branding for themselves.') : undefined} />
          <div className="grid gap-4 sm:grid-cols-2">
            <fieldset disabled={locked} className={`min-w-0 border-0 p-0 ${locked ? 'opacity-60' : ''}`}>
              <CheckboxGroup
                label={t('school.levels', 'Levels')}
                options={levelOptions}
                value={v.levels}
                onChange={(next) => form.setValue('levels', next)}
                error={fieldError('levels')}
              />
            </fieldset>
            <Textarea
              label={t('school.highlights', 'Highlights')}
              hint={t('school.highlightsHint', 'One per line, up to 8.')}
              rows={5}
              disabled={locked}
              {...form.bind('highlights')}
              error={fieldError('highlights')}
            />
          </div>
        </Card>

        <Card>
          <CardHeader title={t('school.colours', 'Colours')} description={locked ? t('school.brandingLocked', 'The owner has reserved the branding for themselves.') : t('school.coloursHint', 'The school’s own colour replaces the platform primary across its app; the shared accents stay.')} />
          <div className={`grid gap-6 sm:grid-cols-2 ${locked ? 'pointer-events-none opacity-60' : ''}`} aria-disabled={locked}>
            <div>
              <p className="mb-2 text-sm font-medium text-slate-700">{t('school.primaryColour', 'Primary colour')}</p>
              <ThemePicker label={t('school.primaryColour', 'Primary colour')} value={{ theme: v.theme, brandColor: v.brandColor }} onChange={({ theme, brandColor }) => { form.setValue('theme', theme); form.setValue('brandColor', brandColor); }} />
            </div>
            <div>
              <p className="mb-2 text-sm font-medium text-slate-700">{t('school.accentColour', 'Secondary accent')}</p>
              <div className="flex items-center gap-3">
                <input
                  type="color"
                  aria-label={t('school.accentColour', 'Secondary accent')}
                  value={v.accentColor || '#7545c6'}
                  onChange={(event) => form.setValue('accentColor', event.target.value)}
                  disabled={locked}
                  className="h-10 w-14 cursor-pointer rounded-lg border border-slate-300 bg-surface p-1"
                />
                <span className="text-sm text-slate-600" dir="ltr">
                  {v.accentColor || t('school.noAccent', 'Platform default')}
                </span>
                {v.accentColor && (
                  <Button size="sm" variant="ghost" onClick={() => form.setValue('accentColor', '')}>
                    {t('common.clear', 'Clear')}
                  </Button>
                )}
              </div>
              {fieldError('accentColor') && <p role="alert" className="mt-1.5 text-xs font-medium text-danger-700">{fieldError('accentColor')}</p>}
            </div>
          </div>
          {api.mayGrantBranding && (
            <div className="mt-6 flex items-center justify-between gap-4 rounded-lg bg-surface-muted px-4 py-3">
              <div>
                <p className="text-sm font-medium text-slate-800">{t('school.adminsBranding', 'School admins may edit the branding')}</p>
                <p className="text-xs text-slate-500">{t('school.adminsBrandingHint', 'When off, only the owner (and the platform) can change colours, logo, photos and tagline.')}</p>
              </div>
              <Switch checked={Boolean(v.adminsMayEditBranding)} onChange={(next) => form.setValue('adminsMayEditBranding', next)} label={t('school.adminsBranding', 'School admins may edit the branding')} />
            </div>
          )}
        </Card>

        <div className="flex justify-end">
          <Button type="submit" icon={Save} loading={saving}>
            {t('common.saveChanges', 'Save changes')}
          </Button>
        </div>
      </form>

      <SchoolMediaSection organization={org} onChanged={onChanged} media={api.media} locked={locked} />

      {api.changeSlug && (
      <Card>
        <CardHeader
          title={t('school.slugTitle', 'Slug')}
          description={t('school.slugWarn', 'The slug is the school’s public address and what its people pick at sign-in. After a change the old slug stops working.')}
        />
        <div className="flex flex-col gap-3 sm:flex-row sm:items-end">
          <Input
            label={t('school.newSlug', 'New slug')}
            hint={t('school.currentSlug', 'Current: {slug}', { slug: org.slug })}
            dir="ltr"
            value={newSlug}
            onChange={(event) => {
              setNewSlug(event.target.value.toLowerCase());
              setSlugError('');
            }}
            error={slugError}
            wrapperClassName="flex-1"
          />
          <Button variant="outline" onClick={requestSlugChange} loading={renaming} disabled={!newSlug}>
            {t('school.changeSlug', 'Change slug')}
          </Button>
        </div>
      </Card>
      )}

      <ConfirmDialog
        open={confirmSlug}
        onClose={() => setConfirmSlug(false)}
        onConfirm={doChangeSlug}
        tone="primary"
        title={t('school.slugConfirmTitle', 'Change the slug?')}
        message={t('school.slugConfirmMessage', '“{old}” becomes “{next}”. Links to the old address stop working, and people will pick the new slug when they sign in.', { old: org.slug, next: newSlug })}
        confirmLabel={t('school.changeSlug', 'Change slug')}
      />
    </div>
  );
}
