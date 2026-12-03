# Persistence & lifecycle scripts — Kubernetes (kind / EKS)

On EKS **the compute stack is destroyed every Learner Lab session**; PostgreSQL lives on RDS, everything
else (MongoDB, Redis, RabbitMQ) on volumes that go away with the cluster. These scripts are how state
survives that, and how the teardown is made safe. (The compose-era `scripts/backup*.sh` /
`restore-verify.sh` are unchanged and still serve the docker-compose deployment.)

| Script | What it does | Guard |
|---|---|---|
| `ssm-secrets-from-env.sh dev\|demo [file]` | **Once**: copies the application secrets of `.env.prod` (admin account/e-mail, JWT secret, DB/RabbitMQ passwords, e-mail API key) to SSM `/aulara/<env>/AULARA_*` (SecureString), generating the missing ones; never prints a value | keeps existing parameters unless `OVERWRITE=1`; `DRY_RUN=1` |
| `bootstrap-buckets.sh` | **Once, before Terraform**: creates or re-configures `aulara-tfstate-<account>` and `aulara-backups-<account>` with the AWS CLI (public access block, versioning, SSE-S3, TLS-only policy, lifecycle, tags). Terraform cannot manage S3 buckets in the lab (the SCP denies `s3:GetBucketObjectLockConfiguration`) | idempotent; a refused setting = `WARN` |
| `jenkins-reload-secrets.sh` | Re-reads `/aulara/jenkins/github-token` from SSM on the Jenkins instance (SSM Run Command) and restarts the container so JCasC applies it: after replacing the GitHub token, without recreating the instance | value never leaves SSM/instance, never printed |
| `jenkins-kubeconfig.sh` | **Run by the Jenkinsfile**: waits for the cluster and for a valid `/aulara/jenkins/kube-token`, writes `~/.kube/config` (context `jenkins@<cluster>`). Jenkins runs as LabRole, which is the nodes' EC2_LINUX access entry, hence a ServiceAccount token instead of `aws eks update-kubeconfig` | token never printed nor on a command line |
| `install-cluster-addons.sh dev\|demo` | Creates the Jenkins ServiceAccount `kube-system/jenkins-deployer` (cluster-admin) and stores its token in SSM `/aulara/jenkins/kube-token`; checks that every kubelet serves TLS; then Helm: AWS Load Balancer Controller (node role via IMDS, explicit region/VPC), kube-prometheus-stack with `deploy/k8s/monitoring/eks-values.yaml` + the Aulara ServiceMonitor/rules/dashboard, optional Cluster Autoscaler | — |
| `deploy-eks.sh dev\|demo` | **Called by the Jenkins Deploy stage** (initial deployment of a session, or `FULL_DEPLOY`). Reads the Terraform outputs (`terraform output`, or the S3 state objects with `TF_STATE_BUCKET`) and the secrets (environment, or SSM Parameter Store with `SECRETS_SSM_PATH=/aulara/<env>`), initialises RDS (`db-init` Job), renders the overlay (ECR images, RDS host, domain, ACM ARN), applies, waits for the rollouts, prints the ALB name for Namecheap. `HTTPS=0` = HTTP only, `HTTPS=auto` = HTTPS only if the certificate is ISSUED; `RENDER_ONLY=1` = print the manifest | `IMAGE_TAG` required; kube context must be the session cluster |
| `show-endpoint.sh` | ALB DNS name of this session + the exact Namecheap CNAME (`Host: app`), and whether public DNS already points to it | read-only |
| `cleanup.sh` | **Phase A (reversible)**: freeze deploys (namespace annotation honoured by the Jenkinsfile; optional Jenkins quiet-down), pin HPAs + stop the Cluster Autoscaler, scale frontend/gateway to 0, hold the ShedLock job locks, wait until the outbox and every queue (except the DLQ) are empty. **Phase B**: verified backup. **Phase C (destructive)**: delete Ingresses (ALB) → namespaces (EBS) → `terraform destroy` session → RDS stop / snapshot-delete → billable-resource check. Any failure in A/B aborts and **restores service** | `CLEANUP_CONFIRM=yes`; `DRY_RUN=1`; `QUIESCE_ONLY=1` (rehearsal) |
| `backup.sh` | Postgres `pg_dump -Fc` as superuser (kind) or an RDS note (+ `RDS_SNAPSHOT=1`), `mongodump`, Redis revocation state, DLQ export, `counts.txt`, `SHA256SUMS`, optional SSE-encrypted `S3_BUCKET` upload, then `verify-backup.sh`. Non-zero exit on any failure | — |
| `verify-backup.sh <dir>` | Checksums; full read of every dump; **test restore** of the Mongo archive into a scratch DB + document count; Redis file format; DLQ completeness; S3 copy identical | — |
| `restore.sh <dir\|s3://…>` | Verifies the backup first; scales the backends to 0; Postgres (kind), Mongo, **Redis revocations before the gateway returns**, DLQ republished; verifies counts; scales back up (also on failure) | `RESTORE_CONFIRM=yes` |
| `redis-state.sh backup\|restore\|count` | JWT revocation keys (`aulara:jwt:blacklist:*`, `aulara:user:deactivated:*`) with their **absolute** expiry (PEXPIRETIME → SET … NX PXAT); expired entries skipped; writes to the current primary under Sentinel; verifies key set + expiries | — |
| `rabbitmq-queue-migration.sh <overlay>` | In-place switch of a running namespace to the HA datastores: drain, export DLQ + revocations, delete the (empty) classic queues, re-create the StatefulSets, wait for 3 members + Sentinel, apps re-declare **quorum** queues, republish DLQ | `MIGRATION_CONFIRM=yes` |
| `rds-lifecycle.sh` | `status`, `start`, `stop`, `ensure-stopped` (7-day auto-start), `snapshot`, `delete-with-snapshot`, `restore` (same identifier → same endpoint), `endpoint` (writes `.aws-session/rds.env`), `multi-az on\|off`, `failover-test` | delete / failover need confirmation; Multi-AZ + failover refused when `PRESENTATION_DAY=1` |
| `verify-counts.sh` | Row counts per in-cluster store (Postgres only when it runs in the cluster) | — |
| `reseed.sh` | No backup? Port-forwards the gateway and runs `scripts/seed-demo.sh` through the real API | — |

Common env: `KUBE_CONTEXT`, `NAMESPACE` (default `aulara`), `PG_POD` (absent on EKS → SQL runs in a throwaway
`psql` pod with the app's own ConfigMap/Secret, `PGSSLMODE=require`), `MONGO_POD`, `REDIS_POD`, `RABBIT_POD`.
Run from the repo root; backups go to `backups/<UTC-stamp>/` with mode 600 (git-ignored — real data).

## Session loop (AWS phase)
```
# start of session
./scripts/aws/rds-lifecycle.sh start                 # RDS up, endpoint -> .aws-session/rds.env
terraform -chdir=terraform/session apply -var-file=../environments/<env>.tfvars   # EKS + Jenkins
./scripts/aws/install-cluster-addons.sh <env>        # ALB controller, monitoring
# Jenkins' first build deploys the app (reusing the ECR images of the current commit when they exist)
RESTORE_CONFIRM=yes ./scripts/aws/restore.sh s3://<bucket>/backups/<last-stamp>
# end of session
CLEANUP_CONFIRM=yes S3_BUCKET=<bucket> TERRAFORM_DESTROY=1 RDS_ACTION=stop AWS_VERIFY=1 ./scripts/aws/cleanup.sh
```

## Validated locally (kind)
- Backup → damage → restore: row counts matched, RLS ownership intact, login works (P7).
- Revoked token: valid again after Redis is emptied (the problem) → rejected again after `redis-state.sh
  restore`, with **identical absolute expiries**; expired entries skipped; re-restore is a no-op.
- `restore.sh` end to end: DLQ message and 3 revocations lost → both restored, counts verified, 8 services ready.
- `verify-backup.sh` rejects a tampered file (checksum), a truncated Mongo archive (test restore) and a
  truncated Postgres dump (full read).
- `cleanup.sh QUIESCE_ONLY=1`: 9 job locks held, drained, verified backup, service restored. Abort paths: an
  unconsumed message (drain timeout) and a failing S3 upload both abort with nothing deleted and service back.
- SQL helpers in RDS mode (`PG_POD=none`): outbox count and job freeze/unfreeze through a throwaway psql pod.
- `rabbitmq-queue-migration.sh` local-full → local-ha (see `docs/AWS_ARCHITECTURE.md` §21).

## Known limits
- Counts are a sanity check, not a checksum: a same-size change keeps the count equal.
- A job already running when the locks are frozen can shorten its own lock on completion (ShedLock unlock is
  by name); the drain step then still waits for the events it produced.
- `S3_BUCKET`, `AWS_VERIFY`, `TERRAFORM_DESTROY`, `RDS_ACTION` and `rds-lifecycle.sh` call AWS and are
  exercised only in the AWS phase (syntax and guards checked locally; no AWS call was made).
