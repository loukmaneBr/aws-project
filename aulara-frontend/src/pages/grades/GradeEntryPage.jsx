import { NotebookPen } from 'lucide-react';
import { FeatureUnavailable } from '@/components/feature/FeatureUnavailable';
import { useI18n } from '@/hooks/useI18n';

/**
 * Teacher grade entry. The backend has no grades endpoint and no grading permission for teachers, so there is nothing to enter
 * marks into: the page explains that and offers no form (`utils/features.js`). The teacher-only route guard is unchanged.
 */
export default function GradeEntryPage() {
  const { t } = useI18n();
  return (
    <FeatureUnavailable
      icon={NotebookPen}
      title={t('nav.gradeEntry', 'Grade entry')}
      description={t('gradeEntry.subtitle', 'Marks are out of 20. The exam counts twice in the term average.')}
      reason={t('feature.gradeEntryReason', 'Grade entry is not available yet: the school server cannot record marks, so no mark can be saved. This page will work as soon as the server supports it.')}
    />
  );
}
