import { LayoutDashboard } from 'lucide-react';
import { Button } from '@/components/ui/Button';
import { Card } from '@/components/ui/Card';
import { EmptyState } from '@/components/ui/EmptyState';
import { PageHeader } from '@/components/ui/PageHeader';
import { useI18n } from '@/hooks/useI18n';

/**
 * What a page shows when the backend cannot serve its feature yet (see `utils/features.js`). It keeps the page's own title, says
 * plainly that the feature is not available and why, and leads back to the dashboard — no empty table, no zero, no button that
 * would pretend to save something.
 */
export function FeatureUnavailable({ icon, title, description, reason }) {
  const { t } = useI18n();
  return (
    <>
      <PageHeader title={title} description={description} />
      <Card>
        <EmptyState
          icon={icon}
          title={t('feature.unavailableTitle', 'Not available yet')}
          description={reason}
          action={
            <Button variant="outline" icon={LayoutDashboard} to="/app">
              {t('feature.backToDashboard', 'Back to the dashboard')}
            </Button>
          }
          className="py-16"
        />
      </Card>
    </>
  );
}
