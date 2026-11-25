import { useEffect, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { CircleAlert, CircleCheck, Hourglass, Loader2 } from 'lucide-react';
import AuthLayout from '@/layouts/AuthLayout';
import { signupApi } from '@/api/signupApi';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { useI18n } from '@/hooks/useI18n';

/**
 * The page behind the link in the registration email (`/verify?token=…`). It redeems the token once (`signupApi.verify`, `POST /api/signup/verify`):
 * with the platform's approval switched on the school then waits for the operator's decision (`pending_review`); without it the
 * school starts at once (`trialing`). A used, expired or unknown link is a 400 `verification_expired`; the owner can then ask for a
 * new link by giving the school's address (the server never says whether that school exists). The token is single-use, so the
 * page asks for each token exactly once even when React renders the effect twice in development.
 */
export default function VerifySignupPage() {
  const { t } = useI18n();
  const [params] = useSearchParams();
  const token = params.get('token') ?? '';
  const startedFor = useRef(null);
  const [state, setState] = useState(token ? { phase: 'working' } : { phase: 'invalid' });

  useEffect(() => {
    if (!token || startedFor.current === token) return;
    startedFor.current = token;
    setState({ phase: 'working' });
    signupApi.verify(token).then(
      (result) => setState({ phase: result?.status === 'pending_review' ? 'review' : 'live', slug: result?.slug }),
      // Only the server saying the link is no good (400 `verification_expired`) means "ask for a new link". A busy line, the gateway's limit (429) or a server
      // fault did not use the token up (the confirmation is one transaction), so the same link can simply be tried again.
      (failure) => setState({ phase: failure?.isNetwork ? 'network' : failure?.status === 429 ? 'limited' : failure?.code === 'verification_expired' ? 'invalid' : 'error' }),
    );
  }, [token]);

  const title = {
    working: t('verify.workingTitle', 'Confirming your address…'),
    live: t('verify.liveTitle', 'Your school is ready'),
    review: t('verify.reviewTitle', 'Address confirmed'),
    invalid: t('verify.invalidTitle', 'This link does not work'),
    network: t('verify.networkTitle', 'We could not reach Aulara'),
    limited: t('signup.tooManyTitle', 'Too many attempts'),
    error: t('verify.failedTitle', 'We could not confirm your address'),
  }[state.phase];

  return (
    <AuthLayout title={title}>
      {state.phase === 'working' && (
        <p role="status" className="flex items-center gap-3 text-sm text-slate-600">
          <Loader2 className="h-5 w-5 animate-spin text-primary-600" aria-hidden="true" />
          {t('verify.working', 'One moment.')}
        </p>
      )}

      {state.phase === 'live' && (
        <Outcome icon={CircleCheck} tone="success">
          <p>{t('verify.liveBody', 'Your school {slug} has been created and your owner account is active.', { slug: state.slug })}</p>
          <Button to={`/login?school=${encodeURIComponent(state.slug ?? '')}`} size="lg" className="mt-5 w-full">
            {t('verify.signIn', 'Sign in to your school')}
          </Button>
        </Outcome>
      )}

      {state.phase === 'review' && (
        <Outcome icon={Hourglass} tone="info">
          <p>{t('verify.reviewBody', 'Thank you. {slug} now waits for the platform to review it. Once it is approved you can sign in with the email and password you chose.', { slug: state.slug })}</p>
          <Link to="/" className="mt-5 inline-block text-sm font-semibold text-primary-700 hover:underline dark:text-primary-300">
            {t('signup.backHome', 'Back to the website')}
          </Link>
        </Outcome>
      )}

      {state.phase === 'network' && (
        <Outcome icon={CircleAlert} tone="danger">
          <p>{t('error.network', 'Cannot reach the Aulara server. Check your connection and try again.')}</p>
          <Button className="mt-5" variant="outline" onClick={() => window.location.reload()}>
            {t('common.retry', 'Try again')}
          </Button>
        </Outcome>
      )}

      {(state.phase === 'limited' || state.phase === 'error') && (
        <Outcome icon={CircleAlert} tone="danger">
          <p>
            {state.phase === 'limited'
              ? t('signup.tooMany', 'Too many attempts from this connection. Please try again in about an hour.')
              : t('verify.failed', 'We could not confirm your address just now. The link has not been used up: try again.')}
          </p>
          {state.phase === 'error' && (
            <Button className="mt-5" variant="outline" onClick={() => window.location.reload()}>
              {t('common.retry', 'Try again')}
            </Button>
          )}
        </Outcome>
      )}

      {state.phase === 'invalid' && <NewLink />}
    </AuthLayout>
  );
}

const TONES = {
  success: 'border-success-200 bg-success-50 text-success-900 dark:border-success-500/30 dark:bg-success-500/10 dark:text-success-100',
  info: 'border-info-200 bg-info-50 text-info-800 dark:border-info-500/30 dark:bg-info-500/10 dark:text-info-200',
  danger: 'border-danger-200 bg-danger-50 text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200',
};

function Outcome({ icon: Icon, tone, children }) {
  return (
    <div role="status" className={`rounded-xl border p-5 text-sm ${TONES[tone]}`}>
      <Icon className="mb-3 h-6 w-6" aria-hidden="true" />
      {children}
    </div>
  );
}

/** The link was used, has expired or was never valid: ask for a new one by the school's address. */
function NewLink() {
  const { t } = useI18n();
  const [slug, setSlug] = useState('');
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');

  const send = async (event) => {
    event.preventDefault();
    if (!slug.trim()) return;
    setBusy(true);
    setMessage('');
    try {
      await signupApi.resend(slug.trim().toLowerCase());
      setMessage(t('verify.sentAgain', 'If that school is still waiting for confirmation, a new link is on its way.'));
    } catch (failure) {
      setMessage(failure?.status === 429 ? t('signup.tooMany', 'Too many attempts from this connection. Please try again in about an hour.') : failure?.message || t('error.title', 'We could not complete that. Please try again.'));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="space-y-5">
      <Outcome icon={CircleAlert} tone="danger">
        <p>{t('verify.invalidBody', 'This confirmation link is invalid, has expired, or has already been used. If you have already confirmed your address, just sign in.')}</p>
      </Outcome>
      <form onSubmit={send} className="space-y-4">
        <Input
          label={t('verify.slugLabel', 'Your school’s address')}
          hint={t('verify.slugHint', 'The address you chose when you signed up. We will send a new link to the owner’s email.')}
          dir="ltr"
          autoComplete="off"
          value={slug}
          onChange={(event) => setSlug(event.target.value)}
        />
        <Button type="submit" variant="outline" loading={busy} disabled={!slug.trim()}>
          {t('verify.newLink', 'Send me a new link')}
        </Button>
        {message && (
          <p role="status" className="text-sm text-slate-600">
            {message}
          </p>
        )}
      </form>
      <p className="text-sm text-slate-600">
        <Link to="/login" className="font-semibold text-primary-700 hover:underline dark:text-primary-300">
          {t('auth.backToLogin', 'Back to login')}
        </Link>
      </p>
    </div>
  );
}
