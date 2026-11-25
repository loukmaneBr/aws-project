import { useState } from 'react';
import { Link } from 'react-router-dom';
import { ArrowLeft, CircleAlert, MailCheck, Mail } from 'lucide-react';
import AuthLayout from '@/layouts/AuthLayout';
import { authApi } from '@/api/authApi';
import { SchoolSelect } from '@/components/auth/SchoolSelect';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { useSchoolChoice } from '@/hooks/useSchoolChoice';
import { useSchoolTheme } from '@/hooks/useSchoolTheme';

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

/**
 * Asks the backend to email a reset link. Like signing in, it names the school (the same email can exist in two
 * schools), and the server answers 202 whether or not the account exists — so the confirmation never confirms anything.
 * The emailed link opens `/reset?token=…` (ResetPasswordPage).
 */
export default function ForgotPasswordPage() {
  const { t } = useI18n();
  const [loading, setLoading] = useState(false);
  const [sentTo, setSentTo] = useState('');
  const [error, setError] = useState('');

  const choice = useSchoolChoice({ allowPlatform: false });
  useSchoolTheme(choice.school);

  const form = useForm({ email: '' }, ({ email }) => ({
    school: !choice.selected ? t('auth.errors.schoolRequired', 'Select your school.') : '',
    email: !email.trim()
      ? t('auth.errors.emailRequired', 'Enter your email address.')
      : !EMAIL_PATTERN.test(email.trim())
        ? t('auth.errors.emailInvalid', 'Enter a valid email address.')
        : '',
  }));

  const chooseSchool = (next) => {
    form.setValue('school', next);
    choice.choose(next);
  };

  const send = async ({ email }) => {
    setError('');
    setLoading(true);
    try {
      await authApi.forgotPassword({ slug: choice.selected, email: email.trim() });
      setSentTo(email.trim());
    } catch (failure) {
      setError(
        failure?.isNetwork
          ? t('error.network', 'Cannot reach the Aulara server. Check your connection and try again.')
          : failure?.status === 429
            ? t('auth.errors.tooManyRecovery', 'Too many attempts. Please try again later.')
            : failure?.fieldMessage?.('email') || failure?.message || t('error.title', 'We could not complete that. Please try again.'),
      );
    } finally {
      setLoading(false);
    }
  };

  const backLink = (
    <Link
      to={choice.selected ? `/login?school=${choice.selected}` : '/login'}
      className="inline-flex items-center gap-2 text-sm font-semibold text-primary-700 hover:underline dark:text-primary-300"
    >
      <ArrowLeft className="h-4 w-4 rtl:rotate-180" aria-hidden="true" />
      {t('auth.backToLogin', 'Back to login')}
    </Link>
  );

  return (
    <AuthLayout
      school={choice.school}
      title={sentTo ? t('auth.forgot.sentTitle', 'Check your inbox') : t('auth.forgot.title', 'Forgot your password?')}
      subtitle={
        sentTo
          ? undefined
          : t('auth.forgot.subtitle', 'Enter the email linked to your account and we will send you a reset link.')
      }
      footer={backLink}
    >
      {sentTo ? (
        <div role="status" className="rounded-xl border border-success-200 bg-success-50 p-5 text-center dark:border-success-500/30 dark:bg-success-500/10">
          <span className="mx-auto grid h-12 w-12 place-items-center rounded-full bg-surface text-success-600 dark:text-success-400">
            <MailCheck className="h-6 w-6" aria-hidden="true" />
          </span>
          <p className="mt-4 text-sm text-success-900 dark:text-success-100">
            {t('auth.forgot.sentBody', 'If an account exists for {email}, a password reset link is on its way.', { email: sentTo })}
          </p>
          <Button variant="outline" className="mt-5" onClick={() => setSentTo('')}>
            {t('auth.forgot.again', 'Use a different email')}
          </Button>
        </div>
      ) : (
        <form onSubmit={form.handleSubmit(send)} noValidate className="space-y-5">
          {error && (
            <div role="alert" className="flex items-start gap-3 rounded-lg border border-danger-200 bg-danger-50 p-3.5 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
              <CircleAlert className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
              {error}
            </div>
          )}
          <SchoolSelect choice={choice} error={form.errors.school} onChange={chooseSchool} allowPlatform={false} />
          <Input
            label={t('auth.email', 'Email address')}
            type="email"
            icon={Mail}
            autoComplete="email"
            required
            placeholder="you@school.edu"
            {...form.bind('email')}
          />
          <Button type="submit" size="lg" loading={loading} className="w-full">
            {t('auth.forgot.send', 'Send reset link')}
          </Button>
        </form>
      )}
    </AuthLayout>
  );
}
