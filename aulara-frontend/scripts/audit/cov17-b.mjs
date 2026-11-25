// Step 17, stage B: every function of every src/api/*Api.js object: object.method, HTTP verb, path, file:line.
import { readFileSync, readdirSync, writeFileSync } from 'node:fs';
const SP = 'C:/Users/samsung/AppData/Local/Temp/claude/C--Users-samsung-Aulara/f531a200-b9ad-4e45-9e16-e845a0fefd01/scratchpad';
const API = 'C:/Users/samsung/Aulara/src/api';
const norm = (p) => p.replace(/\?.*$/, '').replace(/\$\{[^}]*\}/g, '{}').replace(/\{[^}]*\}/g, '{}').replace(/\/+$/, '');

const files = readdirSync(API).filter((f) => f.endsWith('Api.js'));
const fns = [];
const problems = [];
for (const file of files) {
  const text = readFileSync(`${API}/${file}`, 'utf8').split('\r\n').join('\n');
  const lines = text.split('\n');
  // object name(s) in this file: `export const xApi = {`
  let current = null;
  let org = null; // helper like `const org = (id) => \`/api/platform/organizations/${id}\``
  const orgDef = text.match(/const org = \([^)]*\) => `([^`]*)`/);
  const starts = [];
  lines.forEach((line, i) => {
    const o = line.match(/^export const (\w+Api) = \{/);
    if (o) current = o[1];
    else if (/^\};/.test(line)) current = null;
    const p = line.match(/^  (\w+): /);
    if (current && p) starts.push({ obj: current, name: p[1], line: i + 1, idx: i });
  });
  starts.forEach((s, k) => {
    const end = k + 1 < starts.length && starts[k + 1].obj === s.obj ? starts[k + 1].idx : lines.findIndex((l, i) => i > s.idx && /^\};/.test(l));
    let body = lines.slice(s.idx, end).join('\n');
    // a path helper: ${org(x)} -> the base
    if (orgDef) body = body.replace(/\$\{org\([^)]*\)\}/g, orgDef[1].replace(/\$\{[^}]*\}/g, '{}'));
    let http = null;
    let path = null;
    const direct = body.match(/\bapi\.(get|post|put|patch|delete)\(\s*(`[^`]*`|'[^']*')/);
    const audit = body.match(/auditPage\(\s*'([^']+)'/);
    if (direct) { http = direct[1].toUpperCase(); path = direct[2].slice(1, -1); }
    else if (audit) { http = 'GET'; path = audit[1]; }
    else {
      const indirect = body.match(/\bapi\.(get|post|put|patch|delete)\(\s*(\w+)/);
      problems.push(`${file}: ${s.obj}.${s.name} (line ${s.line}) has no literal path${indirect ? ' (' + indirect[0] + ')' : ''}`);
      return;
    }
    fns.push({ obj: s.obj, name: s.name, file: `src/api/${file}`, line: s.line, http, path: norm(path), raw: path });
  });
}
console.log('api files:', files.length, 'functions with a route:', fns.length);
console.log(problems.join('\n') || 'no unparsed functions');
writeFileSync(`${SP}/cov17-fns.json`, JSON.stringify(fns, null, 1));
