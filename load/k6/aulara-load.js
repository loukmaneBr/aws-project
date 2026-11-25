// BUILD_PLAN_V3 Phase 30 — the repeatable load rig (not a one-off).
//
// Models the *honest* daily profile of a tutoring centre through the PUBLIC gateway: the morning login
// burst, staff reading today's schedule, the per-desk "bell poll" (the known N×polling delta cost),
// attendance views, a payment trickle, and a signup trickle. Each slice is a k6 scenario; the thresholds
// encode Phase 30's targets so a run either meets them (exit 0) or fails loudly.
//
// Run (against the dev stack or staging — never a shared prod without sign-off):
//   k6 run -e BASE_URL=http://localhost:8080 \
//          -e ADMIN_EMAIL=admin@aulara.local -e ADMIN_PASSWORD=admin-change-me \
//          load/k6/aulara-load.js
//
// Sizes are documented, not sacred — override any via -e (see CONFIG below). Write-heavy scenarios that
// need seeded rows (attendance submit, payment record) are OFF by default and switch on only when given a
// pool of ids; see docs/PERFORMANCE.md for the seed recipe. Read + auth scenarios run with just a login.

import http from 'k6/http';
import { check } from 'k6';
import { Trend } from 'k6/metrics';
import { SharedArray } from 'k6/data';

// ---- CONFIG (all -e overridable; defaults model one busy centre on the dev stack) -------------------
const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const ADMIN_EMAIL = __ENV.ADMIN_EMAIL || 'admin@aulara.local';
const ADMIN_PASSWORD = __ENV.ADMIN_PASSWORD || 'admin-change-me';
const DURATION = __ENV.DURATION || '2m';

// Per-scenario intensity. The bell poll dominates: desks × (60s / poll-interval) requests per minute.
const DESKS = int(__ENV.DESKS, 8);                 // concurrent front desks polling the bell
const POLL_INTERVAL_S = int(__ENV.POLL_INTERVAL_S, 45); // council contract: 30–60s
const SCHEDULE_RPS = int(__ENV.SCHEDULE_RPS, 5);   // today-schedule reads / sec
const LOGIN_PEAK_RPS = int(__ENV.LOGIN_PEAK_RPS, 6); // morning login burst peak / sec
const SIGNUP_RPS = numEnv(__ENV.SIGNUP_RPS, 0.2);  // signup trickle / sec

// Optional write load — provide CSV id pools to switch these on (else they are skipped).
const SESSION_IDS = csv(__ENV.SESSION_IDS);        // for attendance views
const PAYMENT_ROWS = __ENV.PAYMENT_ROWS || '';     // "subId:studentId,subId:studentId" for payment record

const bellPollTrend = new Trend('bell_poll_latency', true);

function int(v, d) { const n = parseInt(v, 10); return Number.isFinite(n) ? n : d; }
function numEnv(v, d) { const n = parseFloat(v); return Number.isFinite(n) ? n : d; }
function csv(v) { return (v || '').split(',').map((s) => s.trim()).filter(Boolean); }

// The bell-poll cadence as an arrival rate: DESKS desks each polling every POLL_INTERVAL_S seconds.
const BELL_RATE_PER_MIN = Math.max(1, Math.round((DESKS * 60) / POLL_INTERVAL_S));

const paymentRows = new SharedArray('paymentRows', () =>
  PAYMENT_ROWS.split(',').map((s) => s.trim()).filter(Boolean).map((pair) => {
    const [subscriptionId, studentId] = pair.split(':');
    return { subscriptionId: int(subscriptionId, 0), studentId: int(studentId, 0) };
  }));

// ---- SCENARIOS -------------------------------------------------------------------------------------
const scenarios = {
  // Morning login burst: ramp arrivals up to the peak and hold. Exercises bcrypt + token issue.
  morning_login: {
    executor: 'ramping-arrival-rate', exec: 'login',
    startRate: 1, timeUnit: '1s', preAllocatedVUs: 20, maxVUs: 60,
    stages: [
      { target: LOGIN_PEAK_RPS, duration: '20s' },
      { target: LOGIN_PEAK_RPS, duration: DURATION },
      { target: 1, duration: '10s' },
    ],
  },
  // Staff reading today's schedule — steady constant arrival rate.
  schedule_read: {
    executor: 'constant-arrival-rate', exec: 'scheduleRead',
    rate: SCHEDULE_RPS, timeUnit: '1s', duration: DURATION, preAllocatedVUs: 15, maxVUs: 40,
  },
  // The bell poll: the delta read every desk repeats on the council cadence. The known background cost.
  bell_poll: {
    executor: 'constant-arrival-rate', exec: 'bellPoll',
    rate: BELL_RATE_PER_MIN, timeUnit: '1m', duration: DURATION, preAllocatedVUs: 10, maxVUs: 30,
  },
  // Signup trickle through the open, throttled funnel.
  signup_trickle: {
    executor: 'constant-arrival-rate', exec: 'signup',
    rate: Math.max(1, Math.round(SIGNUP_RPS * 60)), timeUnit: '1m', duration: DURATION,
    preAllocatedVUs: 5, maxVUs: 15,
  },
};

// Attendance-view load only runs when a session id pool is supplied (reads are safe to repeat).
if (SESSION_IDS.length > 0) {
  scenarios.attendance_view = {
    executor: 'constant-arrival-rate', exec: 'attendanceView',
    rate: int(__ENV.ATTENDANCE_RPS, 3), timeUnit: '1s', duration: DURATION, preAllocatedVUs: 10, maxVUs: 30,
  };
}
// Payment recording is a mutation — only with an explicit row pool (it writes real rows).
if (paymentRows.length > 0) {
  scenarios.payment_record = {
    executor: 'constant-arrival-rate', exec: 'paymentRecord',
    rate: int(__ENV.PAYMENT_RPM, 6), timeUnit: '1m', duration: DURATION, preAllocatedVUs: 5, maxVUs: 15,
  };
}

// ---- THRESHOLDS — Phase 30 targets (documented, not sacred; tune with staging numbers) -------------
export const options = {
  scenarios,
  thresholds: {
    'http_req_failed': ['rate<0.01'],                                  // error rate ≈ 0
    'http_req_duration{scenario:morning_login}': ['p(95)<500'],        // auth incl. bcrypt
    'http_req_duration{scenario:schedule_read}': ['p(95)<300'],
    'bell_poll_latency': ['p(95)<200'],                                // the indexed delta must stay cheap
    'http_req_duration{scenario:signup_trickle}': ['p(95)<500'],
    'http_req_duration{scenario:attendance_view}': ['p(95)<300'],
    'http_req_duration{scenario:payment_record}': ['p(95)<400'],
  },
};

// ---- SETUP: one login, shared to the read scenarios; discover a checkpoint for the bell poll ---------
export function setup() {
  const res = doLogin();
  check(res, { 'setup login 200': (r) => r.status === 200 });
  const token = res.json('token');
  if (!token) {
    throw new Error(`setup login failed (${res.status}): ${res.body}`);
  }
  // A checkpoint just in the past so the bell poll asks for a realistic, mostly-empty delta.
  const checkpoint = new Date(Date.now() - 5 * 60 * 1000).toISOString().slice(0, 19);
  return { token, checkpoint };
}

function doLogin() {
  return http.post(`${BASE_URL}/api/users/login`, JSON.stringify({ email: ADMIN_EMAIL, password: ADMIN_PASSWORD }),
    { headers: { 'Content-Type': 'application/json' } });
}

function authHeaders(token) {
  return { headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' } };
}

// ---- SCENARIO FUNCTIONS ----------------------------------------------------------------------------
export function login() { // morning_login
  const res = doLogin();
  check(res, { 'login 200 + token': (r) => r.status === 200 && !!r.json('token') });
}

export function scheduleRead(data) { // today's schedule
  const res = http.get(`${BASE_URL}/api/sessions?scope=today`, authHeaders(data.token));
  check(res, { 'schedule 2xx': (r) => r.status >= 200 && r.status < 300 });
}

export function bellPoll(data) { // the delta poll — measured on its own trend for the p95 gate
  const res = http.get(`${BASE_URL}/api/sessions?updatedAfter=${data.checkpoint}`, authHeaders(data.token));
  bellPollTrend.add(res.timings.duration);
  check(res, { 'bell poll 2xx': (r) => r.status >= 200 && r.status < 300 });
}

export function attendanceView(data) {
  const id = SESSION_IDS[Math.floor(Math.random() * SESSION_IDS.length)];
  const res = http.get(`${BASE_URL}/api/sessions/${id}/attendance`, authHeaders(data.token));
  check(res, { 'attendance view 2xx/404': (r) => r.status < 500 });
}

export function paymentRecord(data) {
  const row = paymentRows[Math.floor(Math.random() * paymentRows.length)];
  const today = new Date().toISOString().slice(0, 10);
  const body = JSON.stringify({ subscriptionId: row.subscriptionId, studentId: row.studentId,
    amount: 100.0, method: 'CASH', paidAt: today });
  const res = http.post(`${BASE_URL}/api/payments`, body, authHeaders(data.token));
  check(res, { 'payment 2xx': (r) => r.status >= 200 && r.status < 300 });
}

export function signup() { // open funnel; unique slug/email each iteration (matches SignupRequest)
  const n = `${__VU}-${__ITER}-${Date.now()}`;
  const slug = `load-${n}`.toLowerCase().replace(/[^a-z0-9-]/g, '').slice(0, 50);
  const body = JSON.stringify({
    orgName: `Load ${n}`, slug, timezone: 'Africa/Casablanca',
    ownerName: 'Load Admin', ownerEmail: `load-${n}@load.test`, ownerPassword: 'load-Password-123',
  });
  const res = http.post(`${BASE_URL}/api/signup`, body, { headers: { 'Content-Type': 'application/json' } });
  // 2xx (accepted) or 429 (throttle bit) are both valid outcomes under load; 5xx is not.
  check(res, { 'signup not 5xx': (r) => r.status < 500 });
}
