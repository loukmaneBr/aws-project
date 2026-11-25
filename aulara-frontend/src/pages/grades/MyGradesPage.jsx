import { Award } from 'lucide-react';
import { FeatureUnavailable } from '@/components/feature/FeatureUnavailable';
import { useI18n } from '@/hooks/useI18n';

/**
 * Student / parent grades. The backend has no grades endpoint, so there are no marks, averages or report card to show — and
 * the page does not pretend otherwise with zeros (`utils/features.js`). The student-and-parent route guard is unchanged.
 */
export default function MyGradesPage() {
  const { t } = useI18n();
  return (
    <FeatureUnavailable
      icon={Award}
      title={t('myGrades.title', 'Grades')}
      description={t('myGrades.subtitleUnavailable', 'Marks and report card.')}
      reason={t('feature.myGradesReason', 'Grades are not available yet: the school server does not store marks, so there is nothing to show. They will appear here as soon as the server supports it.')}
    />
  );
}
