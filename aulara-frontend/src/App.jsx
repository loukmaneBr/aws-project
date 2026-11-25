import { lazy, Suspense } from 'react';
import { Navigate, Route, Routes, useParams } from 'react-router-dom';
import DashboardLayout from '@/layouts/DashboardLayout';
import PublicLayout from '@/layouts/PublicLayout';
import { GuestRoute, ProtectedRoute, RequireSchool } from '@/routes/ProtectedRoute';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { ALL_ROLES, FAMILY_ROLES, ROLES } from '@/utils/constants';

// Public site and auth stay in the main bundle (first paint); the app itself is split per page.
import LandingPage from '@/pages/public/LandingPage';
import NotFoundPage from '@/pages/public/NotFoundPage';
import SchoolPublicPage from '@/pages/public/SchoolPublicPage';
import ForgotPasswordPage from '@/pages/auth/ForgotPasswordPage';
import LoginPage from '@/pages/auth/LoginPage';
import SignupPage from '@/pages/auth/SignupPage';
import ResetPasswordPage from '@/pages/auth/ResetPasswordPage';
import VerifySignupPage from '@/pages/auth/VerifySignupPage';

const DashboardHome = lazy(() => import('@/pages/dashboard/DashboardHome'));
const SchoolsPage = lazy(() => import('@/pages/superadmin/SchoolsPage'));
const SchoolDetailPage = lazy(() => import('@/pages/superadmin/SchoolDetailPage'));
const SignupsPage = lazy(() => import('@/pages/superadmin/SignupsPage'));
const PlatformNotificationsPage = lazy(() => import('@/pages/superadmin/PlatformNotificationsPage'));
const PlansPage = lazy(() => import('@/pages/superadmin/PlansPage'));
const DirectoryPage = lazy(() => import('@/pages/superadmin/DirectoryPage'));
const AuditPage = lazy(() => import('@/pages/superadmin/AuditPage'));
const UsersPage = lazy(() => import('@/pages/people/UsersPage'));
const CoursesPage = lazy(() => import('@/pages/management/CoursesPage'));
const MyCoursesPage = lazy(() => import('@/pages/family/MyCoursesPage'));
const BranchesPage = lazy(() => import('@/pages/management/BranchesPage'));
const EnrollmentPage = lazy(() => import('@/pages/enrollment/EnrollmentPage'));
const SchedulePage = lazy(() => import('@/pages/schedule/SchedulePage'));
const OrganizationPage = lazy(() => import('@/pages/organization/OrganizationPage'));
const BillingPage = lazy(() => import('@/pages/billing/BillingPage'));
const AuditLogPage = lazy(() => import('@/pages/audit/AuditLogPage'));
const TimetablePage = lazy(() => import('@/pages/timetable/TimetablePage'));
const AttendancePage = lazy(() => import('@/pages/attendance/AttendancePage'));
const MyAttendancePage = lazy(() => import('@/pages/attendance/MyAttendancePage'));
const GradesPage = lazy(() => import('@/pages/grades/GradesPage'));
const GradeEntryPage = lazy(() => import('@/pages/grades/GradeEntryPage'));
const MyGradesPage = lazy(() => import('@/pages/grades/MyGradesPage'));
const FeesPage = lazy(() => import('@/pages/fees/FeesPage'));
const PaymentsPage = lazy(() => import('@/pages/fees/PaymentsPage'));
const ReportsPage = lazy(() => import('@/pages/reports/ReportsPage'));
const StudentPlansPage = lazy(() => import('@/pages/plans/StudentPlansPage'));
const MyPlansPage = lazy(() => import('@/pages/family/MyPlansPage'));
const NotificationsPage = lazy(() => import('@/pages/notifications/NotificationsPage'));
const MyClassesPage = lazy(() => import('@/pages/teacher/MyClassesPage'));
const AssignmentsPage = lazy(() => import('@/pages/teacher/AssignmentsPage'));
const SettingsPage = lazy(() => import('@/pages/settings/SettingsPage'));

function PageFallback() {
  const { t } = useI18n();
  return (
    <div className="grid min-h-[40vh] place-items-center" role="status" aria-label={t('common.loading', 'Loading')}>
      <span className="h-8 w-8 animate-spin rounded-full border-2 border-primary-200 border-t-primary-500 dark:border-primary-500/30" />
    </div>
  );
}

/**
 * Route map. Guards compose as nested layout routes:
 *   ProtectedRoute            → must be signed in
 *   ProtectedRoute roles=[…]  → must have one of the roles (else back to the dashboard)
 *   RequireSchool             → the signed-in school user's school must be known
 */
/** Old address of a calendar section (rooms, holidays) → its tab of Schedule. */
function StructureRedirect() {
  const { section } = useParams();
  return <Navigate to={section === 'holidays' ? '/app/schedule?tab=holidays' : '/app/schedule?tab=rooms'} replace />;
}

/** A teacher, a parent or a student keeps their own timetable page; the school's staff reach the timetable as a tab of Schedule. */
function OwnTimetable() {
  const { user } = useAuth();
  return user.role === ROLES.SCHOOL_ADMIN ? <Navigate to="/app/schedule" replace /> : <TimetablePage />;
}

export default function App() {
  return (
    <Suspense fallback={<PageFallback />}>
      <Routes>
        <Route element={<PublicLayout />}>
          <Route path="/" element={<LandingPage />} />
          <Route path="/schools/:slug" element={<SchoolPublicPage />} />
          <Route path="*" element={<NotFoundPage />} />
        </Route>

        <Route element={<GuestRoute />}>
          <Route path="/login" element={<LoginPage />} />
          <Route path="/forgot-password" element={<ForgotPasswordPage />} />
          <Route path="/signup" element={<SignupPage />} />
        </Route>

        {/* The emailed link works whether or not someone is signed in, so it is outside the guest guard. */}
        <Route path="/verify" element={<VerifySignupPage />} />
        {/* The password-reset email links to /reset?token=… (the backend's default link base); both spellings work, signed in or not. */}
        <Route path="/reset" element={<ResetPasswordPage />} />
        <Route path="/reset-password" element={<ResetPasswordPage />} />

        <Route path="/app" element={<ProtectedRoute />}>
          <Route element={<DashboardLayout />}>
            <Route index element={<DashboardHome />} />

            {/* Platform (Super Admin) */}
            <Route element={<ProtectedRoute roles={[ROLES.SUPER_ADMIN]} />}>
              <Route path="schools" element={<SchoolsPage />} />
              <Route path="schools/:id" element={<SchoolDetailPage />} />
              <Route path="signups" element={<SignupsPage />} />
              <Route path="platform-notifications" element={<PlatformNotificationsPage />} />
              <Route path="plans" element={<PlansPage />} />
              <Route path="directory" element={<DirectoryPage />} />
              <Route path="audit" element={<AuditPage />} />
            </Route>

            {/* NETWORK — the school's own organization, its branches and its people. Organization and Branches are for owners and administrators.
                An owner or an administrator sees everyone in Users; a branch manager or front-desk member gets the same page limited to students
                and parents (the server refuses them anything else). Teachers are a tab of Users: /teachers is the same page pre-filtered. */}
            <Route element={<ProtectedRoute roles={[ROLES.SCHOOL_ADMIN]} apiRoles={['OWNER', 'ORG_ADMIN', 'BRANCH_MANAGER', 'STAFF']} />}>
              <Route element={<RequireSchool />}>
                <Route path="users" element={<UsersPage />} />
              </Route>
            </Route>
            <Route element={<ProtectedRoute roles={[ROLES.SCHOOL_ADMIN]} apiRoles={['OWNER', 'ORG_ADMIN']} />}>
              <Route element={<RequireSchool />}>
                <Route path="organization" element={<OrganizationPage />} />
                <Route path="teachers" element={<UsersPage initialRole="TEACHER" />} />
                {/* The school's branches: read by everyone (the filters), added and edited by owners and administrators only. */}
                <Route path="branches" element={<BranchesPage />} />
              </Route>
            </Route>

            {/* TEACHING — Courses (with their groups), Enrollments, Schedule (timetable, templates, rooms, holidays, change requests), Attendance.
                A teacher never gets these: teachers work only on their own sessions. The old addresses of what became a tab of Schedule lead there. */}
            <Route element={<ProtectedRoute roles={[ROLES.SCHOOL_ADMIN]} apiRoles={['OWNER', 'ORG_ADMIN', 'BRANCH_MANAGER', 'STAFF']} />}>
              <Route element={<RequireSchool />}>
                <Route path="courses" element={<CoursesPage />} />
                <Route path="schedule" element={<SchedulePage />} />
                <Route path="structure" element={<Navigate to="/app/schedule?tab=rooms" replace />} />
                <Route path="structure/:section" element={<StructureRedirect />} />
                <Route path="change-requests" element={<Navigate to="/app/schedule?tab=requests" replace />} />
                <Route path="classes" element={<Navigate to="/app/enrollment" replace />} />
                <Route path="classes/:id" element={<Navigate to="/app/enrollment" replace />} />
              </Route>
            </Route>
            {/* Enrollments: putting students in a group. The server needs MANAGE_ENROLLMENTS (owners and administrators
                always have it), so the route asks for it too; anyone without it is sent back to the dashboard. */}
            <Route element={<ProtectedRoute roles={[ROLES.SCHOOL_ADMIN]} apiRoles={['OWNER', 'ORG_ADMIN', 'BRANCH_MANAGER', 'STAFF']} capability="MANAGE_ENROLLMENTS" />}>
              <Route element={<RequireSchool />}>
                <Route path="enrollment" element={<EnrollmentPage />} />
              </Route>
            </Route>

            {/* REVENUE — Subscriptions (plans and the requests families send: the server answers these to owners and administrators only),
                Payments (every staff role; the page shows its own "not available" state without the capability) and Billing (the school's own plan). */}
            <Route element={<ProtectedRoute roles={[ROLES.SCHOOL_ADMIN]} apiRoles={['OWNER', 'ORG_ADMIN']} />}>
              <Route element={<RequireSchool />}>
                <Route path="subscriptions" element={<StudentPlansPage />} />
                <Route path="student-plans" element={<Navigate to="/app/subscriptions" replace />} />
                <Route path="billing" element={<BillingPage />} />
                {/* OVERSIGHT — the five audit trails in one page (owners and administrators). */}
                <Route path="audit-log" element={<AuditLogPage />} />
              </Route>
            </Route>
            <Route element={<ProtectedRoute roles={[ROLES.SCHOOL_ADMIN]} />}>
              <Route element={<RequireSchool />}>
                <Route path="fees" element={<FeesPage />} />
                <Route path="reports" element={<ReportsPage />} />
                <Route path="grades" element={<GradesPage />} />
              </Route>
            </Route>

            {/* Admin + teacher */}
            <Route element={<ProtectedRoute roles={[ROLES.SCHOOL_ADMIN, ROLES.TEACHER]} />}>
              <Route element={<RequireSchool />}>
                <Route path="attendance" element={<AttendancePage />} />
              </Route>
            </Route>

            {/* Teacher */}
            <Route element={<ProtectedRoute roles={[ROLES.TEACHER]} />}>
              <Route path="my-classes" element={<MyClassesPage />} />
              <Route path="assignments" element={<AssignmentsPage />} />
              <Route path="grade-entry" element={<GradeEntryPage />} />
            </Route>

            {/* Student + parent */}
            <Route element={<ProtectedRoute roles={FAMILY_ROLES} />}>
              <Route path="my-courses" element={<MyCoursesPage />} />
              <Route path="my-plans" element={<MyPlansPage />} />
              <Route path="my-grades" element={<MyGradesPage />} />
              <Route path="my-attendance" element={<MyAttendancePage />} />
              <Route path="payments" element={<PaymentsPage />} />
            </Route>

            {/* Everyone signed in */}
            <Route element={<ProtectedRoute roles={ALL_ROLES} />}>
              <Route element={<RequireSchool />}>
                <Route path="timetable" element={<OwnTimetable />} />
                <Route path="notifications" element={<NotificationsPage />} />
                {/* The old sample announcements board is gone: notices are notifications now. */}
                <Route path="announcements" element={<Navigate to="/app/notifications" replace />} />
              </Route>
              <Route path="settings" element={<SettingsPage />} />
            </Route>

            <Route path="*" element={<Navigate to="/app" replace />} />
          </Route>
        </Route>
      </Routes>
    </Suspense>
  );
}
