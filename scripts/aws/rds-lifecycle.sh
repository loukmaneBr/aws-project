#!/usr/bin/env bash
# RDS PostgreSQL lifecycle between Learner Lab sessions (instance aulara-db by default).
#
#   status                 state, class, Multi-AZ, endpoint, and when AWS will auto-start a stopped instance
#   start                  start and wait until available, then write the endpoint (see `endpoint`)
#   stop                   stop (storage-only billing) and tag the stop time; AWS restarts it after 7 days
#   ensure-stopped         stop it again if AWS auto-started it (or it was left running) — run at session end
#                          and whenever the 7-day window is near
#   snapshot [id]          manual snapshot (kept until deleted), waits until available
#   delete-with-snapshot   final snapshot + delete — for gaps longer than 7 days   [RDS_DELETE_CONFIRM=yes]
#   restore [snapshot-id]  re-create aulara-db from a snapshot (latest aulara-db-final-* by default) with the
#                          SAME identifier, so the endpoint hostname is unchanged; then write the endpoint
#   endpoint               write POSTGRES_HOST / POSTGRES_PORT of the CURRENT instance to $RDS_ENV_FILE
#                          (consumed by the EKS overlay's ConfigMap generator) and print them
#   multi-az on|off        convert online (apply-immediately). Run during a REHEARSAL session, not on
#                          presentation day: the conversion takes 20-40 min and doubles the hourly price
#   failover-test          reboot with forced failover (Multi-AZ only) and time it   [FAILOVER_CONFIRM=yes;
#                          refused when PRESENTATION_DAY=1]
#
# Env: DB_ID (aulara-db), AWS_REGION (us-east-1), RDS_ENV_FILE (.aws-session/rds.env), DRY_RUN=1 prints the
# AWS commands instead of running them. For `restore`: RDS_SUBNET_GROUP, RDS_SG_ID, RDS_CLASS (db.t4g.small),
# RDS_MULTI_AZ (false) — normally the Terraform database layer's outputs.
#
# Uses only the RDS API on resources named $DB_ID / tagged Project=aulara; never touches lab-owned resources.
set -euo pipefail

DB_ID="${DB_ID:-aulara-db}"
export AWS_REGION="${AWS_REGION:-us-east-1}" AWS_PAGER=""
RDS_ENV_FILE="${RDS_ENV_FILE:-.aws-session/rds.env}"
STOP_TAG="aulara:stopped-at"

log() { printf '[%s] %s\n' "$(date -u +%H:%M:%S)" "$*" >&2; }
die() { printf 'FATAL: %s\n' "$*" >&2; exit 1; }
aws_() { if [ "${DRY_RUN:-}" = "1" ]; then echo "  [dry-run] aws $*" >&2; else aws "$@"; fi; }
q() { aws rds describe-db-instances --db-instance-identifier "$DB_ID" --query "DBInstances[0].$1" --output text 2>/dev/null; }
state() { q DBInstanceStatus || echo "absent"; }
arn() { q DBInstanceArn; }

wait_state() {  # $1 = target status
  [ "${DRY_RUN:-}" = "1" ] && return 0
  local s
  for _ in $(seq 1 120); do
    s=$(state); [ "$s" = "$1" ] && return 0
    log "  $DB_ID is $s, waiting for $1"; sleep 20
  done
  die "$DB_ID did not reach $1"
}

write_endpoint() {
  [ "${DRY_RUN:-}" = "1" ] && { log "  [dry-run] would write $RDS_ENV_FILE"; return 0; }
  local host port
  host=$(q Endpoint.Address); port=$(q Endpoint.Port)
  [ -n "$host" ] && [ "$host" != "None" ] || die "no endpoint yet (status: $(state))"
  mkdir -p "$(dirname "$RDS_ENV_FILE")"
  printf 'POSTGRES_HOST=%s\nPOSTGRES_PORT=%s\n' "$host" "$port" > "$RDS_ENV_FILE"
  log "endpoint $host:$port -> $RDS_ENV_FILE"
  echo "$host:$port"
}

cmd="${1:-status}"
case "$cmd" in
  status)
    s=$(state)
    echo "instance:  $DB_ID ($s)"
    [ "$s" = "absent" ] && { echo "snapshots:"; aws rds describe-db-snapshots --snapshot-type manual \
        --query "DBSnapshots[?starts_with(DBSnapshotIdentifier,'$DB_ID')].[DBSnapshotIdentifier,SnapshotCreateTime,Status]" \
        --output text | sort -k2; exit 0; }
    echo "class:     $(q DBInstanceClass)   multi-AZ: $(q MultiAZ)   storage: $(q AllocatedStorage) GB"
    echo "endpoint:  $(q Endpoint.Address):$(q Endpoint.Port)"
    if [ "$s" = "stopped" ]; then
      stopped=$(aws rds list-tags-for-resource --resource-name "$(arn)" \
        --query "TagList[?Key=='$STOP_TAG'].Value" --output text)
      if [ -n "$stopped" ] && [ "$stopped" != "None" ]; then
        echo "stopped at: $stopped  -> AWS auto-starts it around $(date -u -d "$stopped + 7 days" '+%Y-%m-%dT%H:%MZ' 2>/dev/null || echo '+7 days')"
      fi
    fi
    ;;
  start)   # idempotent: also when it is already starting, modifying (Multi-AZ change) or still stopping
    s=$(state)
    case "$s" in
      available) ;;
      stopped) aws_ rds start-db-instance --db-instance-identifier "$DB_ID" >/dev/null; wait_state available ;;
      stopping) wait_state stopped; aws_ rds start-db-instance --db-instance-identifier "$DB_ID" >/dev/null; wait_state available ;;
      absent) die "$DB_ID does not exist — create it with the database layer (runbook D.4) or rds-lifecycle.sh restore" ;;
      *) wait_state available ;;   # starting, modifying, backing-up, rebooting, configuring-*, ...
    esac
    write_endpoint
    ;;
  stop|ensure-stopped)
    s=$(state)
    case "$s" in   # transitional states: wait for a stable one first (a re-run must not fail)
      stopping) wait_state stopped; s=stopped ;;
      starting|modifying|backing-up|rebooting|configuring-*|upgrading)
        wait_state available; s=available ;;
    esac
    case "$s" in
      stopped) log "$DB_ID already stopped" ;;
      available)
        aws_ rds stop-db-instance --db-instance-identifier "$DB_ID" >/dev/null
        aws_ rds add-tags-to-resource --resource-name "$(arn)" --tags "Key=$STOP_TAG,Value=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
        wait_state stopped
        log "$DB_ID stopped — storage-only billing; AWS will auto-start it in 7 days (run ensure-stopped before then)" ;;
      absent) log "$DB_ID does not exist (snapshot-and-delete mode?)" ;;
      *) die "$DB_ID is '$s' — retry when it is available or stopped" ;;
    esac
    ;;
  snapshot)
    id="${2:-$DB_ID-manual-$(date -u +%Y%m%dT%H%M%SZ)}"
    aws_ rds create-db-snapshot --db-instance-identifier "$DB_ID" --db-snapshot-identifier "$id" \
      --tags Key=Project,Value=aulara >/dev/null
    [ "${DRY_RUN:-}" = "1" ] || aws rds wait db-snapshot-available --db-snapshot-identifier "$id"
    log "snapshot $id available"
    ;;
  delete-with-snapshot)
    [ "${RDS_DELETE_CONFIRM:-}" = "yes" ] || die "refusing without RDS_DELETE_CONFIRM=yes"
    s=$(state); [ "$s" = "absent" ] && { log "$DB_ID already deleted"; exit 0; }
    [ "$s" = "stopped" ] && { aws_ rds start-db-instance --db-instance-identifier "$DB_ID" >/dev/null; wait_state available; }
    final="$DB_ID-final-$(date -u +%Y%m%dT%H%M%SZ)"
    aws_ rds modify-db-instance --db-instance-identifier "$DB_ID" --no-deletion-protection --apply-immediately >/dev/null
    aws_ rds delete-db-instance --db-instance-identifier "$DB_ID" --final-db-snapshot-identifier "$final" >/dev/null
    [ "${DRY_RUN:-}" = "1" ] || aws rds wait db-snapshot-available --db-snapshot-identifier "$final"
    log "deleted $DB_ID; final snapshot $final (restore with: $0 restore $final)"
    ;;
  restore)
    [ "$(state)" = "absent" ] || die "$DB_ID still exists — restore re-creates it under the same identifier"
    snap="${2:-$(aws rds describe-db-snapshots --snapshot-type manual \
      --query "reverse(sort_by(DBSnapshots[?starts_with(DBSnapshotIdentifier,'$DB_ID-final-')],&SnapshotCreateTime))[0].DBSnapshotIdentifier" \
      --output text)}"
    [ -n "$snap" ] && [ "$snap" != "None" ] || die "no snapshot to restore from"
    : "${RDS_SUBNET_GROUP:?set RDS_SUBNET_GROUP (Terraform database output)}" "${RDS_SG_ID:?set RDS_SG_ID (Terraform database output)}"
    log "restoring $DB_ID from $snap (10-20 min)"
    multi=$([ "${RDS_MULTI_AZ:-false}" = "true" ] && echo --multi-az || echo --no-multi-az)
    aws_ rds restore-db-instance-from-db-snapshot --db-instance-identifier "$DB_ID" --db-snapshot-identifier "$snap" \
      --db-instance-class "${RDS_CLASS:-db.t4g.small}" --db-subnet-group-name "$RDS_SUBNET_GROUP" \
      --vpc-security-group-ids "$RDS_SG_ID" --no-publicly-accessible "$multi" --deletion-protection \
      --copy-tags-to-snapshot --tags Key=Project,Value=aulara >/dev/null
    wait_state available
    write_endpoint
    log "restored. The Terraform database layer still describes $DB_ID: run 'terraform plan' there to confirm no drift"
    ;;
  endpoint)
    write_endpoint
    ;;
  multi-az)
    case "${2:-}" in on) flag=--multi-az ;; off) flag=--no-multi-az ;; *) die "usage: $0 multi-az on|off" ;; esac
    [ "${PRESENTATION_DAY:-}" = "1" ] && die "refusing a Multi-AZ conversion on presentation day — do it in a rehearsal"
    aws_ rds modify-db-instance --db-instance-identifier "$DB_ID" "$flag" --apply-immediately >/dev/null
    log "conversion requested ($2) — status 'modifying' for 20-40 min, the database stays available"
    ;;
  failover-test)
    [ "${FAILOVER_CONFIRM:-}" = "yes" ] || die "refusing without FAILOVER_CONFIRM=yes"
    [ "${PRESENTATION_DAY:-}" = "1" ] && die "refusing a failover test on presentation day — validate in a rehearsal"
    [ "$(q MultiAZ)" = "True" ] || die "$DB_ID is not Multi-AZ"
    az_before=$(q AvailabilityZone); t0=$(date +%s)
    aws_ rds reboot-db-instance --db-instance-identifier "$DB_ID" --force-failover >/dev/null
    sleep 10; wait_state available
    log "failover done in $(( $(date +%s) - t0 ))s: primary AZ $az_before -> $(q AvailabilityZone)"
    ;;
  *) die "usage: $0 status|start|stop|ensure-stopped|snapshot [id]|delete-with-snapshot|restore [snap]|endpoint|multi-az on|off|failover-test" ;;
esac
