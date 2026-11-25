import { useAuth } from '@/hooks/useAuth';
import { ROLES } from '@/utils/constants';
import FamilyDashboard from './FamilyDashboard';
import SchoolAdminDashboard from './SchoolAdminDashboard';
import SuperAdminDashboard from './SuperAdminDashboard';
import TeacherDashboard from './TeacherDashboard';

/** /app — shows the dashboard that matches the signed-in role. The platform operator has no school, so only ever the platform one. */
export default function DashboardHome() {
  const { user } = useAuth();

  switch (user.role) {
    case ROLES.SUPER_ADMIN:
      return <SuperAdminDashboard />;
    case ROLES.SCHOOL_ADMIN:
      return <SchoolAdminDashboard />;
    case ROLES.TEACHER:
      return <TeacherDashboard />;
    default:
      return <FamilyDashboard />;
  }
}
