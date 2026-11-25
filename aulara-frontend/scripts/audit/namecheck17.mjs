// Step 17 name check: (1) every frontend API function name and object name against the Java controller method / class, (2) every JSDoc typedef against the Java record of the same name,
// (3) every literal request body in src/api and every object literal a screen hands to an API function against the request record of the controller method.
import { readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
const SP = 'C:/Users/samsung/AppData/Local/Temp/claude/C--Users-samsung-Aulara/f531a200-b9ad-4e45-9e16-e845a0fefd01/scratchpad';
const BACK = `${SP}/backend7/aulara-main`;
const FRONT = 'C:/Users/samsung/Aulara';
const API = `${FRONT}/src/api`;
const lines = [];
const say = (s = '') => { console.log(s); lines.push(s); };

// ---------------------------------------------------------------- Java
const javaFiles = [];
const walk = (d) => {
  for (const e of readdirSync(d, { withFileTypes: true })) {
    const p = join(d, e.name);
    if (e.isDirectory()) { if (!['target', 'node_modules', 'test'].includes(e.name)) walk(p); } else if (e.name.endsWith('.java')) javaFiles.push(p);
  }
};
walk(BACK);
const stripComments = (s) => s.replace(/\/\*[\s\S]*?\*\//g, '').replace(/^\s*\/\/.*$/gm, '');
const splitTop = (text) => {
  const parts = [];
  let depth = 0;
  let cur = '';
  for (const c of text) {
    if ('(<{['.includes(c)) depth++;
    if (')>}]'.includes(c)) depth--;
    if (c === ',' && depth === 0) { parts.push(cur); cur = ''; } else cur += c;
  }
  if (cur.trim()) parts.push(cur);
  return parts;
};
const records = new Map();
for (const file of javaFiles) {
  const s = stripComments(readFileSync(file, 'utf8'));
  const base = file.split('\\').join('/').split('/').pop().replace('.java', '');
  const re = /\brecord\s+(\w+)\s*(?:<[^>]*>)?\s*\(/g;
  let m;
  while ((m = re.exec(s))) {
    let depth = 1;
    let i = re.lastIndex;
    for (; i < s.length && depth > 0; i++) { if (s[i] === '(') depth++; else if (s[i] === ')') depth--; }
    const names = splitTop(s.slice(re.lastIndex, i - 1)).map((p) => p.replace(/@\w+(\([^)]*\))?/g, ' ').trim().split(/\s+/).pop()).filter(Boolean);
    if (!records.has(m[1]) || names.length > records.get(m[1]).length) records.set(m[1], names);
    if (base !== m[1]) records.set(`${base}.${m[1]}`, names);
  }
}
const ctlSrc = new Map();
const controller = (name) => {
  if (!ctlSrc.has(name)) {
    const f = javaFiles.find((p) => p.split('\\').join('/').endsWith(`/${name}.java`));
    ctlSrc.set(name, f ? stripComments(readFileSync(f, 'utf8')) : '');
  }
  return ctlSrc.get(name);
};
const requestType = (ctl, method) => {
  const sig = controller(ctl).match(new RegExp(`\\b${method}\\s*\\(([\\s\\S]*?)\\)\\s*(?:throws[^{]*)?\\{`));
  const req = sig && sig[1].match(/@RequestBody(?:\([^)]*\))?\s+(?:@Valid\s+)?(?:final\s+)?([\w.]+)(?:<[^>]*>)?\s+\w+/);
  return req ? req[1].split('.').pop() : null;
};

const joined = JSON.parse(readFileSync(`${SP}/cov17-joined.json`, 'utf8'));
const rows = joined.rows;

// ---------------------------------------------------------------- 1. names
say('1. FUNCTION AND OBJECT NAMES against the Java controllers');
say(`   routes in the catalog: ${rows.length}; with a frontend function: ${rows.filter((r) => r.fns.length).length}; internal (never called): ${rows.filter((r) => r.internal).length}`);
say(`   function name differs from the Java method name: ${joined.report.nameMismatch.length}`);
say(`   object name differs from <controller>Api: ${joined.report.objectMismatch.length}`);
say(`   frontend functions that call a route which is not in the 190: ${joined.report.extraFn.length}`);
say(`   routes reached by two functions: ${joined.report.duplicates.length}`);
for (const k of ['nameMismatch', 'objectMismatch', 'extraFn', 'duplicates']) joined.report[k].forEach((x) => say('   ' + x));
say(`   routes without a function: ${joined.report.noFn.length}  ${joined.report.noFn.join('; ')}  (answered by an absolute URL in <img src>, no script call by design)`);

// ---------------------------------------------------------------- 2. typedefs
const typedefs = [];
for (const file of readdirSync(API).filter((f) => f.endsWith('.js'))) {
  const text = readFileSync(`${API}/${file}`, 'utf8').split('\r\n').join('\n');
  const re = /@typedef \{Object\} (\w+)\n((?: \*\s+@property[^\n]*\n)+)/g;
  let m;
  while ((m = re.exec(text))) typedefs.push({ name: m[1], file, props: [...m[2].matchAll(/@property \{[^}]*\} \[?(\w+)\]?/g)].map((x) => x[1]) });
}
const ALIAS = { AttendanceViewEntry: 'AttendanceView.Entry', ReceiptPaymentLine: 'ReceiptSnapshot.PaymentLine', ReceiptAllocationLine: 'ReceiptSnapshot.AllocationLine', FamilyBalanceItem: 'FamilyBalanceResponse.Item' };
const tdProblems = [];
let tdCompared = 0;
for (const t of typedefs) {
  const rec = records.get(ALIAS[t.name] ?? t.name);
  if (!rec) { tdProblems.push(`${t.name} (${t.file}): no Java record of that name`); continue; }
  tdCompared++;
  const extra = t.props.filter((p) => !rec.includes(p));
  const missing = rec.filter((p) => !t.props.includes(p));
  if (extra.length || missing.length) tdProblems.push(`${t.name} (${t.file}): ${extra.length ? 'not in the Java record: ' + extra.join(', ') + '. ' : ''}${missing.length ? 'not documented: ' + missing.join(', ') : ''}`);
}
say('');
say('2. DTO FIELD NAMES: every JSDoc typedef against the Java record of the same name');
say(`   Java records read: ${records.size}; typedefs in src/api: ${typedefs.length}; compared field by field: ${tdCompared}`);
say(`   (4 typedefs name a record nested in another: ${Object.entries(ALIAS).map(([a, b]) => `${a} = ${b}`).join(', ')})`);
say(`   mismatches: ${tdProblems.length}`);
tdProblems.forEach((x) => say('   ' + x));

// ---------------------------------------------------------------- 3. request bodies
const reqOf = new Map();
for (const r of rows) {
  if (!r.fns.length) continue;
  const t = requestType(r.controller, r.java);
  if (t && records.has(t)) reqOf.set(`${r.fns[0].obj}.${r.fns[0].name}`, { type: t, fields: records.get(t), route: `${r.http} ${r.path}` });
}
const bodyProblems = [];
let literals = 0;
for (const r of rows) {
  if (!r.fns.length) continue;
  const f = r.fns[0];
  const t = reqOf.get(`${f.obj}.${f.name}`);
  const text = readFileSync(`${FRONT}/${f.file}`, 'utf8').split('\r\n').join('\n').split('\n');
  let end = f.line;
  while (end < text.length && !/^  \w+: /.test(text[end]) && !/^\};/.test(text[end])) end++;
  const body = text.slice(f.line - 1, end).join('\n');
  const jm = body.match(/json: (\{[\s\S]*?\})\s*[,)]/);
  if (!jm) continue;
  const keys = splitTop(jm[1].slice(1, -1)).map((p) => p.trim().replace(/^\.\.\./, '').split(':')[0].trim()).filter((k) => /^\w+$/.test(k));
  if (!t) { if (keys.length) bodyProblems.push(`${r.http} ${r.path}: sends {${keys.join(', ')}} but the controller method takes no request record`); continue; }
  literals++;
  const extra = keys.filter((k) => !t.fields.includes(k));
  if (extra.length) bodyProblems.push(`${r.http} ${r.path}: ${f.obj}.${f.name} sends ${extra.join(', ')}, which ${t.type} does not have`);
}
say('');
say('3. REQUEST FIELD NAMES');
say(`   literal bodies written inside src/api, against the request record of the Java method: ${literals}; problems: ${bodyProblems.length}`);
bodyProblems.forEach((x) => say('   ' + x));

const srcFiles = [];
const w = (d) => { for (const e of readdirSync(d, { withFileTypes: true })) { const p = join(d, e.name); if (e.isDirectory()) { if (e.name !== 'api' && e.name !== 'locales') w(p); } else if (/\.jsx?$/.test(e.name)) srcFiles.push(p); } };
w(`${FRONT}/src`);
let sites = 0;
let skipped = 0;
const siteProblems = [];
for (const file of srcFiles) {
  const text = readFileSync(file, 'utf8').split('\r\n').join('\n');
  for (const [key, { type, fields }] of reqOf) {
    const re = new RegExp(`\\b${key.replace('.', '\\.')}\\(`, 'g');
    let m;
    while ((m = re.exec(text))) {
      let depth = 1;
      let i = re.lastIndex;
      for (; i < text.length && depth > 0; i++) { if ('({['.includes(text[i])) depth++; else if (')}]'.includes(text[i])) depth--; }
      const lit = splitTop(text.slice(re.lastIndex, i - 1)).find((a) => a.trim().startsWith('{'));
      if (!lit) { skipped++; continue; }
      const parts = splitTop(lit.trim().slice(1, -1)).map((p) => p.trim()).filter(Boolean);
      if (parts.some((k) => k.startsWith('...'))) { skipped++; continue; }
      const names = parts.map((k) => k.split(':')[0].trim()).filter((k) => /^\w+$/.test(k));
      sites++;
      const extra = names.filter((k) => !fields.includes(k));
      if (extra.length) siteProblems.push(`${file.replace(`${FRONT}/`, '').split('\\').join('/')}: ${key}({ ${extra.join(', ')} }) — ${type} has ${fields.join(', ')}`);
    }
  }
}
say(`   object literals that screens hand to an API function, against the request record: ${sites} checked (${skipped} calls pass a variable or a spread and are covered by the typedef check above); problems: ${siteProblems.length}`);
siteProblems.forEach((x) => say('   ' + x));

// ---------------------------------------------------------------- self-test
{
  const rec = records.get('SaasSubscriptionResponse');
  const doctored = rec.slice(1).concat(['invented']);
  say('');
  say(`SELF-TEST: SaasSubscriptionResponse has ${rec.length} components. A doctored typedef (one field dropped, one invented) is reported as: not in the Java record [${doctored.filter((p) => !rec.includes(p))}]; not documented [${rec.filter((p) => !doctored.includes(p))}]`);
}
const total = (joined.report.nameMismatch.length + joined.report.objectMismatch.length + joined.report.extraFn.length + tdProblems.length + bodyProblems.length + siteProblems.length);
say('');
say(`TOTAL MISMATCHES: ${total}`);
writeFileSync(`${SP}/namecheck17.txt`, lines.join('\n') + '\n', 'utf8');
