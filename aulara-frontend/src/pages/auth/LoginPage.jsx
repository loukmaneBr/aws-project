import { useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { CircleAlert, Eye, EyeOff, Lock, LogIn, Mail } from 'lucide-react';
import AuthLayout from '@/layouts/AuthLayout';
import { SchoolSelect } from '@/components/auth/SchoolSelect';
import { Button } from '@/components/ui/Button';
import { Checkbox, Input } from '@/components/ui/Input';
import { useAuth } from '@/hooks/useAuth';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { useSchoolChoice } from '@/hooks/useSchoolChoice';
import { useSchoolTheme } from '@/hooks/useSchoolTheme';

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

/** What the user sees for a failed sign-in. A wrong password, an unknown school and a suspended school all answer 401 on purpose. */
function loginErrorMessage(error, t) {
  if (error?.isNetwork) return t('error.network', 'Cannot reach the Aulara server. Check your connection and try again.');
  if (error?.isSubscriptionLocked) return t('auth.subscriptionLocked', "This center's trial has ended, so access is paused. The owner can still sign in to settle the invoice.");
  if (error?.status === 401 || error?.status === 400) return t('auth.errors.invalid', 'Incorrect email or password.');
  if (error?.status === 429) return t('auth.errors.tooMany', 'Too many attempts. Please wait a minute and try again.');
  return error?.message || t('error.title', 'We could not complete that. Please try again.');
}

/**
 * Sign in against the backend. A login always names the SCHOOL (`organizationSlug`), so choosing it is the first field of
 * the form (see useSchoolChoice); picking another school re-brands the page at once — its name, colour and photo, all from
 * the API. The platform operator (Super Admin) belongs to no school and picks "Aulara platform".
 */
export default function LoginPage() {
  const { t } = useI18n();
  const { login } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [showPassword, setShowPassword] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  const choice = useSchoolChoice();
  const { platform, school, selected } = choice;
  useSchoolTheme(school);

  const form = useForm({ email: '', password: '' }, (values) => ({
    school: !selected ? t('auth.errors.schoolRequired', 'Select your school.') : '',
    email: !values.email.trim()
      ? t('auth.errors.emailRequired', 'Enter your email address.')
      : !EMAIL_PATTERN.test(values.email.trim())
        ? t('auth.errors.emailInvalid', 'Enter a valid email address.')
        : '',
    password: !values.password ? t('auth.errors.passwordRequired', 'Enter your password.') : '',
  }));

  const chooseSchool = (next) => {
    form.setValue('school', next); // also clears a "select your school" error
    setError('');
    choice.choose(next);
  };

  const attempt = async ({ email, password }) => {
    setError('');
    setLoading(true);
    try {
      await login({ email, password, schoolSlug: selected });
      navigate(location.state?.from ?? '/app', { replace: true });
    } catch (failure) {
      setError(loginErrorMessage(failure, t));
    } finally {
      setLoading(false);
    }
  };

  return (
    <AuthLayout
      school={school}
      title={t('auth.login.title', 'Welcome back')}
      subtitle={
        school
          ? t('auth.login.schoolSubtitle', 'Sign in to your {school} account.', { school: school.name })
          : platform
            ? t('auth.login.platformSubtitle', 'Sign in to Aulara platform administration.')
            : t('auth.login.pickSchoolSubtitle', 'Choose your school, then sign in.')
      }
      footer={
        platform ? undefined : (
          <p className="text-sm text-slate-600">
            {t('auth.registerPrompt', 'Is your school not on Aulara yet?')}{' '}
            <Link to="/signup" className="font-semibold text-primary-700 hover:underline dark:text-primary-300">
              {t('nav.registerSchool', 'Register your school')}
            </Link>
          </p>
        )
      }
    >
      <form onSubmit={form.handleSubmit(attempt)} noValidate className="space-y-5">
        {error && (
          <div role="alert" className="flex items-start gap-3 rounded-lg border border-danger-200 bg-danger-50 p-3.5 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            <CircleAlert className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            {error}
          </div>
        )}
        <SchoolSelect choice={choice} error={form.errors.school} onChange={chooseSchool} />
        <Input
          label={t('auth.email', 'Email address')}
          type="email"
          icon={Mail}
          autoComplete="username"
          required
          placeholder="you@school.edu"
          {...form.bind('email')}
        />
        <Input
          label={t('auth.password', 'Password')}
          type={showPassword ? 'text' : 'password'}
          icon={Lock}
          autoComplete="current-password"
          required
          endAdornment={
            <button
              type="button"
              onClick={() => setShowPassword((value) => !value)}
              aria-label={showPassword ? t('auth.hidePassword', 'Hide password') : t('auth.showPassword', 'Show password')}
              aria-pressed={showPassword}
              className="grid h-8 w-8 place-items-center rounded-md text-slate-500 hover:bg-slate-100 hover:text-slate-800"
            >
              {showPassword ? <EyeOff className="h-4 w-4" aria-hidden="true" /> : <Eye className="h-4 w-4" aria-hidden="true" />}
            </button>
          }
          {...form.bind('password')}
        />
        <div className="flex items-center justify-between gap-4">
          <Checkbox label={t('auth.remember', 'Remember me')} />
          <Link
            to={selected && !platform ? `/forgot-password?school=${selected}` : '/forgot-password'}
            className="text-sm font-semibold text-primary-700 hover:underline dark:text-primary-300"
          >
            {t('auth.forgot', 'Forgot password?')}
          </Link>
        </div>
        <Button type="submit" size="lg" icon={LogIn} loading={loading} className="w-full">
          {t('nav.login', 'Login')}
        </Button>
      </form>
    </AuthLayout>
  );
}
