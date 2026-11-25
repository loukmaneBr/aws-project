# Aulara — Client Demo Script

A scripted walkthrough of the whole system, one role at a time, using the seed dataset. Every step
is a real call through the API gateway with the expected outcome noted — run it top to bottom in
~10 minutes.

## 0. Bring the system up

```bash
cp .env.example .env                    # set JWT_SECRET + bootstrap admin credentials
./mvnw -B package -DskipTests
docker compose up -d --build            # 13 containers, healthcheck-gated startup
# wait until `docker compose ps` shows everything (healthy), then:
./scripts/seed-demo.sh                  # teachers, parents, children, courses, plans, sessions
```

Seeded people (password `demo1234`): `sarah@aulara.demo` (teacher, English), `marc@aulara.demo`
(teacher, Maths), `karim@aulara.demo` (parent of Lucas & Emma), `lina@aulara.demo` (parent of
Lucas), `adam@aulara.demo` (adult student). Minors have no login — that's by design.

Helper used below (bash):

```bash
BASE=http://localhost:8080
login() { curl -s $BASE/api/users/login -H 'Content-Type: application/json' \
  -d "{\"email\":\"$1\",\"password\":\"$2\"}" | grep -o '"token":"[^"]*"' | cut -d'"' -f4; }
```

---

## Act 1 — The administrator runs the center

```bash
ADMIN=$(login admin@aulara.local admin-change-me)     # your .env credentials
A="Authorization: Bearer $ADMIN"; J='Content-Type: application/json'
```

**Dashboard KPIs** (the four cards + attention feed):
```bash
curl -s $BASE/api/users/stats -H "$A"          # → activeStudents: 3, countsByRole {...}
curl -s $BASE/api/sessions/stats -H "$A"       # → sessionsToday, pendingChangeRequests
curl -s $BASE/api/subscriptions/stats -H "$A"  # → activeCount: 3, expiringSoon[]
curl -s $BASE/api/payments/summary -H "$A"     # → this month's totalCollected + count
```

**Guardrails to show off** — one live plan per student, capacity ceilings, no minors without a guardian:
```bash
# second plan for Lucas (id 6) → 409 Conflict
curl -s -w '\n%{http_code}\n' $BASE/api/subscriptions -H "$A" -H "$J" \
  -d '{"studentId":6,"type":"PACK","totalSessions":5,"startDate":"2026-07-10","endDate":"2026-08-10","price":80}'
# minor without guardians → 400
curl -s -w '\n%{http_code}\n' $BASE/api/users -H "$A" -H "$J" \
  -d '{"name":"No Guardian","role":"STUDENT","studentType":"MINOR"}'
```

**Schedule a session that already started** (so the teacher can take attendance right away —
adjust the timestamp to a few minutes ago, course 2 = English):
```bash
curl -s $BASE/api/sessions -H "$A" -H "$J" \
  -d "{\"courseId\":2,\"startTime\":\"$(date -d '-10 min' '+%FT%H:%M:00')\"}"
# note the returned "id" → SESSION_ID; teacher Sarah instantly gets a "New session assigned" notification
```

---

## Act 2 — The teacher takes attendance (the critical flow)

```bash
SARAH=$(login sarah@aulara.demo demo1234); T="Authorization: Bearer $SARAH"
curl -s "$BASE/api/notifications/unread-count" -H "$T"      # → the bell badge (≥1)
curl -s "$BASE/api/sessions?scope=today" -H "$T"            # → only HER sessions
```

**Roster → mark → partial submit** (Lucas=6 present, Emma=7 absent, Adam=8 left unmarked):
```bash
curl -s $BASE/api/sessions/SESSION_ID/attendance -H "$T"    # roster + "0 of 3 marked"
curl -s -X PUT $BASE/api/sessions/SESSION_ID/attendance -H "$T" -H "$J" \
  -d '{"marks":[{"studentId":6,"status":"PRESENT"},{"studentId":7,"status":"ABSENT"}]}'
curl -s -X POST $BASE/api/sessions/SESSION_ID/attendance/submit -H "$T"
# → sessionStatus: COMPLETED (partial submission allowed; records now read-only)
```

What just happened across the system, automatically:
- **Lucas (PRESENT)**: his pack went from 10 → **9 sessions left** (subscription-service deducted).
- **Emma (ABSENT)**: her guardian Karim received an **absence ALERT**.
- Re-marking now returns **409** — completed sessions are locked.

**Report a change on a future session** (teachers never mutate sessions directly):
```bash
curl -s $BASE/api/sessions/FUTURE_SESSION_ID/change-requests -H "$T" -H "$J" \
  -d '{"type":"CANCEL","note":"Medical appointment"}'        # → status: PENDING
```

---

## Act 3 — The admin reviews the request

```bash
curl -s "$BASE/api/change-requests?status=PENDING" -H "$A"   # the review queue
curl -s -X POST $BASE/api/change-requests/REQUEST_ID/approve -H "$A"
# → the session becomes CANCELLED, every affected family is notified, and Sarah
#   receives "Change request approved". (reject would leave the session untouched)
```

---

## Act 4 — The parent checks in

```bash
KARIM=$(login karim@aulara.demo demo1234); P="Authorization: Bearer $KARIM"
curl -s $BASE/api/users/me -H "$P"                            # → children: Lucas & Emma
curl -s $BASE/api/subscriptions/student/6 -H "$P"             # → Lucas's hero card: 9 left, ACTIVE
curl -s $BASE/api/attendance/students/7 -H "$P"               # → Emma's history: ABSENT badge
curl -s "$BASE/api/notifications?unread=true" -H "$P"         # → absence alert, cancellation notice
curl -s -X POST $BASE/api/notifications/read-all -H "$P"      # → clears the bell
```

**Row-level security, live**: Karim asking for someone else's data →
```bash
curl -s -w '\n%{http_code}\n' $BASE/api/subscriptions/student/8 -H "$P"   # Adam's plan → 403
curl -s -w '\n%{http_code}\n' $BASE/api/sessions/stats -H "$P"            # admin KPIs → 403
```

**Renewal is approval-gated** ("the center will confirm shortly"):
```bash
curl -s -w '\n%{http_code}\n' -X POST $BASE/api/subscriptions/1/renew -H "$P"   # → 202, PENDING
```

---

## Act 5 — The admin closes the loop

```bash
curl -s "$BASE/api/renewal-requests?status=PENDING" -H "$A"
curl -s -X POST $BASE/api/renewal-requests/RENEWAL_ID/approve -H "$A"
# → a NEW subscription row (history preserved), Karim notified "Renewal approved"
curl -s $BASE/api/payments -H "$A" -H "$J" \
  -d '{"subscriptionId":NEW_SUB_ID,"studentId":6,"amount":150.00,"method":"CASH","paidAt":"'$(date +%F)'"}'
curl -s $BASE/api/payments/summary -H "$A"                    # the month total just grew
```

**Broadcast** (admin composer):
```bash
curl -s -X POST $BASE/api/notifications/broadcast -H "$A" -H "$J" \
  -d '{"all":true,"title":"Center closed Friday","message":"National holiday — no sessions."}'
```

---

## Act 6 — The adult student (self-service mirror)

```bash
ADAM=$(login adam@aulara.demo demo1234); S="Authorization: Bearer $ADAM"
curl -s $BASE/api/users/me -H "$S"                            # own profile, no children block
curl -s $BASE/api/subscriptions/student/8 -H "$S"             # own plan (self = own recipient)
curl -s "$BASE/api/sessions?scope=upcoming" -H "$S"           # only courses he's enrolled in
curl -s $BASE/api/attendance/students/8/summary -H "$S"       # own attendance rate
```

---

## Behind the curtain (for technical audiences)

- Eureka registry: http://localhost:8761 — all 7 services registered.
- RabbitMQ: http://localhost:15672 (guest/guest) — `tutoring.events` exchange, per-consumer
  queues, and the `tutoring.events.dlq` parking queue for poison messages.
- Swagger UI per service: see [API.md](API.md). Screen-by-screen call map: [DASHBOARDS.md](DASHBOARDS.md).
- Payments are a **manual office ledger** — there is no online payment gateway anywhere, by design.
