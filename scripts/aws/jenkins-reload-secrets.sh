#!/usr/bin/env bash
# Re-reads the Jenkins secrets from SSM on the running Jenkins instance, installs the repository's current
# jenkins/casc/aulara.yaml and jenkins/init.groovy.d/build-on-start.groovy, and restarts the container so that
# JCasC applies them (e.g. after replacing /aulara/jenkins/github-token). Runs through SSM Run Command: the
# secret values go from SSM to the instance directly; they never pass through this shell, never printed.
#
#   ./scripts/aws/jenkins-reload-secrets.sh
# After the restart, build-on-start.groovy builds the job `aulara` (≈ 15 s after Jenkins is up).
set -euo pipefail
export AWS_PAGER=""
TF_DIR="${TF_DIR:-terraform}"
REGION="${AWS_REGION:-us-east-1}"
JID=$(terraform -chdir="$TF_DIR/session" output -raw jenkins_instance_id)
[ -n "$JID" ] || { echo "no Jenkins instance in this session" >&2; exit 1; }
ROOT="$(dirname "$0")/../.."
CASC_B64=$(base64 -w0 "$ROOT/jenkins/casc/aulara.yaml")
INIT_B64=$(base64 -w0 "$ROOT/jenkins/init.groovy.d/build-on-start.groovy")

remote='set -eu
cd /opt/aulara-jenkins
echo '"$CASC_B64"' | base64 -d > casc/aulara.yaml
vol=$(docker volume inspect -f "{{.Mountpoint}}" jenkins_home)
mkdir -p "$vol/init.groovy.d"
echo '"$INIT_B64"' | base64 -d > "$vol/init.groovy.d/build-on-start.groovy"
chown -R 1000:1000 "$vol/init.groovy.d"
t=$(aws ssm get-parameter --region '"$REGION"' --name /aulara/jenkins/github-token --with-decryption --query Parameter.Value --output text)
printf "%s" "$t" > secrets/GITHUB_TOKEN; unset t
chown 1000:1000 secrets/GITHUB_TOKEN; chmod 600 secrets/GITHUB_TOKEN
docker restart jenkins >/dev/null
for i in $(seq 1 60); do curl -fsS -o /dev/null http://127.0.0.1:8080/login && { echo "Jenkins restarted with the current SSM secrets"; exit 0; }; sleep 5; done
echo "Jenkins did not answer within 5 min" >&2; exit 1'

params=$(jq -n --arg c "$remote" '{commands: [$c]}')
cid=$(aws ssm send-command --region "$REGION" --instance-ids "$JID" --document-name AWS-RunShellScript \
  --comment "aulara: reload Jenkins secrets" --parameters "$params" --query Command.CommandId --output text)
echo "reloading the Jenkins secrets on $JID (command $cid)"
for _ in $(seq 1 72); do
  st=$(aws ssm get-command-invocation --region "$REGION" --command-id "$cid" --instance-id "$JID" \
         --query Status --output text 2>/dev/null || echo Pending)
  case "$st" in Pending|InProgress|Delayed) sleep 5 ;; *) break ;; esac
done
aws ssm get-command-invocation --region "$REGION" --command-id "$cid" --instance-id "$JID" \
  --query '[Status,StandardOutputContent,StandardErrorContent]' --output text
