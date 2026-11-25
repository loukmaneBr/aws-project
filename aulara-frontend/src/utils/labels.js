/**
 * Translated labels for enumerated values. Every t() call uses a literal key so
 * `npm run i18n` can extract it; components call e.g. roleLabels(t)[role].
 */
export const roleLabels = (t) => ({
  super_admin: t('roles.super_admin', 'Super Admin'),
  school_admin: t('roles.school_admin', 'School Admin'),
  teacher: t('roles.teacher', 'Teacher'),
  student: t('roles.student', 'Student'),
  parent: t('roles.parent', 'Parent'),
});

/** The API's own roles: a school has an owner, administrators, branch managers and front-desk staff — not one "School Admin". */
export const apiRoleLabels = (t) => ({
  PLATFORM_ADMIN: t('roles.super_admin', 'Super Admin'),
  OWNER: t('roles.owner', 'Owner'),
  ORG_ADMIN: t('roles.org_admin', 'Administrator'),
  BRANCH_MANAGER: t('roles.branch_manager', 'Branch manager'),
  STAFF: t('roles.staff', 'Front desk'),
  TEACHER: t('roles.teacher', 'Teacher'),
  PARENT: t('roles.parent', 'Parent'),
  STUDENT: t('roles.student', 'Student'),
});

/** The powers an owner or administrator can delegate to branch managers, front desk and teachers. */
export const capabilityLabels = (t) => ({
  RECORD_PAYMENT: t('capability.recordPayment', 'Record payments'),
  VIEW_FINANCE: t('capability.viewFinance', 'See finance figures and debtors'),
  MARK_ATTENDANCE: t('capability.markAttendance', 'Mark attendance'),
  MANAGE_SESSIONS: t('capability.manageSessions', 'Manage sessions and the timetable'),
  MANAGE_SCHEDULE_TEMPLATES: t('capability.manageTemplates', 'Manage timetable templates'),
  DECIDE_CHANGE_REQUESTS: t('capability.decideRequests', 'Decide change requests'),
  MANAGE_ENROLLMENTS: t('capability.manageEnrollments', 'Enrol and withdraw students'),
  MANAGE_COURSES: t('capability.manageCourses', 'Manage courses'),
  MANAGE_ROOMS: t('capability.manageRooms', 'Manage rooms'),
  RUN_REPORTS: t('capability.runReports', 'Run reports'),
  MANAGE_SUBSCRIPTIONS: t('capability.manageSubscriptions', 'Create and renew student plans'),
});

export const presetLabels = (t) => ({
  RECEPTION: t('preset.reception', 'Front desk'),
  FINANCE: t('preset.finance', 'Finance desk'),
  BRANCH_LEAD: t('preset.branchLead', 'Branch lead'),
});

/** What to call this signed-in person: their real API role, else the (mock) screen role. */
export const roleLabelOf = (t, user) => apiRoleLabels(t)[user?.apiRole] ?? roleLabels(t)[user?.role] ?? '';

export const levelLabels = (t) => ({
  Kindergarten: t('levels.kindergarten', 'Kindergarten'),
  Primary: t('levels.primary', 'Primary'),
  Middle: t('levels.middle', 'Middle School'),
  High: t('levels.high', 'High School'),
  Vocational: t('levels.vocational', 'Vocational'),
});

export const levelLabel = (t, name) => levelLabels(t)[name] ?? name;

export const dayLabels = (t) => ({
  mon: t('days.mon', 'Monday'),
  tue: t('days.tue', 'Tuesday'),
  wed: t('days.wed', 'Wednesday'),
  thu: t('days.thu', 'Thursday'),
  fri: t('days.fri', 'Friday'),
  sat: t('days.sat', 'Saturday'),
  sun: t('days.sun', 'Sunday'),
});

export const audienceLabels = (t) => ({
  all: t('audience.all', 'Everyone'),
  teachers: t('audience.teachers', 'Teachers'),
  students: t('audience.students', 'Students'),
  parents: t('audience.parents', 'Parents'),
});

export const mentionLabels = (t) => ({
  excellent: t('grades.mention.excellent', 'Excellent'),
  veryGood: t('grades.mention.veryGood', 'Very good'),
  good: t('grades.mention.good', 'Good'),
  fair: t('grades.mention.fair', 'Satisfactory'),
  insufficient: t('grades.mention.insufficient', 'Needs improvement'),
});

/** A scheduled session's lifecycle (`PLANNED | COMPLETED | CANCELLED | RESCHEDULED`) — one wording for every screen. */
export const SESSION_STATUS_TONE = { PLANNED: 'success', COMPLETED: 'neutral', CANCELLED: 'danger', RESCHEDULED: 'warning' };
export const sessionStatusLabels = (t) => ({
  PLANNED: t('timetable.planned', 'Scheduled'),
  COMPLETED: t('timetable.completed', 'Completed'),
  CANCELLED: t('timetable.cancelled', 'Cancelled'),
  RESCHEDULED: t('timetable.rescheduled', 'Rescheduled'),
});
