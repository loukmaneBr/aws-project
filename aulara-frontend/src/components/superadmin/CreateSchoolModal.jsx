import { useMemo, useState } from 'react';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { Modal } from '@/components/ui/Modal';
import { platformOrganizationApi } from '@/api/platformOrganizationApi';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';

const SLUG = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;
const slugify = (value) =>
  value
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 50);

const EMPTY = { name: '', slug: '', timezone: 'Africa/Algiers', branch: '', ownerName: '', ownerEmail: '', ownerPassword: '' };

/** Time zones the browser knows (falls back to a short list); the server validates the value either way. */
const zones = () => {
  try {
    return Intl.supportedValuesOf('timeZone');
  } catch {
    return ['Africa/Algiers', 'Africa/Casablanca', 'Africa/Tunis', 'Europe/Paris', 'Asia/Riyadh', 'UTC'];
  }
};

/**
 * Create a school and, in the same step, its first owner (who can sign in at once). The two are separate API calls, so
 * if the school is created but the owner is refused (a weak password, say) the dialog switches to "owner only" for that
 * school instead of trying to create it twice.
 */
export function CreateSchoolModal({ open, onClose, onCreated }) {
  const { t } = useI18n();
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const [created, setCreated] = useState(null); // the school, once it exists but its owner is still missing
  const [slugTouched, setSlugTouched] = useState(false);
  const timeZones = useMemo(zones, []);

  const validate = (v) => ({
    name: !created && !v.name.trim() ? t('form.required', 'This field is required') : '',
    slug: created ? '' : !SLUG.test(v.slug) ? t('school.slugInvalid', 'Use lowercase letters, numbers and single hyphens (3–50 characters).') : v.slug.length < 3 ? t('school.slugInvalid', 'Use lowercase letters, numbers and single hyphens (3–50 characters).') : '',
    timezone: !created && !v.timezone.trim() ? t('form.required', 'This field is required') : '',
    ownerName: !v.ownerName.trim() ? t('form.required', 'This field is required') : '',
    ownerEmail: !/^\S+@\S+\.\S+$/.test(v.ownerEmail) ? t('form.emailInvalid', 'Enter a valid email address.') : '',
    ownerPassword: v.ownerPassword.length < 8 ? t('form.passwordShort', 'Use at least 8 characters.') : '',
  });
  const form = useForm(EMPTY, validate);

  const close = () => {
    if (busy) return;
    form.reset(EMPTY);
    setFailure(null);
    setCreated(null);
    setSlugTouched(false);
    onClose();
  };

  const submit = form.handleSubmit(async (v) => {
    setBusy(true);
    setFailure(null);
    try {
      let school = created;
      if (!school) {
        school = await platformOrganizationApi.create({ slug: v.slug.trim(), name: v.name.trim(), timezone: v.timezone.trim(), defaultBranchName: v.branch.trim() });
        setCreated(school);
      }
      await platformOrganizationApi.provisionOwner(school.id, { name: v.ownerName.trim(), email: v.ownerEmail.trim(), password: v.ownerPassword });
      form.reset(EMPTY);
      setCreated(null);
      setSlugTouched(false);
      onCreated(school);
    } catch (error) {
      setFailure(error);
    } finally {
      setBusy(false);
    }
  });

  const fieldError = (name) => form.errors[name] || failure?.fieldMessage?.(name) || '';
  const headline = failure && !failure.fieldErrors?.length ? failure.message : '';

  return (
    <Modal
      open={open}
      onClose={close}
      size="lg"
      title={created ? t('school.addOwnerTitle', 'Add the school’s owner') : t('schools.add', 'Add school')}
      description={
        created
          ? t('school.createdNeedsOwner', '“{name}” was created. Its owner could not be added yet — fix the details below and try again.', { name: created.name })
          : t('school.createHint', 'Creates the school on a trial and gives it a first owner who can sign in straight away.')
      }
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {t('common.cancel', 'Cancel')}
          </Button>
          <Button onClick={submit} loading={busy}>
            {created ? t('school.addOwner', 'Add owner') : t('schools.add', 'Add school')}
          </Button>
        </>
      }
    >
      <form onSubmit={submit} noValidate className="space-y-6">
        {headline && (
          <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            {headline}
          </p>
        )}

        {!created && (
          <fieldset className="grid gap-4 sm:grid-cols-2">
            <legend className="mb-3 text-sm font-semibold text-slate-900">{t('school.details', 'School')}</legend>
            <Input
              label={t('school.name', 'School name')}
              required
              {...form.bind('name')}
              error={fieldError('name')}
              onChange={(event) => {
                form.setValue('name', event.target.value);
                if (!slugTouched) form.setValue('slug', slugify(event.target.value));
              }}
            />
            <Input
              label={t('school.slug', 'Slug')}
              required
              hint={t('school.slugHint', 'The school’s public address and what people pick at sign-in.')}
              dir="ltr"
              {...form.bind('slug')}
              error={fieldError('slug')}
              onChange={(event) => {
                setSlugTouched(true);
                form.setValue('slug', event.target.value.toLowerCase());
              }}
            />
            <Input
              label={t('school.timezone', 'Time zone')}
              required
              list="school-time-zones"
              dir="ltr"
              {...form.bind('timezone')}
              error={fieldError('timezone')}
            />
            <datalist id="school-time-zones">
              {timeZones.map((zone) => (
                <option key={zone} value={zone} />
              ))}
            </datalist>
            <Input label={t('school.firstBranch', 'First branch name (optional)')} {...form.bind('branch')} error={fieldError('defaultBranchName')} />
          </fieldset>
        )}

        <fieldset className="grid gap-4 sm:grid-cols-2">
          <legend className="mb-3 text-sm font-semibold text-slate-900">{t('school.owner', 'Owner')}</legend>
          <Input label={t('school.ownerName', 'Owner’s full name')} required autoComplete="off" {...form.bind('ownerName')} error={fieldError('ownerName')} />
          <Input label={t('school.ownerEmail', 'Owner’s email')} type="email" required autoComplete="off" dir="ltr" {...form.bind('ownerEmail')} error={fieldError('ownerEmail') || fieldError('email')} />
          <Input
            label={t('school.ownerPassword', 'Temporary password')}
            type="password"
            required
            autoComplete="new-password"
            hint={t('school.ownerPasswordHint', 'At least 8 characters. The owner can change it after signing in.')}
            wrapperClassName="sm:col-span-2"
            {...form.bind('ownerPassword')}
            error={fieldError('ownerPassword') || fieldError('password')}
          />
        </fieldset>
      </form>
    </Modal>
  );
}
