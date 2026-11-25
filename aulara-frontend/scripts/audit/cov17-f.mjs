// Step 17, stage F: docs/FRONTEND_API_COVERAGE.md
import { readFileSync, writeFileSync } from 'node:fs';
const SP = 'C:/Users/samsung/AppData/Local/Temp/claude/C--Users-samsung-Aulara/f531a200-b9ad-4e45-9e16-e845a0fefd01/scratchpad';
const rows = JSON.parse(readFileSync(`${SP}/cov17-final.json`, 'utf8'));
const names = readFileSync(`${SP}/namecheck17.txt`, 'utf8');

const FUNCTION_ONLY = {
  '/api/users/ids': 'an id list the notification fan-out uses; no screen needs it',
  '/api/users/students/{studentId}/parent': 'the recipients resolver; the screens show the guardians list (`listGuardians`)',
  '/api/platform/organizations/{organizationId}/subscription': 'the same subscription arrives inside `overview`',
  '/api/platform/organizations/{id}/usage': 'the same usage arrives inside `overview`',
  '/api/platform/organizations/{id}/lifecycle': 'the same lifecycle arrives inside `overview`',
  '/api/platform/organizations': '`search` is the paged, filtered, sorted superset',
  '/api/platform/organizations/{id}': 'the same organization arrives inside `overview`',
};
const KEPT = {
  'GET /api/users/stats': 'D16', 'GET /api/sessions/stats': 'D16', 'GET /api/subscriptions/stats': 'D16', 'GET /api/sessions/teachers/load': 'D16',
  'POST /api/sessions/{sessionId}/substitute': 'D17', 'POST /api/sessions/{id}/substitute': 'D17',
  'POST /api/courses/{courseId}/groups': 'D24', 'POST /api/sessions/{sessionId}/change-requests': 'D26',
  'POST /api/sessions/{sessionId}/attendance/corrections': 'D40', 'POST /api/sessions/{id}/attendance/corrections': 'D40',
  'PATCH /api/users/{id}/capabilities': 'D41',
};
const NOTE_BY_ROUTE = { 18: 'Reports and the dashboard figures are hidden from people limited to branches, so the school-wide numbers are never shown to them', 57: 'only owners and administrators add a group (a branch manager or front desk cannot list teachers to choose one)', 62: 'CANCEL and RESCHEDULE are offered, SUBSTITUTION is not (a teacher cannot list colleagues to propose one)', 84: 'offered to owners and administrators only (choosing the substitute needs the teacher list)', 85: 'same as 18: hidden from people limited to branches', 89: 'same as 18: hidden from people limited to branches', 93: 'a staff member without MARK_ATTENDANCE cannot reach the attendance sheet, so cannot reach corrections', 100: 'same as 18: hidden from people limited to branches', 11: 'offered for STAFF and BRANCH_MANAGER only: a teacher gets no capabilities (business rule)' };

const status = (r) => {
  if (r.internal) return { cat: 'internal-not-called', text: 'internal-not-called' };
  if (!r.fn) return { cat: 'absolute-url', text: 'OK (absolute URL in `<img src>`, no script call)' };
  const k = KEPT[`${r.http} ${r.path}`];
  if (k) return { cat: 'limitation', text: `OK, with limitation (${k}): ${NOTE_BY_ROUTE[r.n]}` };
  if (!r.uses.length) return { cat: 'function-only', text: `OK (function only: ${FUNCTION_ONLY[r.path] ?? 'no screen needs it'})` };
  return { cat: 'ok', text: 'OK' };
};
const ORDER = ['PUB', 'OWN', 'ADM', 'BM', 'BM0', 'REC', 'FIN', 'STF0', 'T+R', 'TCH', 'PAR', 'STU', 'PLT'];
const code = (roles) => ORDER.filter((x) => roles.includes(x)).join(' ');
const totals = {};
const body = rows.map((r) => {
  const s = status(r);
  totals[s.cat] = (totals[s.cat] ?? 0) + 1;
  const screens = r.internal ? '—' : r.routes.length ? r.routes.slice(0, 4).map((x) => `\`${x}\``).join(' ') + (r.routes.length > 4 ? ` +${r.routes.length - 4}` : '') : r.uses.length ? r.uses.slice(0, 2).map((x) => `\`${x.split('/').pop()}\``).join(' ') : '—';
  const MEASURED = { 24: 'OWN ADM (the other 9 school roles and PLT refused 403)', 27: 'OWN ADM (the other 9 school roles and PLT refused 403)', 147: 'PLT (OWN refused 403)', 161: 'PLT (OWN refused 403)', 162: 'PLT (OWN refused 403)', 184: 'PLT (OWN refused 403)', 185: 'PLT (OWN refused 403)' };
  const roles = r.internal ? 'none: all 12 principals refused 403, anonymous 401' : MEASURED[r.n] ?? (r.roles.length ? code(r.roles) : (r.fn ? '—' : 'PUB (any visitor)'));
  const fn = r.fn ? `\`${r.fn}\`` : '—';
  const at = r.at ? `${r.at}` : '—';
  return `| ${r.n} | ${r.http} | \`${r.path}\` | ${r.controller}.${r.java} | ${fn} | ${at} | ${screens} | ${roles} | ${s.text} |`;
});
const total = Object.values(totals).reduce((a, b) => a + b, 0);

const doc = `# Frontend API coverage — all 190 routes of backend v7

Generated 2026-10-10 by a script (\`scripts/audit/\`) that reads the Java controllers of the v7 zip, the frontend's \`src/api\` modules and the screens. **One row per backend route.**

- **Controller.method** — the Java class and method (the five audit controllers inherit \`list\` from \`AbstractAuditController\`).
- **Frontend function** — \`object.method\` in \`src/api\`, with the file and line of its definition. The function name equals the Java method name and the object is \`<controller>Api\` for every row (see the name check in \`docs/STEP17_NAME_CHECK.txt\`).
- **Screens** — the app routes whose pages (through the components and hooks they import) call the function. \`/app/structure/:section\` is Rooms, Holidays and History.
- **Roles tested** — who was measured on this route: the roles that have the screen in their sidebar (the Step 16 walk of 12 experiences) plus the principals the 85-probe backend matrix measured on exactly this route. Codes: PUB public visitor · OWN owner · ADM org admin · BM branch manager with capabilities · BM0 branch manager without · REC staff reception · FIN staff finance · STF0 staff without capabilities · TCH teacher · PAR parent · STU adult student · PLT platform operator.
- **Status** — \`OK\` wired and used by a screen · \`OK (function only: …)\` wrapped under its Java name but no screen needs it (reason given) · \`OK (absolute URL …)\` the picture route, used by the browser from the URLs the server sends · \`OK, with limitation (Dn)\` used by a screen, but part of it is deliberately not offered, said in one line (the decision is recorded in \`docs/DEFERRED.md\`) · \`internal-not-called\` refused to browsers, never called.

| # | Method | Path | Controller.method | Frontend function | File:line | Screens | Roles tested | Status |
|---|---|---|---|---|---|---|---|---|
${body.join('\n')}

## Totals

| Status | Routes |
|---|---|
| OK (wired, used by a screen) | ${totals.ok} |
| OK (function only, no screen needs it) | ${totals['function-only']} |
| OK (absolute URL, no script call) | ${totals['absolute-url']} |
| OK, with limitation (used by a screen; part of it deliberately not offered) | ${totals.limitation} |
| internal-not-called | ${totals['internal-not-called']} |
| **Total** | **${total}** |

${total === 190 ? 'The statuses add up to **190** (186 reachable from a browser + 4 internal).' : 'WARNING: the statuses do not add up to 190.'} Of the 186 reachable routes, ${totals.ok + totals.limitation} are used by a screen, ${totals['function-only']} are wrapped without a screen and ${totals['absolute-url']} is the picture URL.

Routes OK with a limitation: ${rows.filter((r) => KEPT[`${r.http} ${r.path}`]).map((r) => `${r.n} (${KEPT[`${r.http} ${r.path}`]})`).join(', ')}.
`;
writeFileSync('C:/Users/samsung/Aulara/docs/FRONTEND_API_COVERAGE.md', doc, 'utf8');
writeFileSync('C:/Users/samsung/Aulara/docs/STEP17_NAME_CHECK.txt', names, 'utf8');
console.log(JSON.stringify(totals), 'total', total);
console.log(rows.filter((r) => KEPT[`${r.http} ${r.path}`]).map((r) => `${r.n} ${r.http} ${r.path} ${r.fn}`).join('\n'));
