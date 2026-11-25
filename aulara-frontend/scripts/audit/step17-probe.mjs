// Step 17: the routes that no screen calls, measured per role — the two user lookups, the four internal routes (must be refused to browsers), and the five platform reads.
import { execSync } from 'node:child_process';
import { writeFileSync } from 'node:fs';
const B = 'http://localhost:8080';
const SP = 'C:/Users/samsung/AppData/Local/Temp/claude/C--Users-samsung-Aulara/f531a200-b9ad-4e45-9e16-e845a0fefd01/scratchpad';
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
for (const k of execSync('docker exec aulara7-redis-1 redis-cli --scan --pattern "aulara:login:rl:*"').toString().trim().split(/\s+/).filter(Boolean)) execSync(`docker exec aulara7-redis-1 redis-cli del ${k}`);
const call = async (method, path, token) => {
  const res = await fetch(B + path, { method, headers: token ? { Authorization: `Bearer ${token}` } : {} });
  return res.status;
};
const PW3 = 'Step3-pass-2026';
const principals = [['OWN', 'admin@aulara.local', 'admin-change-me'], ['ADM', 'step3.orgadmin@aulara.demo', PW3], ['BM', 'step3.branchmgr@aulara.demo', PW3], ['BM0', 'step4.bmnone@aulara.demo', PW3], ['REC', 'step3.reception@aulara.demo', PW3], ['FIN', 'step3.finance@aulara.demo', PW3], ['STF0', 'step3.barestaff@aulara.demo', PW3], ['T+R', 'step4.uiteacher@aulara.demo', PW3], ['TCH', 'sarah@aulara.demo', 'demo1234'], ['PAR', 'karim@aulara.demo', 'demo1234'], ['STU', 'adam@aulara.demo', 'demo1234']];
const tokens = {};
let n = 0;
for (const [k, e, p] of principals) {
  if (++n % 8 === 0) for (const key of execSync('docker exec aulara7-redis-1 redis-cli --scan --pattern "aulara:login:rl:*"').toString().trim().split(/\s+/).filter(Boolean)) execSync(`docker exec aulara7-redis-1 redis-cli del ${key}`);
  const r = await fetch(`${B}/api/users/login`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ email: e, password: p, organizationSlug: 'aulara' }) });
  tokens[k] = (await r.json()).token;
  await sleep(250);
}
const platform = (await (await fetch(`${B}/api/platform/login`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ email: 'platform@aulara.local', password: 'platform-change-me' }) })).json()).token;
const result = {};
const probes = {
  24: ['GET', '/api/users/ids?role=TEACHER'],
  27: ['GET', '/api/users/students/6/parent'],
  53: ['GET', '/api/groups/1/roster-ids'],
  54: ['GET', '/api/students/6/course-ids'],
  55: ['GET', '/api/students/6/group-ids'],
  104: ['GET', '/api/subscriptions/entitlements?courseId=1&studentIds=6'],
};
for (const [num, [m, p]] of Object.entries(probes)) {
  result[num] = {};
  for (const [k] of principals) result[num][k] = await call(m, p, tokens[k]);
  result[num].PLT = await call(m, p, platform);
  result[num].PUB = await call(m, p, null);
}
const org = 1;
const plat = { 147: `/api/platform/organizations/${org}/subscription`, 161: `/api/platform/organizations/${org}/usage`, 162: `/api/platform/organizations/${org}/lifecycle`, 184: '/api/platform/organizations', 185: `/api/platform/organizations/${org}` };
for (const [num, p] of Object.entries(plat)) { result[num] = { PLT: await call('GET', p, platform), OWN: await call('GET', p, tokens.OWN), PUB: await call('GET', p, null) }; }
writeFileSync(`${SP}/step17-probe.json`, JSON.stringify(result, null, 1));
for (const [num, r] of Object.entries(result)) console.log(num.padEnd(4), Object.entries(r).map(([k, v]) => `${k}:${v}`).join(' '));
