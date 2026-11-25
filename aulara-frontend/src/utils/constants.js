export const ROLES = {
  SUPER_ADMIN: 'super_admin',
  SCHOOL_ADMIN: 'school_admin',
  TEACHER: 'teacher',
  STUDENT: 'student',
  PARENT: 'parent',
};

export const ADMIN_ROLES = [ROLES.SUPER_ADMIN, ROLES.SCHOOL_ADMIN];
export const FAMILY_ROLES = [ROLES.STUDENT, ROLES.PARENT];
export const ALL_ROLES = Object.values(ROLES);

/** School week (Monday → Friday). Labels come from i18n: days.mon … days.fri */
export const DAYS = ['mon', 'tue', 'wed', 'thu', 'fri'];

export const PERIODS = [
  { id: 0, start: '08:00', end: '09:00' },
  { id: 1, start: '09:00', end: '10:00' },
  { id: 2, start: '10:15', end: '11:15' },
  { id: 3, start: '11:15', end: '12:15' },
  { id: 4, start: '13:30', end: '14:30' },
  { id: 5, start: '14:30', end: '15:30' },
];

export const TERMS = ['T1', 'T2', 'T3'];
/** Terms that already have marks in the mock data. */
export const GRADED_TERMS = ['T1', 'T2'];
export const GRADE_MAX = 20;
export const PASS_MARK = 10;

export const ATTENDANCE_STATUSES = ['present', 'absent', 'late', 'excused'];

/**
 * The login box's "school" for the platform operator (Super Admin), who belongs to no school. The backend reserves
 * this word as a school slug, so it can never collide with a real school.
 */
export const PLATFORM_SLUG = 'platform';

export const STORAGE_KEYS = {
  session: 'aulara.session',
  lang: 'aulara.lang',
  child: 'aulara.child',
  /** 'light' | 'dark'; absent means "follow the operating system". */
  scheme: 'aulara.scheme',
};

export const LANGUAGES = [
  { code: 'en', label: 'English', short: 'EN', dir: 'ltr' },
  { code: 'fr', label: 'Français', short: 'FR', dir: 'ltr' },
  { code: 'ar', label: 'العربية', short: 'AR', dir: 'rtl' },
];
