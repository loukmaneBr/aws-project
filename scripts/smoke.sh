#!/usr/bin/env bash
# BUILD_PLAN_V3 Phase 28 smoke suite — the post-deploy gate. Three checks through the PUBLIC gateway:
# health sweep, login, and one write path. Runs in the deploy pipeline against staging, and locally
# against the dev stack:
#   BASE_URL=http://localhost:8080 SMOKE_EMAIL=admin@aulara.local SMOKE_PASSWORD=admin-change-me ./scripts/smoke.sh
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
EMAIL="${SMOKE_EMAIL:-${AULARA_BOOTSTRAP_ADMIN_EMAIL:-}}"
PASSWORD="${SMOKE_PASSWORD:-${AULARA_BOOTSTRAP_ADMIN_PASSWORD:-}}"
# Login is tenant-scoped: identify the centre by its slug (multi-tenant design — there is no
# slug-less fallback). The bootstrap admin lives in the default org (AULARA_DEFAULT_ORG_SLUG).
ORG_SLUG="${SMOKE_ORG_SLUG:-${AULARA_DEFAULT_ORG_SLUG:-aulara}}"
HEALTH_RETRIES="${HEALTH_RETRIES:-60}"

fail() { echo "SMOKE FAIL: $*" >&2; exit 1; }
command -v curl >/dev/null || fail "curl is required"
command -v jq   >/dev/null || fail "jq is required"
[ -n "$EMAIL" ] && [ -n "$PASSWORD" ] || fail "set SMOKE_EMAIL/SMOKE_PASSWORD (or the bootstrap admin env)"

echo "1/3 gateway health at ${BASE_URL} ..."
for i in $(seq 1 "$HEALTH_RETRIES"); do
  status=$(curl -fsS "${BASE_URL}/actuator/health" 2>/dev/null | jq -r '.status' 2>/dev/null || echo DOWN)
  [ "$status" = "UP" ] && { echo "    gateway UP"; break; }
  [ "$i" -eq "$HEALTH_RETRIES" ] && fail "gateway not UP after ${HEALTH_RETRIES} tries (last: ${status})"
  sleep 5
done

echo "2/3 login as ${EMAIL} (org ${ORG_SLUG}) ..."
login=$(curl -sS -X POST "${BASE_URL}/api/users/login" \
  -H 'Content-Type: application/json' \
  -d "$(jq -nc --arg e "$EMAIL" --arg p "$PASSWORD" --arg s "$ORG_SLUG" \
        '{email:$e, password:$p, organizationSlug:$s}')") \
  || fail "login request failed"
token=$(echo "$login" | jq -r '.token // empty')
[ -n "$token" ] || fail "login returned no token: ${login}"
echo "    got an access token"

echo "3/3 write path: create a branch ..."
name="smoke-$(date +%s)"
code=$(curl -sS -o /tmp/smoke-branch.json -w '%{http_code}' -X POST "${BASE_URL}/api/organization/branches" \
  -H "Authorization: Bearer ${token}" -H 'Content-Type: application/json' \
  -d "$(jq -nc --arg n "$name" '{name:$n, active:true}')") || true
case "$code" in
  2*) echo "    branch created (HTTP ${code})" ;;
  *)  fail "branch create returned HTTP ${code}: $(cat /tmp/smoke-branch.json 2>/dev/null || true)" ;;
esac

echo "SMOKE PASS"
