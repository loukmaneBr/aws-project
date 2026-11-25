// Step 17, stage D: every JSDoc typedef of the API modules against the Java record of the same name, and every literal request body against the request record the controller method takes.
import { readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
const SP = 'C:/Users/samsung/AppData/Local/Temp/claude/C--Users-samsung-Aulara/f531a200-b9ad-4e45-9e16-e845a0fefd01/scratchpad';
const BACK = `${SP}/backend7/aulara-main`;
const API = 'C:/Users/samsung/Aulara/src/api';

// ---- Java records (name -> component names)
const records = new Map();
const javaFiles = [];
const walk = (d) => {
  for (const e of readdirSync(d, { withFileTypes: true })) {
    const p = join(d, e.name);
    if (e.isDirectory()) { if (!['target', 'node_modules', 'test'].includes(e.name)) walk(p); } else if (e.name.endsWith('.java')) javaFiles.push(p);
  }
};
walk(BACK);
const splitTop = (text) => {
  const parts = [];
  let depth = 0; let cur = '';
  for (const c of text) {
    if ('(<{'.includes(c)) depth++;
    if (')>}'.includes(c)) depth--;
    if (c === ',' && depth === 0) { parts.push(cur); cur = ''; } else cur += c;
  }
  if (cur.trim()) parts.push(cur);
  return parts;
};
for (const file of javaFiles) {
  const s = readFileSync(file, 'utf8').replace(/\/\*[\s\S]*?\*\//g, '').replace(/\/\/.*$/gm, '');
  const re = /\brecord\s+(\w+)\s*(?:<[^>]*>)?\s*\(/g;
  let m;
  while ((m = re.exec(s))) {
    let depth = 1; let i = re.lastIndex;
    for (; i < s.length && depth > 0; i++) { if (s[i] === '(') depth++; else if (s[i] === ')') depth--; }
    const inner = s.slice(re.lastIndex, i - 1);
    const names = splitTop(inner).map((p) => p.replace(/@\w+(\([^)]*\))?/g, ' ').trim().split(/\s+/).pop()).filter(Boolean);
    if (!records.has(m[1]) || names.length > records.get(m[1]).length) records.set(m[1], names);
    const base = file.split('\\').join('/').split('/').pop().replace('.java', '');
    if (base !== m[1]) records.set(`${base}.${m[1]}`, names);
  }
}
console.log('Java records:', records.size);

// ---- JSDoc typedefs
const typedefs = [];
for (const file of readdirSync(API).filter((f) => f.endsWith('.js'))) {
  const text = readFileSync(`${API}/${file}`, 'utf8').split('\r\n').join('\n');
  const re = /@typedef \{Object\} (\w+)\n((?: \*\s+@property[^\n]*\n)+)/g;
  let m;
  while ((m = re.exec(text))) {
    const props = [...m[2].matchAll(/@property \{[^}]*\} \[?(\w+)\]?/g)].map((x) => x[1]);
    typedefs.push({ name: m[1], file, props });
  }
}
const typedefProblems = [];
let compared = 0;
const noRecord = [];
for (const t of typedefs) {
  const ALIAS = { AttendanceViewEntry: 'AttendanceView.Entry', ReceiptPaymentLine: 'ReceiptSnapshot.PaymentLine', ReceiptAllocationLine: 'ReceiptSnapshot.AllocationLine', FamilyBalanceItem: 'FamilyBalanceResponse.Item' };
  const rec = records.get(ALIAS[t.name] ?? t.name);
  if (!rec) { noRecord.push(`${t.name} (${t.file})`); continue; }
  compared++;
  const extra = t.props.filter((p) => !rec.includes(p));
  const missing = rec.filter((p) => !t.props.includes(p));
  if (extra.length || missing.length) typedefProblems.push(`${t.name} (${t.file}): ${extra.length ? 'not in the Java record: ' + extra.join(', ') + '. ' : ''}${missing.length ? 'in the Java record but not documented: ' + missing.join(', ') : ''}`);
}
console.log(`typedefs: ${typedefs.length}; with a same-named Java record: ${compared}; no Java record of that name: ${noRecord.length}`);
console.log('NO RECORD (frontend-only shapes, unions or arguments):', noRecord.join('; '));
console.log(`\nTYPEDEF FIELD MISMATCHES: ${typedefProblems.length}\n${typedefProblems.join('\n')}`);

// ---- literal request bodies vs the request record of the controller method
const joined = JSON.parse(readFileSync(`${SP}/cov17-joined.json`, 'utf8')).rows;
const controllerSrc = new Map();
const findController = (name) => { if (!controllerSrc.has(name)) { const f = javaFiles.find((p) => p.endsWith(`/${name}.java`) || p.endsWith(`\\${name}.java`)); controllerSrc.set(name, f ? readFileSync(f, 'utf8').replace(/\/\*[\s\S]*?\*\//g, '').replace(/^\s*\/\/.*$/gm, '') : ''); } return controllerSrc.get(name); };
const bodyProblems = [];
let bodiesChecked = 0;
for (const r of joined) {
  if (!r.fns?.length) continue;
  const src = findController(r.controller);
  const sig = src.match(new RegExp(`\\b${r.java}\\s*\\(([\\s\\S]*?)\\)\\s*(?:throws[^{]*)?\\{`));
  const req = sig && sig[1].match(/@RequestBody(?:\([^)]*\))?\s+(?:@Valid\s+)?(?:final\s+)?([\w.]+)(?:<[^>]*>)?\s+\w+/);
  const reqType = req ? req[1].split('.').pop() : null;
  const frontText = readFileSync(`C:/Users/samsung/Aulara/${r.fns[0].file}`, 'utf8').split('\r\n').join('\n').split('\n');
  const start = r.fns[0].line - 1;
  let end = start + 1;
  while (end < frontText.length && !/^  \w+: /.test(frontText[end]) && !/^\};/.test(frontText[end])) end++;
  const body = frontText.slice(start, end).join('\n');
  const jm = body.match(/json: (\{[^]*?\})\s*[,)]/);
  if (reqType && !records.has(reqType)) continue;
  if (!jm) continue;
  const inner = jm[1].slice(1, -1);
  const keys = splitTop(inner).map((p) => p.trim().replace(/^\.\.\./, '').split(':')[0].trim()).filter((k) => /^\w+$/.test(k));
  if (!reqType) { if (keys.length) bodyProblems.push(`${r.n} ${r.http} ${r.path}: the function sends {${keys.join(', ')}} but the controller method takes no @RequestBody`); continue; }
  bodiesChecked++;
  const rec = records.get(reqType);
  const extra = keys.filter((k) => !rec.includes(k));
  if (extra.length) bodyProblems.push(`${r.n} ${r.http} ${r.path}: ${r.fns[0].obj}.${r.fns[0].name} sends ${extra.join(', ')} which ${reqType} does not have (${rec.join(', ')})`);
}
console.log(`\nLITERAL REQUEST BODIES checked against the request record: ${bodiesChecked}; problems: ${bodyProblems.length}\n${bodyProblems.join('\n')}`);
writeFileSync(`${SP}/cov17-names.json`, JSON.stringify({ records: records.size, typedefs: typedefs.length, compared, noRecord, typedefProblems, bodiesChecked, bodyProblems }, null, 1));

// self-test: the comparison is not vacuous (a typedef with one field removed and one invented must be reported)
{
  const rec = records.get('SaasSubscriptionResponse');
  const fake = rec.slice(1).concat(['invented']);
  const extra = fake.filter((p) => !rec.includes(p));
  const missing = rec.filter((p) => !fake.includes(p));
  console.log(`\nSELF-TEST: SaasSubscriptionResponse has ${rec.length} components; a doctored typedef is reported as extra [${extra}] / missing [${missing}]`);
  const t = typedefs.find((x) => x.name === 'SaasSubscriptionResponse');
  console.log(`real typedef lists ${t.props.length} properties: ${t.props.join(', ')}`);
}

// ---- call sites in the screens: every object literal handed to an API function against the request record of that route
{
  const SRC = 'C:/Users/samsung/Aulara/src';
  const srcFiles = [];
  const w = (d) => { for (const e of readdirSync(d, { withFileTypes: true })) { const p = join(d, e.name); if (e.isDirectory()) { if (e.name !== 'api' && e.name !== 'locales') w(p); } else if (/\.jsx?$/.test(e.name)) srcFiles.push(p); } };
  w(SRC);
  const reqOf = new Map(); // obj.name -> { type, fields }
  for (const r of joined) {
    if (!r.fns?.length) continue;
    const src = findController(r.controller);
    const sig = src.match(new RegExp(`\b${r.java}\s*\(([\s\S]*?)\)\s*(?:throws[^{]*)?\{`));
    const req = sig && sig[1].match(/@RequestBody(?:\([^)]*\))?\s+(?:@Valid\s+)?(?:final\s+)?([\w.]+)(?:<[^>]*>)?\s+\w+/);
    const t = req ? req[1].split('.').pop() : null;
    if (t && records.has(t)) reqOf.set(`${r.fns[0].obj}.${r.fns[0].name}`, { type: t, fields: records.get(t) });
  }
  let sites = 0; let skipped = 0; const problems = [];
  for (const file of srcFiles) {
    const text = readFileSync(file, 'utf8').split('\r\n').join('\n');
    for (const [key, { type, fields }] of reqOf) {
      const re = new RegExp(`\b${key.replace('.', '\.')}\(`, 'g');
      let m;
      while ((m = re.exec(text))) {
        let depth = 1; let i = re.lastIndex;
        for (; i < text.length && depth > 0; i++) { if ('({['.includes(text[i])) depth++; else if (')}]'.includes(text[i])) depth--; }
        const args = splitTop(text.slice(re.lastIndex, i - 1));
        const lit = args.find((a) => a.trim().startsWith('{'));
        if (!lit) { skipped++; continue; }
        const keys = splitTop(lit.trim().slice(1, -1)).map((p) => p.trim()).filter(Boolean);
        if (keys.some((k) => k.startsWith('...'))) { skipped++; continue; }
        const names = keys.map((k) => k.split(':')[0].trim()).filter((k) => /^\w+$/.test(k));
        sites++;
        const extra = names.filter((k) => !fields.includes(k));
        if (extra.length) problems.push(`${file.replace('C:/Users/samsung/Aulara/', '')}: ${key}({ ${extra.join(', ')} }) — ${type} has ${fields.join(', ')}`);
      }
    }
  }
  console.log(`\nSCREEN CALL SITES with an object literal checked against the request record: ${sites} (skipped: ${skipped} with a variable or spread); problems: ${problems.length}\n${problems.join('\n')}`);
}
{
  const withReq = joined.filter((r) => r.fns?.length && ['POST','PUT','PATCH','DELETE'].includes(r.http));
  let ok = 0; const bad = [];
  for (const r of withReq) {
    const src = findController(r.controller);
    const sig = src.match(new RegExp(`\b${r.java}\s*\(([\s\S]*?)\)\s*(?:throws[^{]*)?\{`));
    const req = sig && sig[1].match(/@RequestBody/);
    if (req) ok++; else bad.push(`${r.controller}.${r.java}:${sig ? 'sig-found' : 'NO-SIG'}`);
  }
  console.log('\nDEBUG writes', withReq.length, 'with @RequestBody', ok, 'no body or sig failed:', bad.slice(0, 6).join(' | '));
}
console.log('DEBUG2', javaFiles.length, (findController('AuthController') || '').length, javaFiles.filter((p) => /AuthController/.test(p)).map((p) => p.slice(-60)).join(' | '));
const t = findController('AuthController'); const i = t.indexOf('login'); console.log(JSON.stringify(t.slice(i - 20, i + 120)));
