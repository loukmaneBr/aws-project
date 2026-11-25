import { useState } from 'react';
import { Clock, Mail, MapPin, Phone, Send } from 'lucide-react';
import { Button } from '@/components/ui/Button';
import { Card } from '@/components/ui/Card';
import { Blobs } from '@/components/ui/Decor';
import { Input, Textarea } from '@/components/ui/Input';
import { Reveal } from '@/components/ui/Reveal';
import { SectionHeading } from './SectionHeading';
import { useForm } from '@/hooks/useForm';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';
import { cn } from '@/utils/cn';
import { ICON_TONES } from '@/utils/tones';

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const EMPTY = { name: '', email: '', subject: '', message: '' };

export function ContactSection() {
  const { t } = useI18n();
  const toast = useToast();
  const [sending, setSending] = useState(false);

  const validate = (values) => ({
    name: !values.name.trim() ? t('contact.errors.name', 'Please enter your name.') : '',
    email: !values.email.trim()
      ? t('contact.errors.emailRequired', 'Please enter your email address.')
      : !EMAIL_PATTERN.test(values.email.trim())
        ? t('contact.errors.emailInvalid', 'Enter a valid email address, e.g. name@school.com.')
        : '',
    subject: !values.subject.trim() ? t('contact.errors.subject', 'Please add a subject.') : '',
    message:
      values.message.trim().length < 10
        ? t('contact.errors.message', 'Your message should be at least 10 characters.')
        : '',
  });

  const form = useForm(EMPTY, validate);

  const send = () => {
    setSending(true);
    // Mock request — there is no backend yet.
    setTimeout(() => {
      setSending(false);
      form.reset(EMPTY);
      toast.success(t('contact.sent', 'Message sent'), t('contact.sentBody', 'Thank you! Our team will reply within one working day.'));
    }, 900);
  };

  // One brand colour per contact detail.
  const info = [
    { tone: 'primary', icon: MapPin, label: t('contact.address', 'Address'), value: '24 Innovation Avenue, Bab Ezzouar, Algiers, Algeria' },
    { tone: 'secondary', icon: Phone, label: t('contact.phone', 'Phone'), value: '+213 23 00 12 34', href: 'tel:+21323001234' },
    { tone: 'accent-1', icon: Mail, label: t('contact.email', 'Email'), value: 'hello@aulara.app', href: 'mailto:hello@aulara.app' },
    { tone: 'accent-2', icon: Clock, label: t('contact.hours', 'Working hours'), value: t('contact.hoursValue', 'Sunday – Thursday, 08:30 – 17:00') },
  ];

  return (
    <section id="contact" className="relative scroll-mt-20 overflow-hidden bg-surface-muted pb-20 pt-6 sm:pb-24">
      <Blobs layout="b" />
      <div className="container-page relative">
        <Reveal>
          <SectionHeading
            eyebrow={t('contact.eyebrow', 'Get in touch')}
            title={t('contact.title', 'Contact Us')}
            subtitle={t('contact.subtitle', 'Questions about Aulara or want to bring your school on board? We would love to hear from you.')}
          />
        </Reveal>

        <div className="mt-12 grid gap-8 lg:grid-cols-5">
          <Reveal className="lg:col-span-3">
            <Card>
              <form onSubmit={form.handleSubmit(send)} noValidate className="grid gap-5 sm:grid-cols-2">
                <Input label={t('contact.name', 'Full name')} required autoComplete="name" {...form.bind('name')} />
                <Input label={t('contact.emailLabel', 'Email')} type="email" required autoComplete="email" {...form.bind('email')} />
                <Input
                  label={t('contact.subject', 'Subject')}
                  required
                  wrapperClassName="sm:col-span-2"
                  {...form.bind('subject')}
                />
                <Textarea
                  label={t('contact.message', 'Message')}
                  required
                  rows={5}
                  wrapperClassName="sm:col-span-2"
                  {...form.bind('message')}
                />
                <div className="sm:col-span-2">
                  <Button type="submit" variant="cta" size="lg" icon={Send} loading={sending} className="w-full sm:w-auto">
                    {t('contact.send', 'Send message')}
                  </Button>
                </div>
              </form>
            </Card>
          </Reveal>

          <Reveal delay={120} className="space-y-6 lg:col-span-2">
            <Card>
              <h3 className="text-base font-semibold text-slate-900">{t('contact.infoTitle', 'Contact information')}</h3>
              <ul className="mt-5 space-y-5">
                {info.map((entry) => (
                  <li key={entry.label} className="flex gap-4">
                    <span className={cn('grid h-11 w-11 shrink-0 place-items-center rounded-full', ICON_TONES[entry.tone])}>
                      <entry.icon className="h-5 w-5" aria-hidden="true" />
                    </span>
                    <div className="min-w-0">
                      <p className="text-sm font-medium text-slate-600">{entry.label}</p>
                      {entry.href ? (
                        <a href={entry.href} className="break-words font-medium text-slate-900 hover:text-primary-700 dark:hover:text-primary-300" dir="ltr">
                          {entry.value}
                        </a>
                      ) : (
                        <p className="font-medium text-slate-900">{entry.value}</p>
                      )}
                    </div>
                  </li>
                ))}
              </ul>
            </Card>

            {/* Map placeholder */}
            <div
              role="img"
              aria-label={t('contact.mapAlt', 'Map placeholder showing the Aulara office location')}
              className="relative grid h-56 place-items-center overflow-hidden rounded-xl border border-slate-100 bg-gradient-to-br from-primary-50 to-secondary-50 shadow-soft dark:from-primary-500/10 dark:to-secondary-500/10"
            >
              <div className="absolute inset-0 bg-grid [background-size:32px_32px]" aria-hidden="true" />
              <div className="relative text-center">
                <span className="mx-auto grid h-12 w-12 place-items-center rounded-full bg-accent-3-600 text-accent-3-on shadow-soft-lg">
                  <MapPin className="h-6 w-6" aria-hidden="true" />
                </span>
                <p className="mt-3 rounded-full bg-surface px-3 py-1 text-xs font-semibold text-slate-700 shadow-soft">
                  {t('contact.mapLabel', 'Map placeholder')}
                </p>
              </div>
            </div>
          </Reveal>
        </div>
      </div>
    </section>
  );
}
