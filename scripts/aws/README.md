# Persistence & lifecycle scripts (P7) — Kubernetes (kind / EKS)

On EKS the datastores are in-cluster StatefulSets and **the compute stack is destroyed every Learner Lab
session**. These scripts are how data survives that. (The compose-era `scripts/backup*.sh` /
`restore-verify.sh` are unchanged and still serve the docker-compose deployment.)

| Script | What it does | Guard |
|---|---|---|
| `backup.sh` | `pg_dump -Fc` of every service DB **as the Postgres superuser** (the app role is under RLS FORCE and would miss rows), `mongodump` if Mongo runs, `counts.txt` snapshot; optional `S3_BUCKET` upload | — |
| `restore.sh <dir\|s3://…>` | Scales the backends to 0, `pg_restore --clean --single-transaction` per DB (ownership + RLS policies come back as dumped), `mongorestore --drop`, verifies counts against the backup, scales back up (also on failure) | `RESTORE_CONFIRM=yes` |
| `verify-counts.sh` | Exact row counts per store (k8s twin of `scripts/restore-verify.sh`) | — |
| `reseed.sh` | No backup? Port-forwards the gateway and runs `scripts/seed-demo.sh` through the real API | — |
| `cleanup.sh` | Backup → delete `aulara`/`monitoring` namespaces (LoadBalancer + PVCs) → `terraform destroy` (AWS phase) → verify nothing billable remains | `CLEANUP_CONFIRM=yes` (preview: `DRY_RUN=1`) |

Common env: `KUBE_CONTEXT`, `NAMESPACE` (default `aulara`), `PG_POD`, `PG_SUPERUSER`, `MONGO_POD`.
Run from the repo root; backups go to `backups/<UTC-stamp>/` (git-ignored — they contain real data).

## Session loop (AWS phase)
```
# start of session
terraform apply                                   # compute (separate root keeps ECR/S3/DynamoDB/state)
kubectl apply -k deploy/k8s/overlays/eks          # app + datastores (empty)
RESTORE_CONFIRM=yes ./scripts/aws/restore.sh s3://<bucket>/backups/<last-stamp>   # or ./scripts/aws/reseed.sh
# ... work ...
# end of session
CLEANUP_CONFIRM=yes S3_BUCKET=<bucket> TERRAFORM_DESTROY=1 ./scripts/aws/cleanup.sh
```

## Validated locally (kind)
Backup → damage after the backup (audit rows deleted, markers inserted) → restore: row counts matched the
backup, the original audit row was back and the markers gone, all tables still owned by `aulara_app`
with RLS FORCE + policies intact, and a login through the gateway succeeded afterwards. Guards refuse
without confirmation; `cleanup.sh` validated in `DRY_RUN` (a real teardown would destroy the test cluster).

## Known limits
- **Counts are a sanity check, not a checksum**: a same-size change (delete one row, insert another) keeps
  the count equal — spot-check content for critical tables after a restore.
- `reseed.sh` needs the full service set; on the local RAM subset only the identity/org part can succeed.
- `S3_BUCKET` / `s3://` restore and `TERRAFORM_DESTROY` are exercised in the AWS phase.
