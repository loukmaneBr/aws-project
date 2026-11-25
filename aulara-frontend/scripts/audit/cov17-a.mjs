// Step 17, stage A: the 190 backend routes (STEP0 map) joined with the Java extraction (routes7.json), and the frontend API functions with their method + path + file:line.
import { readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
const SP = 'C:/Users/samsung/AppData/Local/Temp/claude/C--Users-samsung-Aulara/f531a200-b9ad-4e45-9e16-e845a0fefd01/scratchpad';
const norm = (p) => p.replace(/\?.*$/, '').replace(/\$\{[^}]*\}/g, '{}').replace(/\{[^}]*\}/g, '{}').replace(/\/+$/, '');

// ---- the 190 from the Step 0 map
const rows = [];
for (const line of readFileSync('C:/Users/samsung/Aulara/docs/STEP0_ROUTE_MAP.md', 'utf8').split(/\r?\n/)) {
  const m = line.match(/^\| (\d+) \| (GET|POST|PUT|PATCH|DELETE) \| `([^`]+)` \| ([^|]+) \| ([^|]*) \|/);
  if (m) rows.push({ n: Number(m[1]), http: m[2], path: m[3], short: m[4].trim(), who: m[5].trim(), internal: /INTERNAL/.test(m[5]) });
}
console.log('rows in the map:', rows.length, 'internal:', rows.filter((r) => r.internal).length);

// ---- Java extraction
const java = JSON.parse(readFileSync(`${SP}/routes7.json`, 'utf8')).filter((r) => !r.abstract);
const jmap = new Map();
for (const j of java) jmap.set(`${j.http} ${norm(j.path)}`, j);
let missing = 0;
for (const r of rows) {
  const j = jmap.get(`${r.http} ${norm(r.path)}`);
  if (j) { r.controller = j.controller; r.java = j.java; r.service = j.service; } else { missing++; r.controller = null; }
}
console.log('rows without a Java match in routes7.json:', missing);
console.log(rows.filter((r) => !r.controller).map((r) => `${r.n} ${r.http} ${r.path} ${r.short}`).join('\n'));
writeFileSync(`${SP}/cov17-routes.json`, JSON.stringify(rows, null, 1));
