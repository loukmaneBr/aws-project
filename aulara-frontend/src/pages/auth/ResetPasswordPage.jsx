import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { ArrowLeft, CircleAlert, CircleCheck, Eye, EyeOff, Lock } from 'lucide-react';
import AuthLayout from '@/layouts/AuthLayout';
import { authApi } from '@/api/authApi';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';

/**
 * The page behind the link in the password-reset email (`/reset?token=…`, the backend's default link base). It asks for the new
 * password twice and redeems the token (`POST /api/users/reset-password`). The server answers 204; an unknown, used or expired
 * token is a 400, which is shown as "this link does not work" with a way to ask for a new one. A reset also ends every signed-in
 * session of the account, so the next step is always to sign in again.
 */
export default function ResetPasswordPage() {
  const { t } = useI18n();
  const [params] = useSearchParams();
  const token = params.get('token') ?? '';
  const [phase, setPhase] = useState(token ? 'form' : 'invalid'); // 'form' | 'done' | 'invalid'
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [showPassword, setShowPassword] = useState(false);

  const form = useForm({ password: '', confirm: '' }, ({ password, confirm }) => ({
    password: password.length < 8 ? t('form.passwordShort', 'Use at least 8 characters.') : password.length > 100 ? t('auth.reset.tooLong', 'Use at most 100 characters.') : '',
    confirm: confirm !== password ? t('auth.reset.mismatch', 'The two passwords do not match.') : '',
  }));

  const save = async ({ password }) => {
    setError('');
    setLoading(true);
    try {
      await authApi.resetPassword({ token, newPassword: password });
      setPhase('done');
    } catch (failure) {
      if (failure?.status === 400 && !failure.fieldErrors?.length) setPhase('invalid');
      else
        setError(
          failure?.isNetwork
            ? t('error.network', 'Cannot reach the Aulara server. Check your connection and try again.')
            : failure?.status === 429
              ? t('auth.errors.tooManyRecovery', 'Too many attempts. Please try again later.')
              : failure?.fieldMessage?.('newPassword') || failure?.message || t('error.title', 'We could not complete that. Please try again.'),
        );
    } finally {
      setLoading(false);
    }
  };

  const backLink = (
    <Link to="/login" className="inline-flex items-center gap-2 text-sm font-semibold text-primary-700 hover:underline dark:text-primary-300">
      <ArrowLeft className="h-4 w-4 rtl:rotate-180" aria-hidden="true" />
      {t('auth.backToLogin', 'Back to login')}
    </Link>
  );

  const toggle = (
    <button
      type="button"
      onClick={() => setShowPassword((value) => !value)}
      aria-label={showPassword ? t('auth.hidePassword', 'Hide password') : t('auth.showPassword', 'Show password')}
      aria-pressed={showPassword}
      className="grid h-8 w-8 place-items-center rounded-md text-slate-500 hover:bg-slate-100 hover:text-slate-800"
    >
      {showPassword ? <EyeOff className="h-4 w-4" aria-hidden="true" /> : <Eye className="h-4 w-4" aria-hidden="true" />}
    </button>
  );

  return (
    <AuthLayout
      title={{ form: t('auth.reset.title', 'Choose a new password'), done: t('auth.reset.doneTitle', 'Password changed'), invalid: t('auth.reset.invalidTitle', 'This link does not work') }[phase]}
      subtitle={phase === 'form' ? t('auth.reset.subtitle', 'Pick a password you do not use anywhere else. Your other sessions will be signed out.') : undefined}
      footer={phase === 'done' ? undefined : backLink}
    >
      {phase === 'form' && (
        <form onSubmit={form.handleSubmit(save)} noValidate className="space-y-5">
          {error && (
            <div role="alert" className="flex items-start gap-3 rounded-lg border border-danger-200 bg-danger-50 p-3.5 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
              <CircleAlert className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
              {error}
            </div>
          )}
          <Input
            label={t('auth.reset.newPassword', 'New password')}
            type={showPassword ? 'text' : 'password'}
            icon={Lock}
            autoComplete="new-password"
            required
            hint={t('auth.reset.hint', 'At least 8 characters.')}
            endAdornment={toggle}
            {...form.bind('password')}
          />
          <Input
            label={t('auth.reset.confirm', 'Confirm the new password')}
            type={showPassword ? 'text' : 'password'}
            icon={Lock}
            autoComplete="new-password"
            required
            {...form.bind('confirm')}
          />
          <Button type="submit" size="lg" loading={loading} className="w-full">
            {t('auth.reset.submit', 'Save the new password')}
          </Button>
        </form>
      )}

      {phase === 'done' && (
        <div role="status" className="rounded-xl border border-success-200 bg-success-50 p-5 text-sm text-success-900 dark:border-success-500/30 dark:bg-success-500/10 dark:text-success-100">
          <CircleCheck className="mb-3 h-6 w-6" aria-hidden="true" />
          <p>{t('auth.reset.doneBody', 'Your password has been changed. Sign in with the new one.')}</p>
          <Button to="/login" size="lg" className="mt-5 w-full">
            {t('auth.reset.signIn', 'Sign in')}
          </Button>
        </div>
      )}

      {phase === 'invalid' && (
        <div role="status" className="rounded-xl border border-danger-200 bg-danger-50 p-5 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
          <CircleAlert className="mb-3 h-6 w-6" aria-hidden="true" />
          <p>{t('auth.reset.invalidBody', 'The link has expired or was already used. Ask for a new one.')}</p>
          <Button to="/forgot-password" size="lg" className="mt-5 w-full">
            {t('auth.reset.newLink', 'Ask for a new link')}
          </Button>
        </div>
      )}
    </AuthLayout>
  );
}
