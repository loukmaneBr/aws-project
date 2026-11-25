// Step 17, stage E: which screens use each function (import graph up to the page files), and which roles that makes (Step 16 menus) + the probes.
import { readFileSync, readdirSync, writeFileSync, existsSync } from 'node:fs';
import { join, dirname, resolve } from 'node:path';
const SP = 'C:/Users/samsung/AppData/Local/Temp/claude/C--Users-samsung-Aulara/f531a200-b9ad-4e45-9e16-e845a0fefd01/scratchpad';
const FRONT = 'C:/Users/samsung/Aulara';
const SRC = `${FRONT}/src`;
const joined = JSON.parse(readFileSync(`${SP}/cov17-joined.json`, 'utf8'));
const unix = (p) => p.split('\\').join('/');

// ---- files and imports
const files = [];
const walk = (d) => { for (const e of readdirSync(d, { withFileTypes: true })) { const p = unix(join(d, e.name)); if (e.isDirectory()) walk(p); else if (/\.jsx?$/.test(e.name) && !p.includes('/i18n/locales/')) files.push(p); } };
walk(SRC);
const text = new Map(files.map((f) => [f, readFileSync(f, 'utf8').split('\r\n').join('\n')]));
const resolveImport = (from, spec) => {
  let base = null;
  if (spec.startsWith('@/')) base = `${SRC}/${spec.slice(2)}`;
  else if (spec.startsWith('.')) base = unix(resolve(dirname(from), spec));
  else return null;
  for (const c of [base, `${base}.jsx`, `${base}.js`, `${base}/index.jsx`, `${base}/index.js`]) if (existsSync(c) && files.includes(unix(c))) return unix(c);
  return null;
};
const importers = new Map(); // file -> Set of files that import it
for (const [f, t] of text) {
  for (const m of t.matchAll(/(?:import|export)[^'"`;]*?from\s*['"]([^'"]+)['"]|import\(\s*['"]([^'"]+)['"]\s*\)/g)) {
    const target = resolveImport(f, m[1] ?? m[2]);
    if (target) { if (!importers.has(target)) importers.set(target, new Set()); importers.get(target).add(f); }
  }
}

// ---- roles by file / route (measured in Step 16)
// (A teacher holds no capabilities since 2026-10-11, so there is no "teacher with reception" any more.)
const ALL_SCHOOL = ['OWN', 'ADM', 'BM', 'BM0', 'REC', 'FIN', 'STF0', 'TCH', 'PAR', 'STU'];
const DESK = ['OWN', 'ADM', 'BM', 'BM0', 'REC', 'FIN', 'STF0'];
const ROUTE_ROLES = {
  '/': ['PUB'], '/schools/:slug': ['PUB'], '/login': ['PUB'], '/forgot-password': ['PUB'], '/signup': ['PUB'], '/verify': ['PUB'], '/reset': ['PUB'], '/reset-password': ['PUB'],
  '/app': ALL_SCHOOL.concat(['PLT']),
  '/app/schools': ['PLT'], '/app/schools/:id': ['PLT'], '/app/signups': ['PLT'], '/app/platform-notifications': ['PLT'], '/app/plans': ['PLT'], '/app/directory': ['PLT'], '/app/audit': ['PLT'],
  '/app/users': DESK, '/app/teachers': ['OWN', 'ADM'], '/app/branches': ['OWN', 'ADM'], '/app/organization': ['OWN', 'ADM'], '/app/courses': DESK, '/app/enrollment': ['OWN', 'ADM', 'BM', 'REC'],
  '/app/schedule': DESK /* its change-requests tab: OWN ADM BM */, '/app/timetable': ['TCH', 'PAR', 'STU'] /* the staff roles are sent to /app/schedule */, '/app/attendance': ['OWN', 'ADM', 'BM', 'REC', 'TCH'],
  '/app/reports': ['OWN', 'ADM', 'FIN'], '/app/fees': ['OWN', 'ADM', 'BM', 'REC', 'FIN'], '/app/subscriptions': ['OWN', 'ADM'], '/app/billing': ['OWN', 'ADM'], '/app/audit-log': ['OWN', 'ADM'], '/app/notifications': ALL_SCHOOL,
  '/app/settings': ALL_SCHOOL.concat(['PLT']), '/app/my-classes': ['TCH'], '/app/my-courses': ['PAR', 'STU'], '/app/my-plans': ['PAR', 'STU'], '/app/my-attendance': ['PAR', 'STU'], '/app/payments': ['PAR', 'STU'],
};
// components that belong to one kind of person whatever page hosts them
const FILE_ROLES = [
  [/pages\/dashboard\/SchoolAdminDashboard/, DESK, '/app'], [/pages\/dashboard\/TeacherDashboard/, ['TCH'], '/app'], [/pages\/dashboard\/FamilyDashboard/, ['PAR', 'STU'], '/app'], [/pages\/dashboard\/SuperAdminDashboard/, ['PLT'], '/app'],
  [/components\/settings\/SchoolSettingsTab/, ['OWN', 'ADM'], '/app/organization'], [/components\/settings\/BillingSettingsTab/, ['OWN', 'ADM'], '/app/billing'], [/components\/settings\/DataSettingsTab/, ['OWN'], '/app/organization'],
  [/components\/settings\/NotificationsSettingsTab/, ALL_SCHOOL, '/app/settings'], [/pages\/settings\/PersonalSettings/, ALL_SCHOOL, '/app/settings'],
  [/context\/AuthContext/, ALL_SCHOOL.concat(['PLT', 'PUB']), 'sign-in'], [/context\/TenantContext/, ALL_SCHOOL, 'every school page'], [/components\/layout\/(NotificationsMenu|Sidebar|ChildSwitcher)|layouts\//, ALL_SCHOOL.concat(['PLT']), 'app shell'],
  [/pages\/dashboard\/DashboardHome/, [], null],
  [/hooks\/useUnreadCount|hooks\/useSchoolCurrency|hooks\/useSchoolDashboard|hooks\/useTeacherDashboard|hooks\/useFamilyDashboard|hooks\/useFamilyChildren/, null, null],
];
// pages -> routes (from App.jsx)
const app = text.get(`${SRC}/App.jsx`);
const lazy = new Map(); // component name -> file
for (const m of app.matchAll(/const (\w+) = lazy\(\(\) => import\('([^']+)'\)\)/g)) lazy.set(m[1], resolveImport(`${SRC}/App.jsx`, m[2]));
for (const m of app.matchAll(/^import (\w+) from '([^']+)'/gm)) { const t = resolveImport(`${SRC}/App.jsx`, m[2]); if (t) lazy.set(m[1], t); }
const pageRoute = new Map(); // file -> Set of route patterns
let inApp = false;
for (const line of app.split('\n')) {
  if (/<Route path="\/app"/.test(line)) inApp = true;
  const m = line.match(/<Route (?:index|path="([^"]*)") element=\{<(\w+)/);
  if (!m) continue;
  const comp = m[2];
  if (!lazy.has(comp) || !lazy.get(comp)) continue;
  let p = m[1] ?? '';
  if (!p.startsWith('/')) p = inApp ? (p ? `/app/${p}` : '/app') : `/${p}`;
  if (p === '/*' || p === '*' || p === '/app/*') continue;
  const key = /^\/app\/structure\//.test(p) ? '/app/structure/:section' : p;
  if (!pageRoute.has(lazy.get(comp))) pageRoute.set(lazy.get(comp), new Set());
  pageRoute.get(lazy.get(comp)).add(key);
}

// the timetable route is rendered through OwnTimetable (not a lazy page): name its page file by hand
pageRoute.set(`${SRC}/pages/timetable/TimetablePage.jsx`, new Set(['/app/timetable']));
const screenOf = (file) => {
  // climb the importers until a page (or a role-specific file) is reached
  const seen = new Set([file]);
  const queue = [file];
  const roles = new Set();
  const routes = new Set();
  while (queue.length) {
    const f = queue.shift();
    const rule = FILE_ROLES.find(([re]) => re.test(f));
    if (rule && rule[1]) { rule[1].forEach((r) => roles.add(r)); routes.add(rule[2]); continue; }
    if (pageRoute.has(f)) { for (const r of pageRoute.get(f)) { routes.add(r); (ROUTE_ROLES[r] ?? []).forEach((x) => roles.add(x)); } continue; }
    for (const up of importers.get(f) ?? []) if (!seen.has(up)) { seen.add(up); queue.push(up); }
  }
  return { roles, routes };
};

// ---- the probes of the earlier steps: which principals were measured on the route
const PROBE_ROLE = { OWNER: 'OWN', ORG_ADMIN: 'ADM', BRANCH_MANAGER: 'BM', BM_NONE: 'BM0', STAFF_RECEPTION: 'REC', STAFF_FINANCE: 'FIN', STAFF_BARE: 'STF0', TEACHER_RECEPTION: null, TEACHER: 'TCH', PARENT: 'PAR', STUDENT: 'STU', PLATFORM: 'PLT' };
const norm = (p) => p.replace(/\?.*$/, '').replace(/\$\{[^}]*\}/g, '{}').replace(/\{[^}]*\}/g, '{}').replace(/\/(\d+)(?=\/|$)/g, '/{}').replace(/\/+$/, '');
const probed = new Map(); // "METHOD norm path" -> Set of roles
const probe = JSON.parse(readFileSync(`${SP}/step3-probe.json`, 'utf8'));
for (const r of probe.rows) {
  const key = `${r.method} ${norm(r.path)}`;
  for (const [k, v] of Object.entries(r.answers)) if (PROBE_ROLE[k] && v !== 'skip' && v !== undefined && v !== 403 && v !== 401) { if (!probed.has(key)) probed.set(key, new Set()); probed.get(key).add(PROBE_ROLE[k]); }
}

// ---- usage of every function
const out = [];
for (const r of joined.rows) {
  const fn = r.fns[0];
  const row = { ...r, fn: fn ? `${fn.obj}.${fn.name}` : null, at: fn ? `${fn.file.replace('src/', '')}:${fn.line}` : null, screens: [], uses: [], roles: [], routes: [] };
  if (fn) {
    const re = new RegExp(`\\b${fn.obj}\\.${fn.name}\\b`);
    const users = [...text.entries()].filter(([f, t]) => !f.startsWith(`${SRC}/api/`) && re.test(t)).map(([f]) => f);
    row.uses = users.map((f) => f.replace(`${SRC}/`, ''));
    const roles = new Set();
    const routes = new Set();
    for (const f of users) { const s = screenOf(f); s.roles.forEach((x) => roles.add(x)); s.routes.forEach((x) => routes.add(x)); }
    // when the backend matrix measured this exact route, the principals it ANSWERED (not 403) are the roles that can use it; otherwise the roles whose sidebar has the screen
    const measured = probed.get(`${r.http} ${norm(r.path)}`);
    if (measured) { roles.clear(); measured.forEach((x) => roles.add(x)); }
    row.roles = [...roles];
    row.routes = [...routes];
  }
  out.push(row);
}
writeFileSync(`${SP}/cov17-final.json`, JSON.stringify(out, null, 1));
const noScreen = out.filter((r) => r.fn && !r.uses.length);
console.log('functions used by a screen:', out.filter((r) => r.uses.length).length, '| wrapped but no screen:', noScreen.length);
console.log(noScreen.map((r) => `${r.n} ${r.fn} ${r.http} ${r.path}`).join('\n'));
console.log('rows with an empty role set although used:', out.filter((r) => r.uses.length && !r.roles.length).map((r) => r.fn).join(', '));
