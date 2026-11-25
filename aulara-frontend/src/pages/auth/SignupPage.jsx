import { useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { ArrowLeft, CircleAlert, Eye, EyeOff, Mail, MailCheck } from 'lucide-react';
import AuthLayout from '@/layouts/AuthLayout';
import { signupApi } from '@/api/signupApi';
import { Button } from '@/components/ui/Button';
import { Input, Select } from '@/components/ui/Input';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { slugify } from '@/utils/format';

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
/** The server's rule: 3–50 lowercase letters, digits or hyphens, not starting or ending with a hyphen (it also keeps a short list of reserved names). */
const SLUG_PATTERN = /^[a-z0-9][a-z0-9-]{1,48}[a-z0-9]$/;
const RESEND_WAIT_SECONDS = 60;

const browserZone = () => {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
  } catch {
    return 'UTC';
  }
};

const allZones = () => {
  try {
    const zones = Intl.supportedValuesOf('timeZone');
    return zones.includes('UTC') ? zones : ['UTC', ...zones];
  } catch {
    return ['UTC'];
  }
};

/**
 * A school asks to join Aulara (`signupApi.signup`, `POST /api/signup`): the person who registers becomes the school's owner. Nothing exists yet —
 * the school is created pending, its owner confirms their email (`/verify?token=…`), and the platform operator then accepts or
 * refuses it from "Signup requests". The server refuses a bad address or time zone (400), a throw-away email domain (400), an
 * address already in use (409) and too many tries (429: the gateway allows 10 requests an hour per connection for signup, confirmation, resend and password recovery together); each lands on the field it is about.
 */
export default function SignupPage() {
  const { t } = useI18n();
  const [showPassword, setShowPassword] = useState(false);
  const [loading, setLoading] = useState(false);
  const [banner, setBanner] = useState('');
  const [server, setServer] = useState({});
  const [slugEdited, setSlugEdited] = useState(false);
  const [done, setDone] = useState(null); // { slug, email }
  const zones = useMemo(() => allZones(), []);
  const required = t('form.required', 'This field is required');

  const form = useForm(
    { orgName: '', slug: '', timezone: browserZone(), ownerName: '', ownerEmail: '', ownerPassword: '' },
    (v) => ({
      orgName: v.orgName.trim() ? '' : required,
      slug: !v.slug ? required : SLUG_PATTERN.test(v.slug) ? '' : t('signup.slugRule', 'Use 3 to 50 lowercase letters, digits or hyphens, not starting or ending with a hyphen.'),
      timezone: v.timezone ? '' : required,
      ownerName: v.ownerName.trim() ? '' : required,
      ownerEmail: !v.ownerEmail.trim() ? required : EMAIL_PATTERN.test(v.ownerEmail.trim()) ? '' : t('auth.errors.emailInvalid', 'Enter a valid email address.'),
      ownerPassword: !v.ownerPassword ? required : v.ownerPassword.length < 8 ? t('signup.passwordShort', 'At least 8 characters.') : '',
    }),
  );

  const clearServer = (name) => setServer((current) => (current[name] ? { ...current, [name]: undefined } : current));
  const field = (name) => ({
    ...form.bind(name),
    onChange: (event) => {
      clearServer(name);
      form.setValue(name, event.target.value);
    },
    error: form.errors[name] || server[name],
  });

  // The web address follows the school's name until the owner types their own.
  const onNameChange = (event) => {
    clearServer('orgName');
    form.setValue('orgName', event.target.value);
    if (!slugEdited) {
      clearServer('slug');
      form.setValue('slug', slugify(event.target.value).slice(0, 50));
    }
  };

  const explain = (failure) => {
    const message = failure?.message ?? '';
    if (failure?.isNetwork) return setBanner(t('error.network', 'Cannot reach the Aulara server. Check your connection and try again.'));
    if (failure?.status === 429) return setBanner(t('signup.tooMany', 'Too many attempts from this connection. Please try again in about an hour.'));
    if (failure?.code === 'slug_taken') return setServer({ slug: t('signup.slugTaken', 'This address is already taken. Choose another.') });
    if (failure?.code === 'disposable_email') return setServer({ ownerEmail: t('signup.disposable', 'Use your own email address: throw-away email services are not accepted.') });
    if (failure?.fieldErrors?.length) return setServer(Object.fromEntries(failure.fieldErrors.map((entry) => [entry.field, entry.message])));
    if (failure?.status === 400 && /^slug/i.test(message)) return setServer({ slug: message });
    if (failure?.status === 400 && /timezone/i.test(message)) return setServer({ timezone: message });
    return setBanner(failure?.code === 'owner_provisioning_failed' ? t('signup.tryAgain', 'We could not create your account. Please try again.') : message || t('error.title', 'We could not complete that. Please try again.'));
  };

  const send = async (v) => {
    setBanner('');
    setServer({});
    setLoading(true);
    try {
      await signupApi.signup({
        orgName: v.orgName.trim(),
        slug: v.slug,
        timezone: v.timezone,
        ownerName: v.ownerName.trim(),
        ownerEmail: v.ownerEmail.trim(),
        ownerPassword: v.ownerPassword,
      });
      setDone({ slug: v.slug, email: v.ownerEmail.trim() });
    } catch (failure) {
      explain(failure);
    } finally {
      setLoading(false);
    }
  };

  const back = (
    <Link to="/" className="inline-flex items-center gap-2 text-sm font-semibold text-primary-700 hover:underline dark:text-primary-300">
      <ArrowLeft className="h-4 w-4 rtl:rotate-180" aria-hidden="true" />
      {t('signup.backHome', 'Back to the website')}
    </Link>
  );

  if (done) return <RequestReceived done={done} footer={back} />;

  return (
    <AuthLayout
      title={t('signup.registerTitle', 'Register your school')}
      subtitle={t('signup.registerSubtitle', 'Tell us about your school and yourself. The platform team reviews every new school and decides before it goes live.')}
      footer={
        <p className="text-sm text-slate-600">
          {t('signup.haveAccount', 'Already have a school?')}{' '}
          <Link to="/login" className="font-semibold text-primary-700 hover:underline dark:text-primary-300">
            {t('nav.login', 'Login')}
          </Link>
        </p>
      }
    >
      <form onSubmit={form.handleSubmit(send)} noValidate className="space-y-5">
        {banner && (
          <div role="alert" className="flex items-start gap-3 rounded-lg border border-danger-200 bg-danger-50 p-3.5 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
            <CircleAlert className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            {banner}
          </div>
        )}
        <fieldset className="space-y-5">
          <legend className="mb-3 text-sm font-semibold text-slate-900">{t('signup.schoolSection', 'Your school')}</legend>
          <Input label={t('signup.orgName', 'School name')} required maxLength={120} autoComplete="organization" {...field('orgName')} onChange={onNameChange} />
          <Input
            label={t('signup.slug', 'School address')}
            required
            maxLength={50}
            dir="ltr"
            autoComplete="off"
            hint={t('signup.slugHint', 'People choose your school by this name when they sign in. Lowercase letters, digits and hyphens.')}
            {...field('slug')}
            onChange={(event) => {
              setSlugEdited(true);
              clearServer('slug');
              form.setValue('slug', event.target.value.toLowerCase().replace(/\s+/g, '-'));
            }}
          />
          <Select label={t('signup.timezone', 'Time zone')} required options={zones.map((zone) => ({ value: zone, label: zone.replace(/_/g, ' ') }))} {...field('timezone')} />
        </fieldset>
        <fieldset className="space-y-5">
          <legend className="mb-3 text-sm font-semibold text-slate-900">{t('signup.ownerSection', 'You, the owner')}</legend>
          <Input label={t('signup.ownerName', 'Your full name')} required maxLength={120} autoComplete="name" {...field('ownerName')} />
          <Input label={t('auth.email', 'Email address')} type="email" icon={Mail} autoComplete="email" required maxLength={255} placeholder="you@school.edu" {...field('ownerEmail')} />
          <Input
            label={t('auth.password', 'Password')}
            type={showPassword ? 'text' : 'password'}
            required
            maxLength={100}
            autoComplete="new-password"
            hint={t('signup.passwordHint', 'At least 8 characters.')}
            endAdornment={
              <button
                type="button"
                onClick={() => setShowPassword((shown) => !shown)}
                aria-label={showPassword ? t('auth.hidePassword', 'Hide password') : t('auth.showPassword', 'Show password')}
                aria-pressed={showPassword}
                className="grid h-8 w-8 place-items-center rounded-md text-slate-500 hover:bg-slate-100"
              >
                {showPassword ? <EyeOff className="h-4 w-4" aria-hidden="true" /> : <Eye className="h-4 w-4" aria-hidden="true" />}
              </button>
            }
            {...field('ownerPassword')}
          />
        </fieldset>
        <Button type="submit" size="lg" loading={loading} className="w-full">
          {t('signup.registerSubmit', 'Send my request')}
        </Button>
      </form>
    </AuthLayout>
  );
}

/** Shown once the server accepted the request: the owner confirms their email, then the platform team decides. */
function RequestReceived({ done, footer }) {
  const { t } = useI18n();
  const [wait, setWait] = useState(RESEND_WAIT_SECONDS);
  const [resending, setResending] = useState(false);
  const [message, setMessage] = useState('');

  useEffect(() => {
    if (wait <= 0) return undefined;
    const timer = setTimeout(() => setWait((seconds) => seconds - 1), 1000);
    return () => clearTimeout(timer);
  }, [wait]);

  const resend = async () => {
    setResending(true);
    setMessage('');
    try {
      await signupApi.resend(done.slug);
      setMessage(t('signup.resent', 'If your school is still waiting, a new link is on its way.'));
      setWait(RESEND_WAIT_SECONDS);
    } catch (failure) {
      setMessage(failure?.status === 429 ? t('signup.tooMany', 'Too many attempts from this connection. Please try again in about an hour.') : failure?.message || t('error.title', 'We could not complete that. Please try again.'));
    } finally {
      setResending(false);
    }
  };

  return (
    <AuthLayout title={t('signup.receivedTitle', 'Request received')} footer={footer}>
      <div role="status" className="rounded-xl border border-success-200 bg-success-50 p-5 text-center dark:border-success-500/30 dark:bg-success-500/10">
        <span className="mx-auto grid h-12 w-12 place-items-center rounded-full bg-surface text-success-600 dark:text-success-400">
          <MailCheck className="h-6 w-6" aria-hidden="true" />
        </span>
        <p className="mt-4 text-sm text-success-900 dark:text-success-100">
          {t('signup.receivedBody', 'We received your request for {slug}. Next you confirm {email} with the link we send there; then the platform team reviews your school and accepts or refuses it.', { slug: done.slug, email: done.email })}
        </p>
        <p className="mt-3 text-xs text-success-800 dark:text-success-200">{t('signup.receivedLater', 'Once it is accepted you can sign in with this email and the password you chose.')}</p>
      </div>
      <div className="mt-5 text-center">
        <Button variant="outline" loading={resending} disabled={wait > 0} onClick={resend}>
          {wait > 0 ? t('signup.resendIn', 'Send the link again in {seconds}s', { seconds: wait }) : t('signup.resend', 'Send the link again')}
        </Button>
        {message && (
          <p role="status" className="mt-3 text-sm text-slate-600">
            {message}
          </p>
        )}
      </div>
    </AuthLayout>
  );
}
