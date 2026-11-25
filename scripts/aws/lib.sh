#!/usr/bin/env bash
# Shared helpers for the Kubernetes (kind / EKS) persistence scripts. Sourced, not executed.
#
# Env (all optional):
#   NAMESPACE     app namespace              (default: aulara)
#   KUBE_CONTEXT  kubectl context            (default: current context)
#   PG_POD        Postgres StatefulSet pod   (default: postgres-0)
#   PG_SUPERUSER  dump/restore as superuser  (default: aulara) — NOT the app role: aulara_app is
#                 subject to RLS FORCE, so a dump taken as it would silently miss tenant rows.
#   MONGO_POD     Mongo StatefulSet pod      (default: mongodb-0; skipped if absent)

# Git-Bash on Windows rewrites POSIX-looking args (e.g. the in-pod path /tmp/x.dump) into Windows paths
# before calling native programs like kubectl.exe. Disable that; it is a no-op on Linux/macOS.
export MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL='*'

NS="${NAMESPACE:-aulara}"
PG_POD="${PG_POD:-postgres-0}"
PG_SUPERUSER="${PG_SUPERUSER:-aulara}"
MONGO_POD="${MONGO_POD:-mongodb-0}"

# One database per service (database-per-service) — same list as scripts/backup-stopgap.sh.
DBS=(organization_db user_db course_db session_db subscription_db payment_db)

# Backend Deployments that hold DB connections (scaled to 0 during a restore). Missing ones are skipped.
APP_DEPLOYMENTS=(api-gateway organization-service user-service course-service session-service
                 subscription-service payment-service notification-service)

k() { kubectl ${KUBE_CONTEXT:+--context "$KUBE_CONTEXT"} -n "$NS" "$@"; }
log() { printf '[%s] %s\n' "$(date -u +%H:%M:%S)" "$*"; }
die() { printf 'FATAL: %s\n' "$*" >&2; exit 1; }
has_pod() { k get pod "$1" >/dev/null 2>&1; }
has_deploy() { k get deploy "$1" >/dev/null 2>&1; }
