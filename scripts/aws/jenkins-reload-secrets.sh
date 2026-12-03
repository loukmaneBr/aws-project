#!/usr/bin/env bash
# Re-reads the Jenkins secrets from SSM on the running Jenkins instance and restarts the container, so that
# JCasC applies them (e.g. after replacing /aulara/jenkins/github-token). Runs through SSM Run Command: the
# values go from SSM to the instance directly; they never pass through this shell and are never printed.
#
#   ./scripts/aws/jenkins-reload-secrets.sh
# Then the job `aulara` starts at the next SCM poll (<= 2 min) or with Build Now.
set -euo pipefail
export AWS_PAGER=""
TF_DIR="${TF_DIR:-terraform}"
REGION="${AWS_REGION:-us-east-1}"
JID=$(terraform -chdir="$TF_DIR/session" output -raw jenkins_instance_id)
[ -n "$JID" ] || { echo "no Jenkins instance in this session" >&2; exit 1; }

remote='set -eu
cd /opt/aulara-jenkins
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
