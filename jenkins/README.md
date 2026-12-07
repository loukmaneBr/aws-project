# Jenkins CI/CD (P5) — the single pipeline that replaces GitHub Actions

The root `Jenkinsfile` consolidates the five old GitHub Actions workflows and adds the frontend build:

| GitHub Actions workflow | Jenkinsfile stage(s) |
|---|---|
| `ci.yml` (build + tenant-isolation + failure-mode) | **Build & test (backend, JDK 25)** — `./mvnw verify` runs the full suite incl. both tagged packs |
| *(new — not in GH Actions)* | **Build frontend (npm)** |
| `security.yml` (Trivy fs + gitleaks) | **Security scans** (parallel) |
| `release.yml` (build + scan + push images) | **Build images** + **Scan images (Trivy)** + **Push to ECR** |
| `deploy.yml` (deploy) | **Deploy to EKS** |
| `rollback.yml` (redeploy a tag) | **Rollback** |

Build parameters: `IMAGE_TAG`, `FORCE_REBUILD`, `FULL_DEPLOY`, `ROLLBACK_TAG`, `AWS_REGION`, `EKS_CLUSTER`.
Without `AULARA_ENV` (not a session controller) the pipeline stops after the image scan: no push, no deploy.

## Jenkins on AWS — the only CI/CD path (DEV and DEMO)

`terraform/session` creates a Jenkins EC2 instance in **every** session (`enable_jenkins = true` in both
environments) and destroys it with the session. It boots fully configured from `casc/aulara.yaml`
(configuration as code — no setup wizard): user `admin` (password in SSM `/aulara/jenkins/admin-password`),
GitHub credential (SSM `/aulara/jenkins/github-token`), job `aulara` polling `main` every 2 minutes. The
controller sets `AULARA_ENV`, `ECR_REGISTRY`, `STATE_BUCKET`, which turn on push and deploy:

- **tag = content hash** (`src-<hash of the image sources>`); **Resolve images** asks ECR which of the nine
  images exist for that tag and builds only the missing ones — when all exist (new session, or an infra/docs-only
  commit) build/test/scan/push are skipped;
- push to ECR is always on; **deploy** is always on: an empty cluster gets the initial deployment
  (`scripts/aws/deploy-eks.sh` with Terraform outputs from the S3 state and secrets from SSM
  `/aulara/<env>/`), a running one a one-deployment-at-a-time rolling update (`FULL_DEPLOY` re-applies all);
- the first poll of the new job starts the first build, i.e. the session deploys itself once the ALB
  controller is installed (the Deploy stage waits for the cluster and the controller).

Validated locally (throwaway controller with the same plugins and `casc/aulara.yaml`): anonymous 403, admin
login, job/trigger/credential/global variables as configured, first build started by the first poll, pipeline
runs with stub `aws`/`kubectl` for: empty ECR (all nine built), full ECR (build stages skipped, rolling
update), empty cluster (initial deployment path).

## Validate the Jenkinsfile (declarative linter)

Against the session's Jenkins, reached through the SSM port forward (`docs/LAB_RUNBOOK.md` F.3), logged in
as `admin` (add `-u admin:<password>` to both calls):
```
CRUMB=$(curl -s 'http://localhost:8080/crumbIssuer/api/xml?xpath=concat(//crumbRequestField,":",//crumb)')
curl -s -X POST -H "$CRUMB" -F "jenkinsfile=<../Jenkinsfile" http://localhost:8080/pipeline-model-converter/validate
```
