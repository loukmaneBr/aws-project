import { Award } from 'lucide-react';
import { FeatureUnavailable } from '@/components/feature/FeatureUnavailable';
import { useI18n } from '@/hooks/useI18n';

/**
 * Admin grades hub (gradebook, report cards, class averages). The backend has no grades endpoint yet, so the page says so
 * instead of showing the sample database; the route and its administrator-only guard are unchanged (`utils/features.js`).
 */
export default function GradesPage() {
  const { t } = useI18n();
  return (
    <FeatureUnavailable
      icon={Award}
      title={t('grades.title', 'Grades')}
      description={t('grades.subtitle', 'Gradebook, report cards and class averages.')}
      reason={t('feature.gradesReason', 'Grades are not available yet: the school server does not store marks, so there is nothing to show. This page will work as soon as the server supports it.')}
    />
  );
}
