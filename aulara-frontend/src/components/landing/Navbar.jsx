import { useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { Menu, X } from 'lucide-react';
import { DarkModeToggle } from '@/components/common/DarkModeToggle';
import { LanguageSwitcher } from '@/components/common/LanguageSwitcher';
import { Button } from '@/components/ui/Button';
import { Logo } from '@/components/ui/Logo';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { useScrollSpy } from '@/hooks/useScrollSpy';
import { cn } from '@/utils/cn';

const SECTIONS = ['home', 'schools', 'pricing', 'about', 'contact'];

/** Sticky public navbar with scroll-spy, language switcher, Login button and a mobile menu. */
export function Navbar() {
  const { t } = useI18n();
  const { user } = useAuth();
  const { pathname } = useLocation();
  const navigate = useNavigate();
  const [open, setOpen] = useState(false);
  const onLanding = pathname === '/';
  const active = useScrollSpy(SECTIONS, onLanding);

  const links = [
    { id: 'home', label: t('nav.home', 'Home') },
    { id: 'schools', label: t('nav.schools', 'Schools') },
    { id: 'pricing', label: t('nav.pricing', 'Pricing') },
    { id: 'about', label: t('nav.about', 'About Us') },
    { id: 'contact', label: t('nav.contact', 'Contact Us') },
  ];

  // On the landing page scroll smoothly in place; from anywhere else, navigate and let PublicLayout scroll.
  const go = (id) => (event) => {
    setOpen(false);
    if (!onLanding) return;
    event.preventDefault();
    if (id === 'home') {
      navigate('/', { replace: true });
      window.scrollTo({ top: 0, behavior: 'smooth' });
    } else {
      document.getElementById(id)?.scrollIntoView({ behavior: 'smooth', block: 'start' });
      window.history.replaceState(null, '', `/#${id}`);
    }
  };

  const linkClass = (id) =>
    cn(
      'rounded-lg px-3 py-2 text-sm font-medium transition',
      onLanding && active === id ? 'bg-primary-50 text-primary-700 dark:bg-primary-500/10 dark:text-primary-300' : 'text-slate-600 hover:bg-slate-50 hover:text-slate-900',
    );

  return (
    <header className="sticky top-0 z-40 bg-surface shadow-nav">
      <div className="container-page flex h-16 items-center justify-between gap-4 lg:h-[4.5rem]">
        <Logo />

        <nav aria-label={t('nav.mainNavigation', 'Main navigation')} className="hidden items-center gap-1 lg:flex">
          {links.map((link) => (
            <Link
              key={link.id}
              to={link.id === 'home' ? '/' : `/#${link.id}`}
              onClick={go(link.id)}
              aria-current={onLanding && active === link.id ? 'true' : undefined}
              className={linkClass(link.id)}
            >
              {link.label}
            </Link>
          ))}
        </nav>

        <div className="flex items-center gap-3">
          <DarkModeToggle />
          <LanguageSwitcher className="hidden sm:inline-flex" />
          {!user && (
            <Button to="/signup" variant="outline" className="hidden md:inline-flex">
              {t('nav.registerSchool', 'Register your school')}
            </Button>
          )}
          <Button to={user ? '/app' : '/login'} className="hidden sm:inline-flex">
            {user ? t('nav.dashboard', 'Dashboard') : t('nav.login', 'Login')}
          </Button>
          <button
            type="button"
            className="grid h-10 w-10 place-items-center rounded-lg text-slate-700 hover:bg-slate-100 lg:hidden"
            aria-expanded={open}
            aria-controls="mobile-menu"
            aria-label={open ? t('nav.closeMenu', 'Close menu') : t('nav.openMenu', 'Open menu')}
            onClick={() => setOpen((value) => !value)}
          >
            {open ? <X className="h-6 w-6" aria-hidden="true" /> : <Menu className="h-6 w-6" aria-hidden="true" />}
          </button>
        </div>
      </div>

      {open && (
        <div id="mobile-menu" className="animate-fade-in border-t border-slate-100 bg-surface lg:hidden">
          <nav aria-label={t('nav.mainNavigation', 'Main navigation')} className="container-page flex flex-col gap-1 py-4">
            {links.map((link) => (
              <Link
                key={link.id}
                to={link.id === 'home' ? '/' : `/#${link.id}`}
                onClick={go(link.id)}
                className={cn(linkClass(link.id), 'py-3 text-base')}
              >
                {link.label}
              </Link>
            ))}
            <div className="mt-3 flex items-center justify-between gap-3 border-t border-slate-100 pt-4">
              <LanguageSwitcher />
              {!user && (
                <Button to="/signup" variant="outline" onClick={() => setOpen(false)}>
                  {t('nav.registerSchool', 'Register your school')}
                </Button>
              )}
              <Button to={user ? '/app' : '/login'} onClick={() => setOpen(false)}>
                {user ? t('nav.dashboard', 'Dashboard') : t('nav.login', 'Login')}
              </Button>
            </div>
          </nav>
        </div>
      )}
    </header>
  );
}
