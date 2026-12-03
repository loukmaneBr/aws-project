#!/usr/bin/env bash
# Backup / restore of the JWT revocation state kept in Redis, so a session teardown does not "un-revoke"
# tokens. Only the security keys are saved (rate-limit / lockout counters are meant to be short-lived):
#   aulara:jwt:blacklist:<jti>        revoked access tokens       (written by user-service, read by the gateway)
#   aulara:user:deactivated:<userId>  deactivated users' tokens   (same)
#
#   ./scripts/aws/redis-state.sh backup  <file>    # writes "key<TAB>expire-at-ms<TAB>value" lines
#   ./scripts/aws/redis-state.sh restore <file>    # re-creates the keys with the SAME absolute expiry
#   ./scripts/aws/redis-state.sh count             # number of revocation keys currently in Redis
#
# Expiry is captured as an ABSOLUTE Unix time (PEXPIRETIME) and restored with SET … PXAT, so a token
# revoked for 40 more minutes is still revoked for exactly those minutes — no longer, no shorter. Keys whose
# expiry passed while the cluster was down are skipped (their tokens are expired anyway). SET … NX never
# overwrites a key that already exists in the live Redis. The gateway's fail-closed policy is untouched:
# while Redis is unreachable every revocation check still fails closed.
#
# Works with the single Redis (DEV, kind, compose-like) and with Redis Sentinel (DEMO): in Sentinel mode the
# writes go to the CURRENT primary, asked from the local Sentinel. Requires Redis >= 7.0 (PEXPIRETIME, PXAT).
# The file contains token ids (jti) and user ids — no tokens or secrets — and is written with mode 600.
set -euo pipefail
source "$(dirname "$0")/lib.sh"

PATTERNS=('aulara:jwt:blacklist:*' 'aulara:user:deactivated:*')

# redis-cli inside a Redis pod; the password (if any) stays in the pod (REDIS_PASSWORD env of the container).
rcli() {  # $1 = pod, rest = redis-cli args
  local pod="$1"; shift
  k exec -i "$pod" -c redis -- sh -c \
    'if [ -n "${REDIS_PASSWORD:-}" ]; then export REDISCLI_AUTH="$REDIS_PASSWORD"; fi; exec redis-cli --no-auth-warning "$@"' \
    redis-cli "$@"
}

# The pod that currently holds the primary role.
primary_pod() {
  has_pod "$REDIS_POD" || die "Redis pod $REDIS_POD not found in namespace $NS"
  if k get svc redis-headless >/dev/null 2>&1; then
    local addr
    addr=$(rcli "$REDIS_POD" -p 26379 SENTINEL get-master-addr-by-name mymaster | head -1 | tr -d '\r')
    [ -n "$addr" ] || die "Sentinel did not report a primary for 'mymaster'"
    echo "${addr%%.*}"          # redis-1.redis-headless.aulara.svc.cluster.local -> redis-1
  else
    echo "$REDIS_POD"
  fi
}

# Lua (runs atomically inside Redis): SCAN each pattern, emit key, absolute expiry (ms), value.
read -r -d '' DUMP_LUA <<'LUA' || true
local out = {}
for _, pat in ipairs(ARGV) do
  local cursor = "0"
  repeat
    local r = redis.call("SCAN", cursor, "MATCH", pat, "COUNT", 1000)
    cursor = r[1]
    for _, key in ipairs(r[2]) do
      local v = redis.call("GET", key)
      if v then
        table.insert(out, key .. "\t" .. redis.call("PEXPIRETIME", key) .. "\t" .. v)
      end
    end
  until cursor == "0"
end
return out
LUA

dump_from() {  # $1 = pod — fails (non-zero) if Redis could not be read: an empty backup must never pass
  local raw
  printf '%s\n' "$DUMP_LUA" | k exec -i "$1" -c redis -- sh -c 'cat > /tmp/aulara-revocations.lua' || return 1
  raw=$(rcli "$1" --raw --eval /tmp/aulara-revocations.lua , "${PATTERNS[@]}") || return 1
  case "$raw" in ERR*|*"(error)"*|NOAUTH*|WRONGPASS*) printf 'redis error: %s\n' "$raw" >&2; return 1 ;; esac
  printf '%s\n' "$raw" | tr -d '\r' | grep -v '^$' || true
}

redis_now_ms() {  # Redis' own clock, so expiry filtering does not depend on the operator's clock
  rcli "$1" --raw TIME | tr -d '\r' | awk 'NR==1{s=$1} NR==2{printf "%d\n", s*1000 + int($1/1000)}'
}

cmd="${1:-}"; file="${2:-}"
case "$cmd" in
  backup)
    [ -n "$file" ] || die "usage: $0 backup <file>"
    pod=$(primary_pod)
    now=$(redis_now_ms "$pod")
    umask 077
    [ -n "$now" ] || die "cannot read the Redis clock on $pod"
    body=$(dump_from "$pod") || die "could not read the revocation keys from $pod — backup NOT written"
    { echo "# aulara redis revocation state; taken_at_ms=$now; source=$pod"
      [ -z "$body" ] || printf '%s\n' "$body"; } > "$file"
    n=$(grep -vc '^#' "$file" || true)
    # Independent cross-check (plain SCAN outside Lua): an export must never silently come back short.
    seen=0
    for p in "${PATTERNS[@]}"; do
      c=$(rcli "$pod" --scan --pattern "$p" | tr -d '\r' | grep -c . || true)
      seen=$((seen + c))
    done
    # Keys may expire between the two reads, so the export may exceed the recount, never fall short of it.
    [ "$n" -ge "$seen" ] || die "export holds $n keys but $pod has $seen — backup rejected"
    log "redis revocations: $n keys saved from $pod -> $file"
    ;;
  restore)
    [ -s "$file" ] || die "usage: $0 restore <file> (file missing or empty)"
    head -1 "$file" | grep -q '^# aulara redis revocation state' || die "$file is not a redis-state backup"
    pod=$(primary_pod)
    now=$(redis_now_ms "$pod")
    # Build SET commands; quote key and value for redis-cli's stdin parser.
    # awk alone skips the header: with zero keys `grep -v '^#'` exits 1 and pipefail aborts silently.
    cmds=$(awk -F'\t' -v now="$now" '
      function q(s) { gsub(/\\/, "\\\\", s); gsub(/"/, "\\\"", s); return "\"" s "\"" }
      /^#/ { next }
      NF < 3 { next }
      $2 == -1 { print "SET " q($1) " " q($3) " NX"; kept++; next }
      $2 > now { print "SET " q($1) " " q($3) " NX PXAT " $2; kept++; next }
      { expired++ }
      END { printf "%d %d\n", kept, expired > "/dev/stderr" }' "$file" 2>"${TMPDIR:-/tmp}/redis-restore-counts.$$")
    read -r kept expired < "${TMPDIR:-/tmp}/redis-restore-counts.$$"; rm -f "${TMPDIR:-/tmp}/redis-restore-counts.$$"
    if [ "${kept:-0}" -gt 0 ]; then
      out=$(printf '%s\n' "$cmds" | rcli "$pod" | tr -d '\r')
      created=$(printf '%s\n' "$out" | grep -c '^OK$' || true)
    else
      created=0
    fi
    # Verify: every still-valid key from the backup is now present with the same absolute expiry.
    missing=$(LC_ALL=C comm -23 \
      <(awk -F'\t' -v now="$now" '!/^#/ && ($2 == -1 || $2 > now) {print $1 "\t" $2}' "$file" | LC_ALL=C sort) \
      <(dump_from "$pod" | awk -F'\t' '{print $1 "\t" $2}' | LC_ALL=C sort) | wc -l)
    log "redis revocations: $kept valid in backup, $expired expired (skipped), $created created on $pod, $((kept - created)) already present"
    [ "$missing" -eq 0 ] || die "$missing revocation keys missing or with a different expiry after restore"
    log "redis revocations VERIFIED (key set and absolute expiries match)"
    ;;
  count)
    pod=$(primary_pod)
    dump_from "$pod" | wc -l
    ;;
  *) die "usage: $0 backup <file> | restore <file> | count" ;;
esac
