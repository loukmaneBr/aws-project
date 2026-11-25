import {
  Award,
  Bell,
  Building2,
  CalendarCheck,
  CalendarDays,
  ChartColumn,
  ClipboardCheck,
  ClipboardList,
  CreditCard,
  Globe,
  GraduationCap,
  Inbox,
  LayoutDashboard,
  LayoutGrid,
  NotebookPen,
  Receipt,
  School,
  ScrollText,
  Settings,
  Ticket,
  UserRoundCheck,
  Users,
} from 'lucide-react';
import { ROLES } from '@/utils/constants';
import { isFeatureAvailable } from '@/utils/features';
import { hasCapability, isAdminRole, isBranchScoped } from '@/utils/permissions';

const item = (to, icon, label, extra) => ({ to, icon, label, ...extra });
/** An entry for a feature the backend cannot serve yet is left out of the sidebar (its route still explains why if opened). */
const whenAvailable = (feature, entry) => (isFeatureAvailable(feature) ? [entry] : []);

/**
 * Sidebar sections for a role. The platform operator is outside every school, so it only ever sees platform pages.
 *
 * The school's own sidebar (owner, administrators, branch managers, front desk) is one fixed order — Dashboard; NETWORK (Organization, Branches,
 * Users); TEACHING (Courses, Enrollments, Schedule, Attendance); REVENUE (Subscriptions, Payments, Billing); OVERSIGHT (Notifications, Reports,
 * Audit log); Settings. Every feature lives in exactly one place: what is a tab of a page (the timetable's templates, rooms, holidays and change
 * requests are tabs of Schedule; the five audit trails are sources of the Audit log; the plan requests are a tab of Subscriptions…) has no sidebar
 * entry of its own. An entry shows only to the roles and capabilities the page itself allows.
 */
export function buildNavigation(t, user) {
  const { role, apiRole } = user;
  const mayManagePeople = isAdminRole(apiRole);
  // Branch managers and front desk work with students and parents (the People page, limited to families for them).
  const mayManageFamilies = mayManagePeople || apiRole === 'BRANCH_MANAGER' || apiRole === 'STAFF';
  // What each of these screens may show depends on what the server lets this person read, so an entry only appears when the
  // person holds the capability the screen needs (owners and administrators hold all of them).
  const mayEnrol = mayManageFamilies && hasCapability(user, 'MANAGE_ENROLLMENTS');
  // The report endpoints are school-wide: a person limited to some branches is refused none of them by the server, but would
  // see the whole school's figures, so the Reports page shows them nothing and the sidebar does not offer it.
  const mayReport = mayManageFamilies && !isBranchScoped(user) && (hasCapability(user, 'RUN_REPORTS') || hasCapability(user, 'VIEW_FINANCE'));
  // Viewing or marking a session's attendance needs MARK_ATTENDANCE (the server refuses everyone else but the session's teacher).
  const mayMarkAttendance = mayManageFamilies && hasCapability(user, 'MARK_ATTENDANCE');
  const mayHandleMoney = mayManageFamilies && (hasCapability(user, 'VIEW_FINANCE') || hasCapability(user, 'RECORD_PAYMENT'));
  // Front desk and branch managers work with students and parents (the only people the server lets them list): the page is theirs under that name.
  const usersLabel = mayManagePeople ? t('nav.users', 'Users') : t('nav.studentsParents', 'Students and parents');
  // A teacher works only on their own sessions: their menu is fixed and never grows with capabilities (they hold none, see utils/permissions.js).
  const dashboard = item('/app', LayoutDashboard, t('nav.dashboard', 'Dashboard'), { end: true });
  const settings = { id: 'account', label: t('nav.account', 'Account'), items: [item('/app/settings', Settings, t('nav.settings', 'Settings'))] };
  const communication = {
    id: 'communication',
    label: t('nav.communication', 'Communication'),
    items: [
      item('/app/notifications', Bell, t('nav.notifications', 'Notifications')),
    ],
  };

  const schoolManagement = [
    { id: 'overview', label: null, items: [dashboard] },
    {
      id: 'network',
      label: t('nav.network', 'Network'),
      items: [
        ...(mayManagePeople ? [item('/app/organization', School, t('nav.organization', 'Organization'))] : []),
        ...(mayManagePeople ? [item('/app/branches', Building2, t('nav.branches', 'Branches'))] : []),
        ...(mayManageFamilies ? [item('/app/users', Users, usersLabel)] : []),
      ],
    },
    {
      id: 'teaching',
      label: t('nav.teachingSection', 'Teaching'),
      items: [
        ...(mayManageFamilies ? [item('/app/courses', GraduationCap, t('nav.courses', 'Courses'))] : []),
        ...(mayEnrol ? [item('/app/enrollment', UserRoundCheck, t('nav.enrollments', 'Enrollments'))] : []),
        ...(mayManageFamilies ? [item('/app/schedule', CalendarDays, t('nav.schedule', 'Schedule'))] : []),
        ...(mayMarkAttendance ? [item('/app/attendance', ClipboardCheck, t('nav.attendance', 'Attendance'))] : []),
        ...whenAvailable('grades', item('/app/grades', Award, t('nav.grades', 'Grades'))),
      ],
    },
    {
      id: 'revenue',
      label: t('nav.revenue', 'Revenue'),
      items: [
        ...(mayManagePeople ? [item('/app/subscriptions', Ticket, t('nav.subscriptions', 'Subscriptions'))] : []),
        ...(mayHandleMoney ? [item('/app/fees', Receipt, t('nav.payments', 'Payments'))] : []),
        ...(mayManagePeople ? [item('/app/billing', CreditCard, t('nav.billing', 'Billing'))] : []),
      ],
    },
    {
      id: 'oversight',
      label: t('nav.oversight', 'Oversight'),
      items: [
        item('/app/notifications', Bell, t('nav.notifications', 'Notifications'), { badge: 'unread' }),
        ...(mayReport ? [item('/app/reports', ChartColumn, t('nav.reports', 'Reports'))] : []),
        ...(mayManagePeople ? [item('/app/audit-log', ScrollText, t('nav.auditLog', 'Audit log'))] : []),
      ],
    },
    { id: 'account', label: null, items: [item('/app/settings', Settings, t('nav.settings', 'Settings'))] },
  ].filter((section) => section.items.length > 0);

  const family = [
    {
      id: 'learning',
      label: t('nav.learning', 'Learning'),
      items: [
        item('/app/timetable', CalendarDays, t('nav.schedule', 'Schedule')),
        item('/app/my-courses', GraduationCap, t('nav.myCourses', 'My courses')),
        item('/app/my-plans', Ticket, t('nav.myPlans', 'My plans')),
        ...whenAvailable('grades', item('/app/my-grades', Award, t('nav.myGrades', 'Grades'))),
        item('/app/my-attendance', CalendarCheck, t('nav.myAttendance', 'Attendance')),
        item('/app/payments', Receipt, t('nav.payments', 'Payments')),
      ],
    },
    communication,
  ];

  switch (role) {
    case ROLES.SUPER_ADMIN:
      return [
        {
          id: 'platform',
          label: t('nav.platform', 'Platform'),
          items: [
            dashboard,
            item('/app/platform-notifications', Bell, t('nav.notifications', 'Notifications')),
            item('/app/schools', Building2, t('nav.schoolsAdmin', 'Schools')),
            item('/app/signups', Inbox, t('nav.signups', 'Signup requests')),
            item('/app/plans', CreditCard, t('nav.plans', 'Subscription plans')),
            item('/app/directory', Globe, t('nav.directory', 'Public directory')),
            item('/app/audit', ScrollText, t('nav.audit', 'Audit log')),
          ],
        },
        settings,
      ];
    case ROLES.SCHOOL_ADMIN:
      return schoolManagement;
    case ROLES.TEACHER:
      return [
        { id: 'overview', label: t('nav.overview', 'Overview'), items: [dashboard] },
        {
          id: 'teaching',
          label: t('nav.teaching', 'Teaching'),
          items: [
            item('/app/my-classes', LayoutGrid, t('nav.myClasses', 'My classes')),
            item('/app/timetable', CalendarDays, t('nav.myTimetable', 'My timetable')),
            item('/app/attendance', ClipboardCheck, t('nav.attendance', 'Attendance')),
            ...whenAvailable('assignments', item('/app/assignments', ClipboardList, t('nav.assignments', 'Assignments'))),
            ...whenAvailable('grades', item('/app/grade-entry', NotebookPen, t('nav.gradeEntry', 'Grade entry'))),
          ],
        },
        communication,
        settings,
      ];
    default:
      return [{ id: 'overview', label: t('nav.overview', 'Overview'), items: [dashboard] }, ...family, settings];
  }
}
