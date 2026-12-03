#!/usr/bin/env bash
# Creates (or re-configures) the two persistent S3 buckets with the AWS CLI, once, before any Terraform layer:
#
#   aulara-tfstate-<account>   remote state of the foundation, database and session layers
#   aulara-backups-<account>   backups (backup.sh / cleanup.sh) and incident reports (remediation Lambda)
#
#   ./scripts/aws/bootstrap-buckets.sh
#
# Why not Terraform: the AWS provider's aws_s3_bucket resource always reads the bucket's Object Lock
# configuration, and the AWS Academy service control policy explicitly denies
# s3:GetBucketObjectLockConfiguration — so Terraform cannot manage an S3 bucket in the Learner Lab.
#
# Idempotent: an existing bucket (e.g. created by an interrupted run) is kept and re-configured. Settings:
# public access blocked, versioning, SSE-S3 encryption, TLS-only policy, lifecycle rules, Project tags.
# Creating the bucket is mandatory; a hardening setting refused by the lab is reported as a WARNING.
set -euo pipefail

REGION="${AWS_REGION:-us-east-1}"
BACKUP_RETENTION_DAYS="${BACKUP_RETENTION_DAYS:-30}"
INCIDENT_RETENTION_DAYS="${INCIDENT_RETENTION_DAYS:-90}"
export AWS_PAGER=""

ACCOUNT=$(aws sts get-caller-identity --query Account --output text)
STATE_BUCKET="aulara-tfstate-$ACCOUNT"
BACKUPS_BUCKET="aulara-backups-$ACCOUNT"
warnings=0

log() { printf '[%s] %s\n' "$(date -u +%H:%M:%S)" "$*" >&2; }
try() {  # $1 = description, rest = aws command; a refusal is a warning, not a failure
  local what="$1"; shift
  if "$@" >/dev/null 2>/tmp/aulara-bootstrap.err; then log "  ok   $what"
  else log "  WARN $what: $(tr '\n' ' ' </tmp/aulara-bootstrap.err | cut -c1-200)"; warnings=$((warnings + 1)); fi
}

ensure_bucket() {  # $1 = bucket, $2 = layer tag, $3 = lifecycle JSON
  local b="$1"
  if aws s3api head-bucket --bucket "$b" 2>/dev/null; then
    log "$b exists — re-applying its settings"
  else
    log "creating $b"
    if [ "$REGION" = us-east-1 ]; then aws s3api create-bucket --bucket "$b" >/dev/null
    else aws s3api create-bucket --bucket "$b" --create-bucket-configuration "LocationConstraint=$REGION" >/dev/null; fi
    aws s3api wait bucket-exists --bucket "$b"
  fi
  try "public access block" aws s3api put-public-access-block --bucket "$b" --public-access-block-configuration \
    BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true
  try "versioning" aws s3api put-bucket-versioning --bucket "$b" --versioning-configuration Status=Enabled
  try "encryption (SSE-S3)" aws s3api put-bucket-encryption --bucket "$b" --server-side-encryption-configuration \
    '{"Rules":[{"ApplyServerSideEncryptionByDefault":{"SSEAlgorithm":"AES256"}}]}'
  try "TLS-only policy" aws s3api put-bucket-policy --bucket "$b" --policy \
    "{\"Version\":\"2012-10-17\",\"Statement\":[{\"Sid\":\"DenyInsecureTransport\",\"Effect\":\"Deny\",\"Principal\":\"*\",\"Action\":\"s3:*\",\"Resource\":[\"arn:aws:s3:::$b\",\"arn:aws:s3:::$b/*\"],\"Condition\":{\"Bool\":{\"aws:SecureTransport\":\"false\"}}}]}"
  try "lifecycle rules" aws s3api put-bucket-lifecycle-configuration --bucket "$b" --lifecycle-configuration "$3"
  try "tags" aws s3api put-bucket-tagging --bucket "$b" --tagging \
    "TagSet=[{Key=Project,Value=aulara},{Key=Layer,Value=$2},{Key=ManagedBy,Value=bootstrap-buckets.sh}]"
}

# State: keep the 10 most recent old versions for 30 days (roll back a bad apply); clean failed uploads.
ensure_bucket "$STATE_BUCKET" bootstrap '{"Rules":[
  {"ID":"keep-recent-state-versions","Status":"Enabled","Filter":{},
   "NoncurrentVersionExpiration":{"NoncurrentDays":30,"NewerNoncurrentVersions":10},
   "AbortIncompleteMultipartUpload":{"DaysAfterInitiation":1}}]}'

# Backups: backups/ and incidents/ expire, old versions after 7 days.
ensure_bucket "$BACKUPS_BUCKET" foundation "{\"Rules\":[
  {\"ID\":\"backups\",\"Status\":\"Enabled\",\"Filter\":{\"Prefix\":\"backups/\"},
   \"Expiration\":{\"Days\":$BACKUP_RETENTION_DAYS},\"NoncurrentVersionExpiration\":{\"NoncurrentDays\":7}},
  {\"ID\":\"incidents\",\"Status\":\"Enabled\",\"Filter\":{\"Prefix\":\"incidents/\"},
   \"Expiration\":{\"Days\":$INCIDENT_RETENTION_DAYS},\"NoncurrentVersionExpiration\":{\"NoncurrentDays\":7}},
  {\"ID\":\"multipart\",\"Status\":\"Enabled\",\"Filter\":{},
   \"AbortIncompleteMultipartUpload\":{\"DaysAfterInitiation\":1}}]}"

rm -f /tmp/aulara-bootstrap.err
echo
echo "state bucket:   $STATE_BUCKET"
echo "backups bucket: $BACKUPS_BUCKET"
[ "$warnings" -eq 0 ] || echo "($warnings setting(s) refused by the lab — the buckets are usable; send the WARN lines if unsure)"
echo "next: terraform -chdir=terraform/foundation init -backend-config=\"bucket=$STATE_BUCKET\""
