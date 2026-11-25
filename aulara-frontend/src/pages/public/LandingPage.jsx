import { AboutSection } from '@/components/landing/AboutSection';
import { ContactSection } from '@/components/landing/ContactSection';
import { Hero } from '@/components/landing/Hero';
import { PricingSection } from '@/components/landing/PricingSection';
import { SchoolsSection } from '@/components/landing/SchoolsSection';

export default function LandingPage() {
  return (
    <>
      <Hero />
      <SchoolsSection />
      <PricingSection />
      <AboutSection />
      <ContactSection />
    </>
  );
}
