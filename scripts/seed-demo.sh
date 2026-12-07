#!/usr/bin/env bash
# Seeds a demo dataset through the API gateway — on EKS, run it via ./scripts/aws/reseed.sh.
#   BASE=http://localhost:8080 ADMIN_EMAIL=admin@aulara.local ADMIN_PASSWORD=admin-change-me ./scripts/seed-demo.sh
# Idempotence: safe-ish to re-run (duplicate emails are rejected with 409 and skipped).
#
# Two-org living proof (BUILD_PLAN_V3 Phase 10): set the platform-operator credentials to also
# provision a SECOND organization and demonstrate the platform/tenant isolation boundary:
#   PLATFORM_ADMIN_EMAIL=... PLATFORM_ADMIN_PASSWORD=... ./scripts/seed-demo.sh
# (these must match AULARA_PLATFORM_ADMIN_EMAIL / AULARA_PLATFORM_ADMIN_PASSWORD on organization-service).
set -uo pipefail

BASE="${BASE:-http://localhost:8080}"
ADMIN_EMAIL="${ADMIN_EMAIL:-admin@aulara.local}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-admin-change-me}"
# Login is tenant-scoped by slug (multi-tenant design — no slug-less fallback). The bootstrap admin
# lives in the default org; override ADMIN_ORG_SLUG to seed a different tenant's admin.
ADMIN_ORG_SLUG="${ADMIN_ORG_SLUG:-aulara}"

say()  { printf '\n== %s\n' "$*"; }
val()  { grep -o "\"$2\":[0-9]*" <<<"$1" | head -1 | cut -d: -f2; }
sval() { grep -o "\"$2\":\"[^\"]*\"" <<<"$1" | head -1 | cut -d'"' -f4; }

say "login as bootstrap admin ($ADMIN_EMAIL)"
LOGIN=$(curl -s "$BASE/api/users/login" -H 'Content-Type: application/json' \
  -d "{\"email\":\"$ADMIN_EMAIL\",\"password\":\"$ADMIN_PASSWORD\",\"organizationSlug\":\"$ADMIN_ORG_SLUG\"}")
TOKEN=$(sval "$LOGIN" token)
[ -n "$TOKEN" ] || { echo "login failed: $LOGIN"; exit 1; }
AUTH="Authorization: Bearer $TOKEN"
J='Content-Type: application/json'

# POST with retry: right after a cold boot, inter-service registry caches can lag ~30s and
# return 503 — retrying is enough.
post() {
  local out code
  for attempt in 1 2 3 4; do
    # Body via stdin, not as an argument: on Windows Git-Bash, arguments to curl.exe are re-encoded to the
    # ANSI code page, turning UTF-8 like "—" into invalid bytes (0x97). Stdin passes the bytes untouched.
    out=$(curl -s -w $'\n%{http_code}' "$BASE$1" -H "$AUTH" -H "$J" --data-binary @- <<<"$2")
    code=${out##*$'\n'}; out=${out%$'\n'*}
    if [ "${code:0:1}" != "5" ]; then echo "$out"; return 0; fi
    sleep 5
  done
  echo "$out"
}

say "teachers"
T1=$(val "$(post /api/users '{"name":"Sarah Lang","email":"sarah@aulara.demo","password":"demo1234","phone":"0611111111","role":"TEACHER","subjectArea":"Languages"}')" id)
T2=$(val "$(post /api/users '{"name":"Marc Math","email":"marc@aulara.demo","password":"demo1234","phone":"0622222222","role":"TEACHER","subjectArea":"Mathematics"}')" id)
echo "teachers: $T1 $T2"

say "parents"
P1=$(val "$(post /api/users '{"name":"Karim Parent","email":"karim@aulara.demo","password":"demo1234","phone":"0633333333","role":"PARENT"}')" id)
P2=$(val "$(post /api/users '{"name":"Lina Parent","email":"lina@aulara.demo","password":"demo1234","phone":"0644444444","role":"PARENT"}')" id)
echo "parents: $P1 $P2"

say "students (Lucas: 2 guardians; Emma: 1; Adam: adult)"
S1=$(val "$(post /api/users "{\"name\":\"Lucas\",\"role\":\"STUDENT\",\"studentType\":\"MINOR\",\"dateOfBirth\":\"2015-03-10\",\"guardianUserIds\":[$P1,$P2]}")" id)
S2=$(val "$(post /api/users "{\"name\":\"Emma\",\"role\":\"STUDENT\",\"studentType\":\"MINOR\",\"dateOfBirth\":\"2013-09-22\",\"guardianUserIds\":[$P1]}")" id)
S3=$(val "$(post /api/users '{"name":"Adam Adult","email":"adam@aulara.demo","password":"demo1234","phone":"0655555555","role":"STUDENT","studentType":"ADULT","dateOfBirth":"2001-01-05"}')" id)
echo "students: $S1 $S2 $S3"

say "courses (the sellable programs)"
C1=$(val "$(post /api/courses '{"name":"English B2"}')" id)
C2=$(val "$(post /api/courses '{"name":"Maths L1"}')" id)
echo "courses: $C1 $C2"

say "groups (each course runs one scheduled group — teacher + capacity live here)"
G1=$(val "$(post "/api/courses/$C1/groups" "{\"name\":\"English B2 — Evening\",\"teacherId\":$T1,\"capacity\":12}")" id)
G2=$(val "$(post "/api/courses/$C2/groups" "{\"name\":\"Maths L1 — Morning\",\"teacherId\":$T2,\"capacity\":10}")" id)
echo "groups: $G1 $G2"

say "enrollments (into groups)"
post "/api/groups/$G1/enrollments" "{\"studentId\":$S1}" >/dev/null
post "/api/groups/$G1/enrollments" "{\"studentId\":$S2}" >/dev/null
post "/api/groups/$G1/enrollments" "{\"studentId\":$S3}" >/dev/null
post "/api/groups/$G2/enrollments" "{\"studentId\":$S1}" >/dev/null
echo "enrolled: Lucas+Emma+Adam -> English group, Lucas -> Maths group"

say "subscriptions (PACK 10, 30 days, 150.00) — entitlement stays per course"
TODAY=$(date +%F); END=$(date -d "+30 days" +%F 2>/dev/null || date -v+30d +%F)
SUB1=$(val "$(post /api/subscriptions "{\"studentId\":$S1,\"courseId\":$C1,\"type\":\"PACK\",\"totalSessions\":10,\"startDate\":\"$TODAY\",\"endDate\":\"$END\",\"price\":150.00}")" id)
SUB2=$(val "$(post /api/subscriptions "{\"studentId\":$S2,\"courseId\":$C1,\"type\":\"PACK\",\"totalSessions\":10,\"startDate\":\"$TODAY\",\"endDate\":\"$END\",\"price\":150.00}")" id)
SUB3=$(val "$(post /api/subscriptions "{\"studentId\":$S3,\"courseId\":$C1,\"type\":\"MONTHLY\",\"totalSessions\":8,\"startDate\":\"$TODAY\",\"endDate\":\"$END\",\"price\":120.00}")" id)
echo "subscriptions: $SUB1 $SUB2 $SUB3"

say "sessions (one today, one tomorrow, one next week) — scheduled on a group"
NOW_H=$(date +%H)
SES1=$(val "$(post /api/sessions "{\"groupId\":$G1,\"startTime\":\"${TODAY}T18:00:00\"}")" id)
TOM=$(date -d "+1 day" +%F 2>/dev/null || date -v+1d +%F)
NW=$(date -d "+7 days" +%F 2>/dev/null || date -v+7d +%F)
SES2=$(val "$(post /api/sessions "{\"groupId\":$G2,\"startTime\":\"${TOM}T10:00:00\"}")" id)
SES3=$(val "$(post /api/sessions "{\"groupId\":$G1,\"startTime\":\"${NW}T18:00:00\"}")" id)
echo "sessions: $SES1 $SES2 $SES3"

say "payment (Lucas's pack, cash)"
PAY=$(val "$(post /api/payments "{\"subscriptionId\":$SUB1,\"studentId\":$S1,\"amount\":150.00,\"method\":\"CASH\",\"paidAt\":\"$TODAY\"}")" id)
echo "payment: $PAY"

# ---------------------------------------------------------------------------
# Second organization — Phase 10 living proof of multi-tenancy.
#
# Organizations are provisioned by the PLATFORM_ADMIN through the platform API; a tenant admin (like
# the one used above) cannot — that separation is the point. We create org #2 here as proof the
# control plane provisions independent tenants. Seeding org #2's *data* needs org #2's first
# ORG_ADMIN, which is provisioned manually at this MVP stage (see docs/TENANCY.md): once that admin
# exists, re-run the steps above against its slug login and the tenant-isolation pack guarantees the
# two datasets never see each other.
# ---------------------------------------------------------------------------
PLATFORM_ADMIN_EMAIL="${PLATFORM_ADMIN_EMAIL:-}"
PLATFORM_ADMIN_PASSWORD="${PLATFORM_ADMIN_PASSWORD:-}"
ORG2_SLUG="${ORG2_SLUG:-demo-two}"
ORG2_NAME="${ORG2_NAME:-Second Demo Center}"
ORG2_TZ="${ORG2_TZ:-Africa/Casablanca}"

if [ -z "$PLATFORM_ADMIN_EMAIL" ] || [ -z "$PLATFORM_ADMIN_PASSWORD" ]; then
  say "second organization: skipped"
  echo "   set PLATFORM_ADMIN_EMAIL / PLATFORM_ADMIN_PASSWORD to provision a second tenant (Phase 10 proof)."
else
  say "platform-admin login ($PLATFORM_ADMIN_EMAIL)"
  PLOGIN=$(curl -s "$BASE/api/platform/login" -H "$J" \
    -d "{\"email\":\"$PLATFORM_ADMIN_EMAIL\",\"password\":\"$PLATFORM_ADMIN_PASSWORD\"}")
  PTOKEN=$(sval "$PLOGIN" token)
  if [ -z "$PTOKEN" ]; then
    echo "   platform login failed: $PLOGIN"
  else
    PAUTH="Authorization: Bearer $PTOKEN"

    say "provision second organization ($ORG2_SLUG, $ORG2_TZ)"
    OUT=$(curl -s -w $'\n%{http_code}' "$BASE/api/platform/organizations" -H "$PAUTH" -H "$J" \
      -d "{\"slug\":\"$ORG2_SLUG\",\"name\":\"$ORG2_NAME\",\"timezone\":\"$ORG2_TZ\"}")
    CODE=${OUT##*$'\n'}; BODY=${OUT%$'\n'*}
    case "$CODE" in
      201) echo "   created org #$(val "$BODY" id) — $ORG2_SLUG";;
      409) echo "   org '$ORG2_SLUG' already exists — fine (idempotent).";;
      *)   echo "   unexpected HTTP $CODE: $BODY";;
    esac

    say "both tenants exist (platform view)"
    curl -s "$BASE/api/platform/organizations" -H "$PAUTH" \
      | grep -o '"slug":"[^"]*"' | cut -d'"' -f4 | sed 's/^/   - /'

    # The org-1 tenant admin token must be refused by the platform API: tenant != platform.
    SEP=$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/platform/organizations" -H "$AUTH")
    say "isolation boundary: org-1 tenant token on the platform API -> HTTP $SEP (expect 403)"
  fi
fi

say "done — demo data ready. Log in as karim@aulara.demo / demo1234 (parent of Lucas & Emma),"
echo "   sarah@aulara.demo / demo1234 (teacher), adam@aulara.demo / demo1234 (adult student)."
