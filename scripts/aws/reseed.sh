#!/usr/bin/env bash
# Re-creates the demo dataset on a fresh cluster when there is NO backup to restore (first session, or
# a clean demo). Port-forwards the gateway and runs the existing scripts/seed-demo.sh through it, so the
# seed goes through the real API (validation, events, read-models) rather than raw SQL.
#   ./scripts/aws/reseed.sh
#   ADMIN_EMAIL=... ADMIN_PASSWORD=... PLATFORM_ADMIN_EMAIL=... PLATFORM_ADMIN_PASSWORD=... ./scripts/aws/reseed.sh
# Needs the full service set (course/session/subscription/payment) — on the local RAM-constrained
# subset only the identity/organization part of the seed can succeed.
set -euo pipefail
source "$(dirname "$0")/lib.sh"

LOCAL_PORT="${LOCAL_PORT:-18081}"
k get svc api-gateway >/dev/null 2>&1 || die "api-gateway Service not found in $NS"

log "port-forward svc/api-gateway -> localhost:$LOCAL_PORT"
k port-forward svc/api-gateway "$LOCAL_PORT:8080" >/dev/null 2>&1 &
pf=$!
trap 'kill $pf 2>/dev/null || true' EXIT
for _ in $(seq 1 30); do
  curl -s -o /dev/null "http://localhost:$LOCAL_PORT/actuator/health" && break
  sleep 1
done

BASE="http://localhost:$LOCAL_PORT" "$(dirname "$0")/../seed-demo.sh"
