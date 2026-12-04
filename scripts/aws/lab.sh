#!/usr/bin/env bash
# One command to start, check and stop an Aulara lab session (AWS Academy Learner Lab, from CloudShell).
#
#   ./scripts/aws/lab.sh up dev|demo   start the environment — or resume an interrupted start
#   ./scripts/aws/lab.sh down          back up + verify, then delete everything billed by the hour
#   ./scripts/aws/lab.sh status        what runs now (cluster, application, RDS, ALB, Jenkins)
#   ./scripts/aws/lab.sh check         health audit of the running environment (read-only, exit 1 on a problem)
#   ./scripts/aws/lab.sh logs          watch the running (or last) up/down
#   ./scripts/aws/lab.sh jenkins [N]   Jenkins build results + the last N lines of the latest build (no UI needed)
#
# Run `git pull` first: Terraform and these scripts come from this checkout (Jenkins builds GitHub main).
# `up` and `down` run detached from the terminal: Ctrl-C or closing the browser tab does not stop them
# (`logs` to watch again). CloudShell itself stops EVERYTHING after ~20 min without a key press (clicks do not count)
# (output does not count either): press Enter now and then — the watcher reminds you every 10 min.
# Both are idempotent — after any failure or a closed CloudShell, run the same command again: it resumes,
# nothing that exists is re-created, a backup is restored only once per cluster, and a Terraform state lock
# left by a closed CloudShell session is removed.
#
# up   1 Terraform backends (init every time: CloudShell wipes /tmp)
#      2 guards: foundation applied once (runbook D), no OTHER environment running
#      3 application secrets in SSM /aulara/<env> (existing values are kept)
#      4 RDS start ‖ session layer (NAT, EKS, nodes, add-ons, Jenkins) — in parallel, ~20 min
#      5 database layer: Multi-AZ on for demo, off for dev; refused if the plan deletes/replaces anything
#      6 kubeconfig + cluster add-ons (AWS Load Balancer Controller, Prometheus + Grafana)
#      7 application: Jenkins deploys it by itself (images reused from ECR when the sources did not change);
#        waits for the 9 Deployments and the ALB, shows the Jenkins log if the build fails
#      8 data: restores the latest S3 backup once per cluster (Mongo, Redis revocations, DLQ), deploys frozen
#      9 smoke test (home 200, bad login 401) and the Namecheap CNAME to set
# down cleanup.sh: freeze, drain, backup + verify (S3), delete the ALB and volumes, destroy the session
#      layer, stop RDS — then verifies that nothing billable by the hour remains. If the backup cannot be
#      verified it aborts and puts the application back (nothing is deleted).
set -Eeuo pipefail
trap 'echo "FATAL: unexpected failure (exit $?) at lab.sh line $LINENO: $BASH_COMMAND" >&2' ERR   # never a silent exit
SELF="$(cd "$(dirname "$0")" && pwd)/$(basename "$0")"   # absolute: the detached re-run starts from the repo root
cd "$(dirname "$SELF")/../.."
source scripts/aws/lib.sh

export PATH="$HOME/bin:$PATH" AWS_PAGER=""
export AWS_REGION="${AWS_REGION:-us-east-1}"
export AWS_DEFAULT_REGION="$AWS_REGION"
export TF_PLUGIN_CACHE_DIR="${TF_PLUGIN_CACHE_DIR:-/tmp/tf-plugins}" TF_IN_AUTOMATION=1
LOGDIR="${LAB_LOGDIR:-$HOME/aulara-lab-logs}"
PIDFILE="$LOGDIR/lab.pid"
CLUSTER=aulara
APP_DEPLOYS="api-gateway organization-service user-service course-service session-service subscription-service payment-service notification-service frontend"
JB=/var/lib/docker/volumes/jenkins_home/_data/jobs/aulara/builds   # Jenkins build logs on its instance
mkdir -p "$LOGDIR" "$TF_PLUGIN_CACHE_DIR"
cmd="${1:-}"; arg="${2:-}"

tf() { local l=$1; shift; terraform -chdir="terraform/$l" "$@"; }
step() { log "== $*"; }

# ------------------------------------------------------------------ detached run (survives Ctrl-C / tab close)
running_pid() { [ -s "$PIDFILE" ] && kill -0 "$(cat "$PIDFILE")" 2>/dev/null && cat "$PIDFILE"; }

watch_log() {  # $1 = log, $2 = pid of the run (empty: just print the end)
  if [ -n "${2:-}" ]; then
    # CloudShell ends idle sessions — and every process in them — after 20-30 min without keyboard input.
    ( while sleep 600; do printf '\n>>> keep CloudShell open: press Enter in this terminal (only typing counts, not clicks) <<<\n\n'; done ) & NAG=$!
    trap 'kill "$NAG" 2>/dev/null; echo; log "stopped watching — it continues in the background: ./scripts/aws/lab.sh logs"; exit 0' INT
    tail -n +1 --pid="$2" -f "$1" || true
    kill "$NAG" 2>/dev/null || true
  else tail -n 60 "$1"; fi
  tail -n 2 "$1" | grep -q '^LAB-RESULT: OK'
}

detach() {
  local p f
  if p=$(running_pid); then log "an up/down is already running (pid $p) — watching it"; watch_log "$LOGDIR/lab-last.log" "$p"; exit $?; fi
  f="$LOGDIR/lab-$cmd-$(date -u +%Y%m%dT%H%M%SZ).log"
  ln -sfn "$f" "$LOGDIR/lab-last.log"
  # setsid: own session, so neither Ctrl-C here nor the terminal closing reaches terraform/kubectl.
  LAB_DETACHED=1 setsid nohup "$SELF" "$@" </dev/null >"$f" 2>&1 &
  echo $! > "$PIDFILE"
  log "running in the background (pid $!) — Ctrl-C only stops watching; './scripts/aws/lab.sh logs' to watch again"
  log "log: $f"
  watch_log "$f" "$(cat "$PIDFILE")"
}

finish() {
  local rc=$?
  if [ "$rc" -eq 0 ]; then echo "LAB-RESULT: OK"
  else echo "LAB-RESULT: FAILED (exit $rc) — fix the cause above and run the same command again (it resumes)"; fi
  rm -f "$PIDFILE"
}

# ------------------------------------------------------------------ common
prereqs() {
  local t
  for t in aws terraform kubectl helm jq curl setsid; do
    command -v "$t" >/dev/null || die "$t not found — one-time tool install: docs/LAB_RUNBOOK.md C.1"
  done
  ACCOUNT=""
  for _ in 1 2 3 4 5 6 7 8 9 10 11 12; do   # right after a CloudShell (re)connect the credentials take a moment
    ACCOUNT=$(aws sts get-caller-identity --query Account --output text 2>/dev/null || true)
    [ -n "$ACCOUNT" ] && break
    sleep 5
  done
  [ -n "$ACCOUNT" ] || die "no AWS credentials after 1 min — run this in the CloudShell of the lab account (is the lab started?)"
  BUCKET="aulara-tfstate-$ACCOUNT"; BACKUP_BUCKET="aulara-backups-$ACCOUNT"
  export TF_VAR_state_bucket="$BUCKET"
  log "account $ACCOUNT — code $(git log -1 --format='%h (%cd)' --date=format:'%Y-%m-%d %H:%M' 2>/dev/null || echo '?') — 'git pull' first if it changed"
}

init_layers() {
  local l
  for l in foundation database session; do
    tf "$l" init -input=false -no-color -backend-config="bucket=$BUCKET" >"$LOGDIR/init-$l.log" 2>&1 \
      || { tail -n 20 "$LOGDIR/init-$l.log" >&2; die "terraform init $l failed (log $LOGDIR/init-$l.log)"; }
  done
}

# A CloudShell session closed in the middle of a Terraform run (idle timeout) leaves its S3 lock file behind,
# and every later plan fails "Error acquiring the state lock". Called before lab.sh starts any Terraform run.
clear_stale_locks() {
  local l lock id who
  for l in "$@"; do
    lock=$(aws s3 cp "s3://$BUCKET/$l/terraform.tfstate.tflock" - 2>/dev/null) || continue
    [ -n "$lock" ] || continue
    id=$(jq -r '.ID // empty' <<<"$lock"); who=$(jq -r '.Who // "?"' <<<"$lock")
    pgrep -x terraform >/dev/null 2>&1 && die "terraform already runs in this CloudShell (another tab?) and holds the $l lock — let it finish"
    case "$who" in
      cloudshell-user@*)
        log "removing a stale $l state lock (left by a closed CloudShell session: $who, $(jq -r '.Created // "?"' <<<"$lock"))"
        tf "$l" force-unlock -force "$id" >/dev/null ;;
      *) die "the $l state is locked by $who ($(jq -r '.Operation // "?"' <<<"$lock")) — if nothing runs there: terraform -chdir=terraform/$l force-unlock $id" ;;
    esac
  done
}

running_env() { { tf session output -raw node_group 2>/dev/null || true; } | sed -n 's/^aulara-//p'; }

# Plan, refuse destructive changes to protected resources, apply. $1 layer, $2 env, $3 protected-address regex.
tf_apply() {
  local layer=$1 env=$2 protect=$3 plan rc=0 bad
  plan=$(mktemp "/tmp/aulara-$layer.XXXXXX")
  tf "$layer" plan -input=false -no-color -detailed-exitcode -var-file="../environments/$env.tfvars" \
    -var "state_bucket=$BUCKET" -out="$plan" >"$LOGDIR/$layer-plan.log" 2>&1 || rc=$?
  case $rc in
    0) rm -f "$plan"; log "$layer: up to date"; return 0 ;;
    2) ;;
    *) rm -f "$plan"; tail -n 30 "$LOGDIR/$layer-plan.log" >&2; die "terraform plan $layer failed (log $LOGDIR/$layer-plan.log)" ;;
  esac
  bad=$(tf "$layer" show -json "$plan" | jq -r --arg re "$protect" \
    '.resource_changes[]? | select((.change.actions | index("delete")) and (.address | test($re))) | .address')
  if [ -n "$bad" ]; then
    rm -f "$plan"
    die "$layer: the plan would DELETE or REPLACE: $(echo $bad) — refused. Review: terraform -chdir=terraform/$layer plan -var-file=../environments/$env.tfvars"
  fi
  log "$layer: $(grep -E '^Plan:' "$LOGDIR/$layer-plan.log" || echo 'changes')"
  tf "$layer" apply -input=false -no-color "$plan" >"$LOGDIR/$layer-apply.log" 2>&1 \
    || { rm -f "$plan"; tail -n 30 "$LOGDIR/$layer-apply.log" >&2; die "terraform apply $layer failed (log $LOGDIR/$layer-apply.log)"; }
  rm -f "$plan"
  log "$layer: $(grep -E 'Apply complete' "$LOGDIR/$layer-apply.log" | tail -n 1)"
}

kubeconfig() { aws eks update-kubeconfig --name "$CLUSTER" --region "$AWS_REGION" >/dev/null 2>&1; }
cluster_exists() { aws eks describe-cluster --name "$CLUSTER" >/dev/null 2>&1; }
alb_host() { k get ingress aulara -o jsonpath='{.status.loadBalancer.ingress[0].hostname}' 2>/dev/null || true; }
ready_deploys() {  # how many of the 9 application Deployments are fully available
  k get deploy --no-headers 2>/dev/null | awk -v want=" $APP_DEPLOYS " \
    'index(want, " " $1 " ") { split($2, r, "/"); if (r[1] == r[2] && r[2] > 0) n++ } END { print n + 0 }'
}

# ------------------------------------------------------------------ Jenkins (no UI needed: SSM Run Command)
jenkins_id() {
  aws ec2 describe-instances --filters "Name=tag:Name,Values=aulara-jenkins*" Name=instance-state-name,Values=running \
    --query 'Reservations[].Instances[].InstanceId' --output text 2>/dev/null | awk '{print $1}'
}
jenkins_run() {  # $1 = shell command run as root on the Jenkins instance; prints its stdout
  local id cid s
  id=$(jenkins_id); [ -n "$id" ] || return 1
  cid=$(aws ssm send-command --instance-ids "$id" --document-name AWS-RunShellScript \
        --parameters "$(jq -n --arg c "$1" '{commands: [$c]}')" --query Command.CommandId --output text 2>/dev/null) || return 1
  for _ in $(seq 1 20); do
    sleep 3
    s=$(aws ssm get-command-invocation --command-id "$cid" --instance-id "$id" --query Status --output text 2>/dev/null || true)
    case "$s" in Success|Failed|Cancelled|TimedOut) break ;; esac
  done
  aws ssm get-command-invocation --command-id "$cid" --instance-id "$id" --query StandardOutputContent --output text 2>/dev/null
}
jenkins_status() {  # "build #N: running|SUCCESS|FAILURE|ABORTED", "no build yet", "booting"
  local out
  out=$(jenkins_run "cd $JB 2>/dev/null || { echo 'no build yet'; exit 0; }; b=\$(ls | grep -E '^[0-9]+\$' | sort -n | tail -n 1); [ -n \"\$b\" ] || { echo 'no build yet'; exit 0; }; r=\$(tail -c 400 \$b/log 2>/dev/null | grep -ao 'Finished: [A-Z]*' | tail -n 1 | cut -d' ' -f2); echo \"build #\$b: \${r:-running}\"" 2>/dev/null || true)
  printf '%s\n' "${out:-booting}" | sed -n 1p
}
# The deploy freeze lives on the aulara namespace, which the teardown deletes: from then on a push would let
# Jenkins re-deploy into the dying cluster (and leave an orphaned ALB). So `down` stops the Jenkins container
# first, and starts it again if the teardown aborts.
jenkins_pause() {
  [ -n "$(jenkins_id)" ] || return 0
  if jenkins_run 'docker stop -t 30 jenkins >/dev/null && echo paused' | grep -q paused; then
    log "Jenkins paused for the teardown (no deployment can race it)"
  else log "WARN  could not pause Jenkins — do not push to GitHub until the teardown is done"; fi
}
jenkins_resume() {
  [ -n "$(jenkins_id)" ] || return 0
  if jenkins_run 'docker start jenkins >/dev/null && echo resumed' | grep -q resumed; then log "Jenkins resumed"
  else log "WARN  could not restart Jenkins: aws ssm start-session --target $(jenkins_id), then: sudo docker start jenkins"; fi
}
jenkins_tail() {
  jenkins_run "cd $JB && b=\$(ls | grep -E '^[0-9]+\$' | sort -n | tail -n 1) && echo \"--- Jenkins build #\$b (last ${1:-40} lines)\" && tail -n ${1:-40} \$b/log | sed -E 's/\x1b\[8mha:[^\x1b]*\x1b\[0m//g; s/\x1b\[[0-9;]*m//g' | cut -c1-220" || true
}

# ------------------------------------------------------------------ up
wait_app() {
  local deadline n alb j last="" failed_at=0
  deadline=$(( $(date +%s) + ${APP_TIMEOUT:-3600} ))
  while :; do
    n=$(ready_deploys); alb=$(alb_host)
    if [ "$n" -eq 9 ] && [ -n "$alb" ]; then log "application ready: 9/9 Deployments available, ALB $alb"; return 0; fi
    j=$(jenkins_status)
    case "$j" in
      *FAILURE*|*ABORTED*)   # give a fix just pushed 5 min to start a newer build (SCM polling: 2 min)
        [ "$failed_at" -gt 0 ] || failed_at=$(date +%s)
        if [ $(( $(date +%s) - failed_at )) -ge 300 ]; then
          jenkins_tail 40 >&2
          die "the Jenkins build failed ($j). Fix and push (Jenkins builds again within 2 min), then run the same command again"
        fi ;;
      *) failed_at=0 ;;
    esac
    [ "$n|$j|$alb" = "$last" ] || log "  Deployments available $n/9, ALB ${alb:-not yet}, Jenkins: $j"
    last="$n|$j|$alb"
    [ "$(date +%s)" -lt "$deadline" ] || { jenkins_tail 40 >&2; die "application not ready after ${APP_TIMEOUT:-3600}s"; }
    sleep 30
  done
}

restore_once() {
  local prev latest listing
  prev=$(kk get ns "$NS" -o jsonpath='{.metadata.annotations.aulara\.io/restored-from}' 2>/dev/null || true)
  if [ -n "$prev" ]; then log "data already restored in this cluster (from: $prev) — skipped"; return 0; fi
  # The latest VERIFIED backup (backup.sh writes backups/<stamp>.verified after its verification passed);
  # backups made before those markers existed: the latest one.
  listing=$(aws s3 ls "s3://$BACKUP_BUCKET/backups/" 2>/dev/null || true)
  latest=$(printf '%s\n' "$listing" | awk '$NF ~ /\.verified$/ {sub(/\.verified$/, "", $NF); print $NF}' | sort | tail -n 1)
  [ -n "$latest" ] || latest=$(printf '%s\n' "$listing" | awk '$1 == "PRE" {print $2}' | tr -d / | sort | tail -n 1)
  if [ -z "$latest" ]; then
    log "no backup in s3://$BACKUP_BUCKET/backups/ yet — the in-cluster stores start empty"
    kk annotate ns "$NS" --overwrite aulara.io/restored-from=none >/dev/null
    return 0
  fi
  log "restoring s3://$BACKUP_BUCKET/backups/$latest (Mongo, Redis revocations, DLQ — PostgreSQL is RDS and was kept)"
  kk annotate ns "$NS" --overwrite "aulara.io/deploy-freeze=restore $latest" >/dev/null   # Jenkins does not deploy meanwhile
  if RESTORE_CONFIRM=yes ./scripts/aws/restore.sh "s3://$BACKUP_BUCKET/backups/$latest" >"$LOGDIR/restore.log" 2>&1; then
    kk annotate ns "$NS" aulara.io/deploy-freeze- >/dev/null
    kk annotate ns "$NS" --overwrite "aulara.io/restored-from=$latest" >/dev/null
    grep -E 'VERIFIED|restore complete' "$LOGDIR/restore.log" | sed 's/^/  /' >&2 || true
  else
    kk annotate ns "$NS" aulara.io/deploy-freeze- >/dev/null 2>&1 || true
    tail -n 30 "$LOGDIR/restore.log" >&2
    die "restore failed (log $LOGDIR/restore.log) — the application was scaled back up; run the same command again to retry"
  fi
}

smoke() {  # through the ALB with the real Host header: no DNS needed
  local alb domain scheme code="" login=""
  alb=$(alb_host); [ -n "$alb" ] || die "smoke test: no ALB"
  domain=$(tf foundation output -raw app_domain 2>/dev/null || true); domain=${domain:-localhost}
  for _ in $(seq 1 30); do   # a new ALB needs a minute or two before its name resolves
    for scheme in https http; do
      code=$(curl -sk -o /dev/null -w '%{http_code}' --max-time 10 "$scheme://$alb/" -H "Host: $domain" || true)
      [ "$code" = 200 ] && break 2
    done
    sleep 10
  done
  [ "$code" = 200 ] || die "smoke test: the home page answers ${code:-nothing} through the ALB"
  login=$(curl -sk -o /dev/null -w '%{http_code}' --max-time 20 -X POST "$scheme://$alb/api/platform/login" \
    -H "Host: $domain" -H 'Content-Type: application/json' \
    -d '{"email":"nobody@example.com","password":"wrong-password-1"}' || true)
  [ "$login" = 401 ] || die "smoke test: a bad platform login answered ${login:-nothing} (expected 401: ALB -> gateway -> user-service -> RDS)"
  log "smoke test OK ($scheme): home 200, bad login 401 (ALB -> gateway -> user-service -> RDS)"
}

up() {
  local env=$1 cur rds ses dbrc=0
  prereqs
  step "1/9 Terraform backends"; init_layers; clear_stale_locks database session
  step "2/9 guards"
  [ -n "$(tf foundation output -raw ecr_registry 2>/dev/null || true)" ] \
    || die "the foundation layer is not applied — one-time setup: docs/LAB_RUNBOOK.md Part D"
  cur=$(running_env)
  [ -z "$cur" ] || [ "$cur" = "$env" ] \
    || die "a $cur session is running: './scripts/aws/lab.sh down' first (dev and demo share the session state)"
  [ -z "$cur" ] && log "no session running — creating $env" || log "$env session exists — resuming / reconciling"
  step "3/9 application secrets (SSM /aulara/$env)"
  ./scripts/aws/ssm-secrets-from-env.sh "$env" 2>&1 | tail -n 1
  step "4/9 RDS start ‖ session infrastructure ($env: NAT, EKS, nodes, Jenkins) — about 20 min"
  ./scripts/aws/rds-lifecycle.sh start >"$LOGDIR/rds-start.log" 2>&1 & rds=$!
  ( tf_apply session "$env" '^aws_eks_(cluster|node_group)\.' ) & ses=$!
  if ! wait "$rds"; then tail -n 20 "$LOGDIR/rds-start.log" >&2; wait "$ses" || true; die "RDS did not start (log $LOGDIR/rds-start.log)"; fi
  log "RDS available"
  step "5/9 database layer ($env)"
  ( tf_apply database "$env" '.' ) || dbrc=$?   # never leave the session apply running alone (state lock)
  wait "$ses" || die "the session infrastructure failed (logs $LOGDIR/session-*.log) — run the same command again"
  [ "$dbrc" -eq 0 ] || die "the database layer failed (logs $LOGDIR/database-*.log) — run the same command again"
  step "6/9 kubeconfig + cluster add-ons"
  kubeconfig || die "cannot write the kubeconfig for $CLUSTER"
  ./scripts/aws/install-cluster-addons.sh "$env" >"$LOGDIR/addons.log" 2>&1 \
    || { tail -n 30 "$LOGDIR/addons.log" >&2; die "cluster add-ons failed (log $LOGDIR/addons.log)"; }
  log "add-ons ready (ALB controller, Prometheus, Grafana)"
  step "7/9 application (Jenkins builds when the sources changed, then deploys)"
  wait_app
  step "8/9 data"
  restore_once
  step "9/9 smoke test"
  smoke
  ./scripts/aws/show-endpoint.sh 2>&1 || true
  log "$env is UP — check it: ./scripts/aws/lab.sh check — stop it: ./scripts/aws/lab.sh down"
}

# ------------------------------------------------------------------ down
final_checks() {
  local bad=0 v
  v=$(aws eks list-clusters --query "clusters[?@=='$CLUSTER']" --output text)
  [ -z "$v" ] || { log "  STILL THERE: EKS cluster $v"; bad=1; }
  v=$(aws ec2 describe-nat-gateways --filter Name=tag:Project,Values=aulara Name=state,Values=pending,available \
      --query 'NatGateways[].NatGatewayId' --output text)
  [ -z "$v" ] || { log "  STILL THERE: NAT gateway $v"; bad=1; }
  v=$(aws elbv2 describe-load-balancers --query "LoadBalancers[?starts_with(LoadBalancerName,'aulara') || starts_with(LoadBalancerName,'k8s-aulara')].LoadBalancerName" --output text)
  [ -z "$v" ] || { log "  STILL THERE: load balancer $v"; bad=1; }
  v=$(aws ec2 describe-instances --filters Name=tag:eks:cluster-name,Values="$CLUSTER" Name=instance-state-name,Values=pending,running,stopping \
      --query 'Reservations[].Instances[].InstanceId' --output text)
  v="$v $(aws ec2 describe-instances --filters "Name=tag:Name,Values=aulara-jenkins*" Name=instance-state-name,Values=pending,running,stopping \
      --query 'Reservations[].Instances[].InstanceId' --output text)"
  [ -z "${v// /}" ] || { log "  STILL THERE: EC2 instances $v"; bad=1; }
  v=$(aws ec2 describe-volumes --filters Name=status,Values=available Name=tag-key,Values=kubernetes.io/created-for/pvc/name \
      --query 'Volumes[].VolumeId' --output text)
  [ -z "$v" ] || log "  WARN orphaned PVC volumes (data is in the backup; ~\$0.08/GB-month): $v — aws ec2 delete-volume --volume-id <id>"
  v=$(./scripts/aws/rds-lifecycle.sh status 2>/dev/null | sed -n 1p)   # sed reads to the end: no SIGPIPE under pipefail
  log "  RDS: $v"
  case "$v" in *"(stopped)"*|*"(absent)"*) ;; *) log "  RDS is not stopped"; bad=1 ;; esac
  [ "$bad" -eq 0 ] || die "billable resources remain (above) — run './scripts/aws/lab.sh down' again"
  log "nothing billable by the hour remains (kept: VPC, ECR images, S3 backups, stopped RDS, certificate, SSM)"
}

down() {
  local env
  prereqs
  step "1/4 Terraform backends"; init_layers; clear_stale_locks session
  env=$(running_env)
  if [ -z "$env" ] && [ -z "$(tf session state list 2>/dev/null || true)" ]; then
    step "2/4 no session infrastructure in the Terraform state — nothing to destroy"
  else
    env=${env:-dev}
    step "2/4 teardown of the $env session — backup first"
    jenkins_pause
    if cluster_exists && kubeconfig && k get deploy api-gateway >/dev/null 2>&1; then
      if ! CLEANUP_CONFIRM=yes S3_BUCKET="$BACKUP_BUCKET" TERRAFORM_DESTROY=1 TF_SESSION_DIR=terraform/session \
          TF_VAR_FILE="../environments/$env.tfvars" RDS_ACTION=stop AWS_VERIFY=1 ./scripts/aws/cleanup.sh; then
        kk get ns "$NS" >/dev/null 2>&1 && jenkins_resume   # aborted before deleting anything: back to normal
        die "teardown stopped (reason above) — when it aborted before the destructive phase, the application runs again"
      fi
    else
      log "no application in the cluster (nothing to back up) — destroying the session layer directly"
      if cluster_exists && kubeconfig; then   # Ingress/volumes first: the ALB controller must delete what it made
        kk delete ingress --all -A --wait=true --timeout=300s >/dev/null 2>&1 || true
        kk delete ns aulara monitoring --wait=true --timeout=600s >/dev/null 2>&1 || true
      fi
      tf session destroy -input=false -no-color -auto-approve -var-file="../environments/$env.tfvars" \
        -var "state_bucket=$BUCKET" >"$LOGDIR/session-destroy.log" 2>&1 \
        || { tail -n 30 "$LOGDIR/session-destroy.log" >&2; die "terraform destroy failed (log $LOGDIR/session-destroy.log)"; }
      log "session layer destroyed"
    fi
  fi
  step "3/4 RDS"
  ./scripts/aws/rds-lifecycle.sh stop
  step "4/4 nothing billable left?"
  final_checks
  log "DOWN — click 'End Lab' in the Learner Lab. Next session: git pull && ./scripts/aws/lab.sh up dev|demo"
}

# ------------------------------------------------------------------ status / check
status() {
  local s env n alb
  prereqs >/dev/null 2>&1 || true
  if p=$(running_pid); then echo "lab.sh:    an up/down is running (pid $p) — ./scripts/aws/lab.sh logs"; fi
  if cluster_exists; then
    env=$(aws eks list-nodegroups --cluster-name "$CLUSTER" --query 'nodegroups[0]' --output text 2>/dev/null | sed 's/^aulara-//')
    echo "session:   $env — EKS $(aws eks describe-cluster --name "$CLUSTER" --query cluster.status --output text)"
    if kubeconfig && kk get nodes >/dev/null 2>&1; then
      echo "nodes:     $(kk get nodes --no-headers | awk '$2=="Ready"' | wc -l) Ready"
      n=$(ready_deploys); alb=$(alb_host)
      echo "app:       $n/9 Deployments available; pods not ready: $(k get pods --no-headers 2>/dev/null | awk '$3!="Completed" {split($2,r,"/"); if (r[1]!=r[2]) print $1}' | tr '\n' ' ')"
      echo "ALB:       ${alb:-none}"
    fi
    echo "Jenkins:   $(jenkins_status)"
  else
    echo "session:   none (no EKS cluster) — nothing billed by the hour except a running RDS"
  fi
  s=$(./scripts/aws/rds-lifecycle.sh status 2>/dev/null | sed -n '1,2p' | tr '\n' ' ')
  echo "RDS:       $s"
}

check() {  # read-only health audit; exit 1 if anything is wrong
  local fail=0 v env px
  prereqs >/dev/null 2>&1
  cluster_exists && kubeconfig || die "no running session"
  env=$(aws eks list-nodegroups --cluster-name "$CLUSTER" --query 'nodegroups[0]' --output text | sed 's/^aulara-//')
  ok() { log "  OK    $*"; }
  ko() { log "  FAIL  $*"; fail=1; }
  log "health check of the $env session"
  v=$(kk get nodes --no-headers | awk '$2!="Ready"' | wc -l); [ "$v" -eq 0 ] && ok "nodes all Ready" || ko "$v node(s) not Ready"
  v=$(ready_deploys); [ "$v" -eq 9 ] && ok "9/9 application Deployments available" || ko "$v/9 application Deployments available"
  v=$(k get pods --no-headers | awk '$3!="Completed" {split($2,r,"/"); if (r[1]!=r[2]) print $1}' | tr '\n' ' ')
  [ -z "$v" ] && ok "every pod ready" || ko "pods not ready: $v"
  v=$(k get pods --no-headers | awk '$4 > 3 {print $1 "(" $4 ")"}' | tr '\n' ' ')
  [ -z "$v" ] && ok "no pod restarting repeatedly" || ko "restarts: $v"
  for d in $APP_DEPLOYS; do
    [ "$d" = frontend ] && continue
    v=$(k logs "deploy/$d" --since=30m 2>/dev/null | grep -c ' ERROR ' || true)
    [ "$v" -eq 0 ] || log "  WARN  $d: $v ERROR log lines in the last 30 min"
  done
  if [ "$env" = demo ]; then
    v=$(k exec redis-0 -c sentinel -- sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli --no-auth-warning -p 26379 SENTINEL master mymaster' 2>/dev/null \
        | paste - - | awk '$1=="num-slaves" || $1=="num-other-sentinels" {printf "%s=%s ", $1, $2}')
    case "$v" in *"num-slaves=2"*"num-other-sentinels=2"*) ok "Redis Sentinel: primary + 2 replicas, 3 Sentinels" ;; *) ko "Redis Sentinel: $v" ;; esac
  fi
  # Pods created while the CloudWatch add-on auto-instrumented everything (before 7175c45) carry its agents:
  # NODE_OPTIONS breaks mongosh in mongodb-0, so the teardown backup fails. Fix: rollout restart the owner.
  v=$(kk get pods -A -o json | jq -r '.items[] | select([.spec.initContainers[]?.name] | any(startswith("opentelemetry-auto"))) | "\(.metadata.namespace)/\(.metadata.name)"' | tr '\n' ' ')
  [ -z "$v" ] && ok "no pod with injected OpenTelemetry agents" || ko "injected OpenTelemetry agents (kubectl rollout restart their StatefulSet/Deployment): $v"
  v=$(rabbit_dlq_depth 2>/dev/null || echo "?")
  [ "$v" = 0 ] && ok "RabbitMQ dead-letter queue empty" || log "  WARN  $DLQ_NAME holds $v message(s) (replay: docs/runbooks)"
  px=/api/v1/namespaces/monitoring/services/kube-prometheus-stack-prometheus:http-web/proxy/api/v1
  v=$(kk get --raw "$px/targets?state=active" 2>/dev/null | jq -r '[.data.activeTargets[] | select(.health != "up") | .labels.job] | unique | join(" ")' || echo "?")
  [ -z "$v" ] && ok "Prometheus: every scrape target up" || ko "Prometheus targets down: $v"
  v=$(kk get --raw "$px/alerts" 2>/dev/null | jq -r '[.data.alerts[] | select(.state == "firing" and (.labels.alertname | IN("Watchdog", "InfoInhibitor") | not)) | .labels.alertname] | unique | join(" ")' || echo "?")
  [ -z "$v" ] && ok "no alert firing" || log "  WARN  alerts firing: $v"
  v=$(aws rds describe-db-instances --db-instance-identifier aulara-db --query 'DBInstances[0].[DBInstanceStatus,MultiAZ,StorageEncrypted,PubliclyAccessible]' --output text)
  case "$env:$v" in
    demo:"available	True	True	False"|dev:"available	False	True	False") ok "RDS available, Multi-AZ as expected for $env, encrypted, private" ;;
    *) ko "RDS (status, Multi-AZ, encrypted, public): $v" ;;
  esac
  v=$(aws cloudwatch describe-alarms --alarm-name-prefix aulara --state-value ALARM --query 'MetricAlarms[].AlarmName' --output text)
  [ -z "$v" ] && ok "no CloudWatch alarm in ALARM" || log "  WARN  CloudWatch alarms in ALARM: $v"
  v=$(jenkins_status)
  case "$v" in
    *FAILURE*|*ABORTED*)
      if jenkins_run "cd $JB && b=\$(ls | grep -E '^[0-9]+\$' | sort -n | tail -n 1) && grep -aq 'freeze=' \$b/log && echo frozen" 2>/dev/null | grep -q frozen; then
        log "  WARN  Jenkins $v — refused by a deploy freeze (normal after a teardown/restore); the next push deploys"
      else ko "Jenkins $v — ./scripts/aws/lab.sh jenkins"; fi ;;
    *) ok "Jenkins $v" ;;
  esac
  ( smoke ) && true || fail=1
  [ "$fail" -eq 0 ] || die "health check found problems (FAIL above)"
  log "health check passed"
}

# ------------------------------------------------------------------ main
case "$cmd" in
  up)
    case "$arg" in dev|demo) ;; *) die "usage: $0 up dev|demo" ;; esac
    if [ -z "${LAB_DETACHED:-}" ]; then detach "$@" || exit 1; exit 0; fi   # || : no ERR trap for a failed run
    trap finish EXIT
    up "$arg" ;;
  down)
    if [ -z "${LAB_DETACHED:-}" ]; then detach "$@" || exit 1; exit 0; fi   # || : no ERR trap for a failed run
    trap finish EXIT
    down ;;
  logs)
    [ -e "$LOGDIR/lab-last.log" ] || die "no up/down has run yet"
    watch_log "$LOGDIR/lab-last.log" "$(running_pid || true)" || exit 1 ;;
  status) status ;;
  jenkins)
    prereqs >/dev/null 2>&1
    [ -n "$(jenkins_id)" ] || die "no running Jenkins instance"
    jenkins_run "cd $JB 2>/dev/null || exit 0; for b in \$(ls | grep -E '^[0-9]+\$' | sort -n); do echo \"build #\$b: \$(grep -ao 'Finished: [A-Z]*' \$b/log | tail -n 1 | cut -d' ' -f2)\"; done"
    jenkins_tail "${arg:-60}" ;;
  check) check ;;
  *) sed -n '2,11p' "$SELF" | sed 's/^# \{0,1\}//'; exit 2 ;;
esac
