import { BillingSettingsTab } from '@/components/settings/BillingSettingsTab';
import { PageHeader } from '@/components/ui/PageHeader';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { isOwner } from '@/utils/permissions';

/**
 * The school's own plan with Aulara — the plan and its limits, usage, the plans on offer and (for the owner alone) the subscription and its
 * invoices. It used to be a tab of Settings. What families pay the school is the Payments page.
 */
export default function BillingPage() {
  const { t } = useI18n();
  const { user } = useAuth();
  return (
    <>
      <PageHeader
        title={t('nav.billing', 'Billing')}
        description={
          isOwner(user)
            ? t('billing.pageHintOwner', 'Your school’s plan with Aulara: its limits and usage, the subscription and its invoices.')
            : t('billing.pageHintAdmin', 'Your school’s plan with Aulara: its limits and usage, and the plans on offer.')
        }
      />
      <BillingSettingsTab />
    </>
  );
}
