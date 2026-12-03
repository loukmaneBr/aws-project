#!/usr/bin/env bash
# Copies the application secrets of a project env file (default .env.prod) into SSM Parameter Store as
# SecureString /aulara/<env>/AULARA_*, the names deploy-eks.sh (SECRETS_SSM_PATH) reads. Values are never printed.
#
#   ./scripts/aws/ssm-secrets-from-env.sh dev                 # from .env.prod
#   ./scripts/aws/ssm-secrets-from-env.sh demo .env.prod
#   OVERWRITE=1 ./scripts/aws/ssm-secrets-from-env.sh dev     # replace parameters that already exist
#   DRY_RUN=1  ./scripts/aws/ssm-secrets-from-env.sh dev      # show what would be stored, store nothing
#
# Mapping (env file -> SSM). A required value missing from the file is generated (random 48 chars), except the
# admin e-mail/password, which must come from the file.
#   POSTGRES_APP_PASSWORD           -> AULARA_POSTGRES_PASSWORD        (application DB user; RDS master is Terraform's)
#   RABBITMQ_PASSWORD               -> AULARA_RABBITMQ_PASSWORD
#   JWT_SECRET                      -> AULARA_JWT_SECRET
#   AULARA_PLATFORM_ADMIN_EMAIL     -> AULARA_PLATFORM_ADMIN_EMAIL
#   AULARA_PLATFORM_ADMIN_PASSWORD  -> AULARA_PLATFORM_ADMIN_PASSWORD
#   EMAIL_API_KEY                   -> AULARA_EMAIL_API_KEY            (optional)
#   AULARA_BOOTSTRAP_ADMIN_{EMAIL,PASSWORD,NAME} -> same name          (optional)
#   REDIS_PASSWORD / AULARA_REDIS_PASSWORD -> AULARA_REDIS_PASSWORD    (demo only; generated if absent)
set -euo pipefail
export AWS_PAGER=""

ENV_NAME=${1:-}; ENV_FILE=${2:-.env.prod}
case "$ENV_NAME" in dev|demo) ;; *) echo "usage: $0 dev|demo [env-file]" >&2; exit 2;; esac
[ -f "$ENV_FILE" ] || { echo "env file not found: $ENV_FILE" >&2; exit 1; }
PREFIX="/aulara/$ENV_NAME"

# value of KEY in the env file: last assignment wins, optional "export ", surrounding quotes removed. Not sourced.
val() {
  local line v
  line=$(grep -E "^[[:space:]]*(export[[:space:]]+)?$1=" "$ENV_FILE" | tail -n 1) || true
  [ -n "$line" ] || return 0
  v=${line#*=}
  v=${v%$'\r'}
  case "$v" in \"*\") v=${v#\"}; v=${v%\"};; \'*\') v=${v#\'}; v=${v%\'};; esac
  printf '%s' "$v"
}
looks_placeholder() {
  case "$(printf '%s' "$1" | tr '[:upper:]' '[:lower:]')" in
    *'${'*|*change-me*|*change_me*|*changeme*|*'<'*'>'*) return 0;; esac
  return 1
}
gen() { openssl rand -base64 48 | tr -d '/+=\n' | cut -c1-48; }

tmp=$(mktemp); trap 'rm -f "$tmp"' EXIT; chmod 600 "$tmp"
stored=0; kept=0; skipped=0; failed=0

# put NAME VALUE ORIGIN — value passed through a 600 file, never on the command line
put() {
  local name="$PREFIX/$1" value=$2 origin=$3
  if [ "${OVERWRITE:-0}" != 1 ] && aws ssm get-parameter --name "$name" --query Parameter.Name --output text >/dev/null 2>&1; then
    echo "  kept      $name (exists; OVERWRITE=1 to replace)"; kept=$((kept+1)); return
  fi
  if [ "${DRY_RUN:-0}" = 1 ]; then echo "  would put $name ($origin, ${#value} chars)"; stored=$((stored+1)); return; fi
  printf '%s' "$value" > "$tmp"
  if aws ssm put-parameter --name "$name" --type SecureString --value "file://$tmp" --overwrite >/dev/null; then
    echo "  stored    $name ($origin, ${#value} chars)"; stored=$((stored+1))
  else
    echo "  FAILED    $name" >&2; failed=$((failed+1))
  fi
  : > "$tmp"
}

# from SSM-NAME FILE-KEY [required|generate|optional]
from() {
  local v; v=$(val "$2")
  if [ -n "$v" ] && looks_placeholder "$v"; then echo "  WARN      $2 in $ENV_FILE looks like a placeholder — ignored" >&2; v=""; fi
  if [ -n "$v" ]; then put "$1" "$v" "from $2"; return; fi
  case "$3" in
    generate) put "$1" "$(gen)" "generated" ;;
    required) echo "  MISSING   $2 in $ENV_FILE — set it there (or store $PREFIX/$1 by hand)" >&2; failed=$((failed+1)) ;;
    optional) skipped=$((skipped+1)) ;;
  esac
}

echo "$ENV_FILE -> SSM $PREFIX (account $(aws sts get-caller-identity --query Account --output text))"
from AULARA_POSTGRES_PASSWORD        POSTGRES_APP_PASSWORD           generate
from AULARA_RABBITMQ_PASSWORD        RABBITMQ_PASSWORD               generate
from AULARA_JWT_SECRET               JWT_SECRET                      generate
from AULARA_PLATFORM_ADMIN_EMAIL     AULARA_PLATFORM_ADMIN_EMAIL     required
from AULARA_PLATFORM_ADMIN_PASSWORD  AULARA_PLATFORM_ADMIN_PASSWORD  required
from AULARA_EMAIL_API_KEY            EMAIL_API_KEY                   optional
bp=$(val AULARA_BOOTSTRAP_ADMIN_PASSWORD)   # bootstrap admin: all or nothing (an e-mail without password is useless)
if [ -n "$(val AULARA_BOOTSTRAP_ADMIN_EMAIL)" ] && [ -n "$bp" ] && ! looks_placeholder "$bp"; then
  from AULARA_BOOTSTRAP_ADMIN_EMAIL    AULARA_BOOTSTRAP_ADMIN_EMAIL    optional
  from AULARA_BOOTSTRAP_ADMIN_PASSWORD AULARA_BOOTSTRAP_ADMIN_PASSWORD optional
  from AULARA_BOOTSTRAP_ADMIN_NAME     AULARA_BOOTSTRAP_ADMIN_NAME     optional
else skipped=$((skipped+3)); fi
if [ "$ENV_NAME" = demo ]; then
  if [ -n "$(val AULARA_REDIS_PASSWORD)" ]; then from AULARA_REDIS_PASSWORD AULARA_REDIS_PASSWORD generate
  else from AULARA_REDIS_PASSWORD REDIS_PASSWORD generate; fi
fi

echo "done: $stored stored, $kept kept, $skipped optional absent, $failed problem(s)"
[ "$failed" -eq 0 ]
