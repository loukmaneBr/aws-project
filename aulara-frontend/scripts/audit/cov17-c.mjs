// Step 17, stage C: join the 190 routes with the frontend functions; name check (function names and object names against the Java controllers).
import { readFileSync, writeFileSync } from 'node:fs';
const SP = 'C:/Users/samsung/AppData/Local/Temp/claude/C--Users-samsung-Aulara/f531a200-b9ad-4e45-9e16-e845a0fefd01/scratchpad';
const norm = (p) => p.replace(/\?.*$/, '').replace(/\$\{[^}]*\}/g, '{}').replace(/\{[^}]*\}/g, '{}').replace(/\/+$/, '');

const AUDIT = { '/api/users/audit': ['UserAuditController', 'user-service'], '/api/organization/audit': ['OrganizationAuditController', 'organization-service'], '/api/academic/audit': ['CourseAuditController', 'course-service'], '/api/sessions/audit': ['SessionAuditController', 'session-service'], '/api/finance/audit': ['FinanceAuditController', 'payment-service'] };
const rows = [];
for (const line of readFileSync('C:/Users/samsung/Aulara/docs/STEP0_ROUTE_MAP.md', 'utf8').split(/\r?\n/)) {
  const m = line.match(/^\| (\d+) \| (GET|POST|PUT|PATCH|DELETE) \| `([^`]+)` \| ([^|]+) \| (.*)$/);
  if (m) rows.push({ n: Number(m[1]), http: m[2], path: m[3], short: m[4].trim(), internal: /INTERNAL \(refused/.test(m[5]) });
}
const java = JSON.parse(readFileSync(`${SP}/routes7.json`, 'utf8')).filter((r) => !r.abstract);
const jmap = new Map(java.map((j) => [`${j.http} ${norm(j.path)}`, j]));
for (const r of rows) {
  const j = jmap.get(`${r.http} ${norm(r.path)}`);
  if (j) Object.assign(r, { controller: j.controller, java: j.java, service: j.service });
  else if (AUDIT[r.path]) Object.assign(r, { controller: AUDIT[r.path][0], java: 'list', service: AUDIT[r.path][1] });
}
const fns = JSON.parse(readFileSync(`${SP}/cov17-fns.json`, 'utf8'));
const fmap = new Map();
for (const f of fns) fmap.set(`${f.http} ${f.path}`, [...(fmap.get(`${f.http} ${f.path}`) ?? []), f]);

const report = { noJava: [], noFn: [], extraFn: [], nameMismatch: [], objectMismatch: [], duplicates: [] };
const used = new Set();
for (const r of rows) {
  if (!r.controller) report.noJava.push(`${r.n} ${r.http} ${r.path}`);
  const hit = fmap.get(`${r.http} ${norm(r.path)}`) ?? [];
  r.fns = hit;
  hit.forEach((h) => used.add(h));
  if (!hit.length && !r.internal) report.noFn.push(`${r.n} ${r.http} ${r.path} (${r.controller}.${r.java})`);
  if (hit.length > 1) report.duplicates.push(`${r.n} ${r.path}: ${hit.map((h) => `${h.obj}.${h.name}`).join(', ')}`);
  for (const h of hit) {
    if (h.name !== r.java) report.nameMismatch.push(`${r.n} ${r.http} ${r.path}: frontend ${h.obj}.${h.name} vs Java ${r.controller}.${r.java}`);
    const expected = r.controller[0].toLowerCase() + r.controller.slice(1).replace(/Controller$/, 'Api');
    if (h.obj !== expected) report.objectMismatch.push(`${r.n} ${r.path}: object ${h.obj} vs controller ${r.controller} (expected ${expected})`);
  }
}
for (const f of fns) if (!used.has(f)) report.extraFn.push(`${f.obj}.${f.name} ${f.http} ${f.path} (${f.file}:${f.line})`);

console.log('routes', rows.length, '| internal', rows.filter((r) => r.internal).length, '| functions', fns.length);
for (const [k, v] of Object.entries(report)) console.log(`\n## ${k}: ${v.length}\n${v.join('\n')}`);
writeFileSync(`${SP}/cov17-joined.json`, JSON.stringify({ rows, report }, null, 1));
