import { Link } from 'react-router-dom';
import { Mail, MapPin, Phone } from 'lucide-react';
import { FacebookIcon, InstagramIcon, LinkedinIcon, XIcon, YoutubeIcon } from '@/components/icons/SocialIcons';
import { Logo } from '@/components/ui/Logo';
import { Reveal } from '@/components/ui/Reveal';
import { useI18n } from '@/hooks/useI18n';

// Social icons light up in Orchid and Lime on hover; text on each fill uses its `on` colour (dark slate).
const HOVERS = [
  'hover:bg-accent-1-500 hover:text-accent-1-on',
  'hover:bg-accent-2-500 hover:text-accent-2-on',
];

/** Deep Violet footer. A thin Ocean → Orchid → Lime strip caps it; links and social icons pick up Orchid and Lime. */
export function Footer() {
  const { t, formatNumber } = useI18n();

  const links = [
    { to: '/', label: t('nav.home', 'Home') },
    { to: '/#schools', label: t('nav.schools', 'Schools') },
    { to: '/#about', label: t('nav.about', 'About Us') },
    { to: '/#contact', label: t('nav.contact', 'Contact Us') },
    { to: '/login', label: t('nav.login', 'Login') },
  ];
  const socials = [
    { icon: FacebookIcon, label: 'Facebook' },
    { icon: XIcon, label: 'X' },
    { icon: InstagramIcon, label: 'Instagram' },
    { icon: LinkedinIcon, label: 'LinkedIn' },
    { icon: YoutubeIcon, label: 'YouTube' },
  ];

  return (
    <footer className="bg-secondary-900 text-secondary-100">
      <div className="h-1 bg-gradient-to-r from-primary-500 via-accent-1-500 to-accent-2-500 rtl:bg-gradient-to-l" aria-hidden="true" />
      <div className="container-page grid gap-10 py-14 sm:grid-cols-2 lg:grid-cols-4">
        <Reveal className="sm:col-span-2 lg:col-span-1">
          <Logo variant="light" />
          <p className="mt-4 max-w-xs text-sm leading-relaxed text-secondary-200">
            {t('footer.tagline', 'One platform. Every school. Better learning.')}
          </p>
          <ul className="mt-6 flex gap-2">
            {socials.map((social, index) => (
              <li key={social.label}>
                <a
                  href="#"
                  onClick={(event) => event.preventDefault()}
                  aria-label={social.label}
                  className={`grid h-10 w-10 place-items-center rounded-full bg-white/10 text-white transition duration-300 hover:-translate-y-1 hover:scale-110 focus-visible:ring-white focus-visible:ring-offset-secondary-900 ${HOVERS[index % HOVERS.length]}`}
                >
                  <social.icon className="h-[18px] w-[18px]" />
                </a>
              </li>
            ))}
          </ul>
        </Reveal>

        <Reveal as="nav" delay={90} aria-label={t('footer.quickLinks', 'Quick links')}>
          <h3 className="text-base font-semibold text-white">{t('footer.quickLinks', 'Quick links')}</h3>
          <ul className="mt-4 space-y-2.5 text-sm">
            {links.map((link) => (
              <li key={link.to}>
                <Link to={link.to} className="text-secondary-200 transition hover:translate-x-1 hover:text-accent-2-300 focus-visible:ring-white focus-visible:ring-offset-secondary-900 rtl:hover:-translate-x-1">
                  {link.label}
                </Link>
              </li>
            ))}
          </ul>
        </Reveal>

        <Reveal delay={180} className="lg:col-span-2">
          <h3 className="text-base font-semibold text-white">{t('footer.contact', 'Contact')}</h3>
          <ul className="mt-4 space-y-3 text-sm text-secondary-200">
            <li className="flex gap-3">
              <MapPin className="mt-0.5 h-4 w-4 shrink-0 text-accent-1-300" aria-hidden="true" />
              24 Innovation Avenue, Bab Ezzouar, Algiers, Algeria
            </li>
            <li className="flex gap-3">
              <Phone className="mt-0.5 h-4 w-4 shrink-0 text-accent-1-300" aria-hidden="true" />
              <a href="tel:+21323001234" dir="ltr" className="transition hover:text-accent-2-300">
                +213 23 00 12 34
              </a>
            </li>
            <li className="flex gap-3">
              <Mail className="mt-0.5 h-4 w-4 shrink-0 text-accent-1-300" aria-hidden="true" />
              <a href="mailto:hello@aulara.app" className="transition hover:text-accent-2-300">
                hello@aulara.app
              </a>
            </li>
          </ul>
        </Reveal>
      </div>
      <div className="border-t border-white/10">
        <p className="container-page py-6 text-center text-sm text-secondary-300">
          {t('footer.copyright', '© {year} Aulara. All rights reserved.', { year: formatNumber(new Date().getFullYear()).replace(/[,\s.]/g, '') })}
        </p>
      </div>
    </footer>
  );
}
