import { ClipboardList } from 'lucide-react';
import { FeatureUnavailable } from '@/components/feature/FeatureUnavailable';
import { useI18n } from '@/hooks/useI18n';

/**
 * Teacher assignments. The backend has no assignments endpoint, so nothing can be created, listed or submitted: the page says
 * so and offers no form (`utils/features.js`). The teacher-only route guard is unchanged.
 */
export default function AssignmentsPage() {
  const { t } = useI18n();
  return (
    <FeatureUnavailable
      icon={ClipboardList}
      title={t('assignments.title', 'Assignments')}
      description={t('assignments.subtitle', 'Homework and projects you have set.')}
      reason={t('feature.assignmentsReason', 'Assignments are not available yet: the school server cannot store homework, so none can be created or listed. This page will work as soon as the server supports it.')}
    />
  );
}
