import { useEffect, useRef, useState } from 'react';
import { Check, Globe, Monitor, Moon, Sun } from 'lucide-react';
import { authApi } from '@/api/authApi';
import { Avatar } from '@/components/ui/Avatar';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { Input } from '@/components/ui/Input';
import { useAuth } from '@/hooks/useAuth';
import { useColorScheme } from '@/hooks/useColorScheme';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { useTenant } from '@/hooks/useTenant';
import { useToast } from '@/hooks/useToast';
import { cn } from '@/utils/cn';
import { roleLabelOf } from '@/utils/labels';

const Alert = ({ children }) => (
  <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
    {children}
  </p>
);

/**
 * The signed-in person's own name, phone and password — real, for every role. The email (the login), role and school are
 * the school's to manage, so they are shown but not editable. The platform operator has no profile record, only its token.
 */
export function ProfileTab() {
  const { t } = useI18n();
  const toast = useToast();
  const { user, session, reloadProfile } = useAuth();
  const { currentSchool, branchScope } = useTenant();
  const [saving, setSaving] = useState(false);
  const [profileError, setProfileError] = useState('');
  const [changing, setChanging] = useState(false);
  const [passwordError, setPasswordError] = useState('');

  const profile = useForm({ name: user.name, phone: user.phone ?? '' }, (values) => ({
    name: !values.name.trim() ? t('form.required', 'This field is required') : '',
  }));
  const password = useForm({ current: '', next: '', confirm: '' }, (values) => ({
    current: !values.current ? t('form.required', 'This field is required') : '',
    next: values.next.length < 8 ? t('settings.password.short', 'Use at least 8 characters.') : '',
    confirm: values.confirm !== values.next ? t('settings.password.mismatch', 'Passwords do not match.') : '',
  }));

  const saveProfile = async (values) => {
    setSaving(true);
    setProfileError('');
    try {
      await authApi.updateMe({ name: values.name.trim(), phone: values.phone.trim() });
      await reloadProfile();
      toast.success(t('settings.saved', 'Settings saved'));
    } catch (error) {
      if (!profile.setServerErrors(error)) setProfileError(error.message);
    } finally {
      setSaving(false);
    }
  };

  const savePassword = async (values) => {
    setChanging(true);
    setPasswordError('');
    try {
      await authApi.changePassword({ currentPassword: values.current, newPassword: values.next, refreshToken: session?.refreshToken });
      password.reset({ current: '', next: '', confirm: '' });
      toast.success(t('settings.password.updated', 'Password updated'), t('settings.password.otherDevices', 'Your other devices were signed out.'));
    } catch (error) {
      if (error.status === 401) setPasswordError(t('settings.password.wrong', 'The current password is not correct.'));
      else if (!password.setServerErrors(error, { currentPassword: 'current', newPassword: 'next' })) setPasswordError(error.message);
    } finally {
      setChanging(false);
    }
  };

  if (user.apiRole === 'PLATFORM_ADMIN') {
    return (
      <Card>
        <CardHeader title={t('settings.myProfile', 'My profile')} description={t('settings.operatorNote', 'The platform operator signs in with the credentials set on the server, so there is no profile or password to change here.')} />
        <p className="text-sm text-slate-600" dir="ltr">{user.email}</p>
      </Card>
    );
  }

  return (
    <div className="grid gap-6 lg:grid-cols-2">
      <Card>
        <CardHeader title={t('settings.myProfile', 'My profile')} />
        <div className="mb-6 flex items-center gap-4">
          <Avatar name={user.name} size="xl" />
          <div>
            <p className="text-lg font-semibold text-slate-900">{user.name}</p>
            <p className="text-sm text-slate-500">{roleLabelOf(t, user)}</p>
            {currentSchool && <p className="text-sm text-slate-500">{currentSchool.name}</p>}
            {branchScope.scoped && branchScope.branches.length > 0 && (
              <p className="text-sm text-slate-500">{t('settings.myBranches', 'Branches: {names}', { names: branchScope.branches.map((branch) => branch.name).join(', ') })}</p>
            )}
          </div>
        </div>
        <form onSubmit={profile.handleSubmit(saveProfile)} noValidate className="space-y-4">
          {profileError && <Alert>{profileError}</Alert>}
          <Input label={t('common.fullName', 'Full name')} required {...profile.bind('name')} />
          <Input label={t('common.email', 'Email')} value={user.email} disabled hint={t('settings.emailHint', 'Contact your school administrator to change your email.')} readOnly />
          <Input label={t('common.phone', 'Phone')} type="tel" {...profile.bind('phone')} />
          <div className="flex justify-end">
            <Button type="submit" loading={saving}>{t('common.saveChanges', 'Save changes')}</Button>
          </div>
        </form>
      </Card>

      <Card>
        <CardHeader title={t('settings.password.title', 'Change password')} description={t('settings.password.hint', 'Changing it signs you out of every other device.')} />
        <form onSubmit={password.handleSubmit(savePassword)} noValidate className="space-y-4">
          {passwordError && <Alert>{passwordError}</Alert>}
          <Input label={t('settings.password.current', 'Current password')} type="password" autoComplete="current-password" required {...password.bind('current')} />
          <Input label={t('settings.password.new', 'New password')} type="password" autoComplete="new-password" required {...password.bind('next')} />
          <Input label={t('settings.password.confirm', 'Confirm new password')} type="password" autoComplete="new-password" required {...password.bind('confirm')} />
          <div className="flex justify-end">
            <Button type="submit" variant="outline" loading={changing}>
              {t('settings.password.update', 'Update password')}
            </Button>
          </div>
        </form>
      </Card>
    </div>
  );
}

/** Light / dark / follow-the-device. The choice is saved on this device (it is not part of the account). */
export function AppearanceTab() {
  const { t } = useI18n();
  const { preference, scheme, setPreference } = useColorScheme();

  const options = [
    { value: 'light', icon: Sun, label: t('scheme.light', 'Light'), hint: t('scheme.lightHint', 'Bright surfaces — best in daylight.') },
    { value: 'dark', icon: Moon, label: t('scheme.dark', 'Dark'), hint: t('scheme.darkHint', 'Dimmed surfaces — easier on the eyes in low light.') },
    { value: 'system', icon: Monitor, label: t('scheme.system', 'Match my device'), hint: t('scheme.systemHint', 'Switches automatically with your device settings.') },
  ];

  return (
    <Card>
      <CardHeader
        title={t('settings.appearance.title', 'Appearance')}
        description={t('settings.appearance.hint', 'Choose light or dark mode. Your choice is saved on this device.')}
      />
      <div role="radiogroup" aria-label={t('settings.appearance.title', 'Appearance')} className="grid gap-4 sm:grid-cols-3">
        {options.map((option) => {
          const selected = option.value === preference;
          return (
            <button
              key={option.value}
              type="button"
              role="radio"
              aria-checked={selected}
              onClick={() => setPreference(option.value)}
              className={cn(
                'flex items-start gap-3 rounded-xl border p-4 text-start transition focus-visible:ring-2 focus-visible:ring-primary-500',
                selected ? 'border-primary-500 bg-primary-50 ring-1 ring-primary-500 dark:bg-primary-500/10' : 'border-slate-200 hover:border-slate-300 hover:bg-slate-50',
              )}
            >
              <span className="grid h-10 w-10 shrink-0 place-items-center rounded-lg bg-slate-100 text-slate-700">
                <option.icon className="h-5 w-5" aria-hidden="true" />
              </span>
              <span className="min-w-0 flex-1">
                <span className="block font-semibold text-slate-900">{option.label}</span>
                <span className="mt-0.5 block text-sm text-slate-600">{option.hint}</span>
              </span>
              {selected && (
                <span className="grid h-6 w-6 shrink-0 place-items-center rounded-full bg-primary-500 text-primary-on">
                  <Check className="h-4 w-4" aria-hidden="true" />
                </span>
              )}
            </button>
          );
        })}
      </div>
      <p className="mt-4 text-sm text-slate-600" aria-live="polite">
        {scheme === 'dark' ? t('scheme.nowDark', 'Dark mode is on.') : t('scheme.nowLight', 'Light mode is on.')}
      </p>
    </Card>
  );
}

export function LanguageTab() {
  const { t, lang, setLang, languages, formatDate, formatNumber, isRTL } = useI18n();
  const toast = useToast();
  const switched = useRef(false);

  // Announce the change once the new language is active, so the toast itself is in that language.
  useEffect(() => {
    if (!switched.current) return;
    switched.current = false;
    toast.success(t('settings.language.changed', 'Language updated'));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [lang]);

  return (
    <Card>
      <CardHeader title={t('settings.language.title', 'Language & region')} description={t('settings.language.hint', 'Choose the language of the interface. Arabic switches the whole layout to right-to-left.')} />
      <div role="radiogroup" aria-label={t('nav.language', 'Language')} className="grid gap-4 sm:grid-cols-3">
        {languages.map((language) => {
          const selected = language.code === lang;
          return (
            <button
              key={language.code}
              type="button"
              role="radio"
              aria-checked={selected}
              onClick={() => {
                if (language.code === lang) return;
                switched.current = true;
                setLang(language.code);
              }}
              className={cn(
                'flex items-center justify-between gap-3 rounded-xl border p-4 text-start transition focus-visible:ring-2 focus-visible:ring-primary-500',
                selected ? 'border-primary-500 bg-primary-50 ring-1 ring-primary-500 dark:bg-primary-500/10' : 'border-slate-200 hover:border-slate-300 hover:bg-slate-50',
              )}
            >
              <span>
                <span className="block text-lg font-semibold text-slate-900" lang={language.code}>
                  {language.label}
                </span>
                <span className="text-sm text-slate-600">
                  {language.short} · {language.dir.toUpperCase()}
                </span>
              </span>
              {selected && (
                <span className="grid h-6 w-6 place-items-center rounded-full bg-primary-500 text-primary-on">
                  <Check className="h-4 w-4" aria-hidden="true" />
                </span>
              )}
            </button>
          );
        })}
      </div>

      <div className="mt-6 flex items-start gap-3 rounded-xl bg-surface-muted p-4 text-sm text-slate-600">
        <Globe className="mt-0.5 h-5 w-5 shrink-0 text-primary-600 dark:text-primary-400" aria-hidden="true" />
        <p>
          {t('settings.language.preview', 'Preview — today is {date}, and 1234567 is written {number}. Reading direction: {dir}.', {
            date: formatDate(new Date().toISOString().slice(0, 10), { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' }),
            number: formatNumber(1234567),
            dir: isRTL ? t('settings.language.rtl', 'right to left') : t('settings.language.ltr', 'left to right'),
          })}
        </p>
      </div>
    </Card>
  );
}
