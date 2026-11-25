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

Push/deploy are **off by default** and parameterized, so the pipeline runs fully with **no AWS**:
`PUSH_IMAGES`, `DEPLOY`, `IMAGE_REGISTRY` (ECR), `ROLLBACK_TAG`, `AWS_REGION`, `EKS_CLUSTER`.

## Run Jenkins locally

```
cd jenkins && docker compose up -d --build
# http://localhost:8080  (security disabled — LOCAL ONLY)
```

Create a Pipeline job → "Pipeline script from SCM" → this repo → `Jenkinsfile`, and Build.

### Validate the Jenkinsfile (declarative linter)
```
CRUMB=$(curl -s 'http://localhost:8080/crumbIssuer/api/xml?xpath=concat(//crumbRequestField,":",//crumb)')
curl -s -X POST -H "$CRUMB" -F "jenkinsfile=<../Jenkinsfile" http://localhost:8080/pipeline-model-converter/validate
```

### Agent tools for a real end-to-end run
The controller image includes the Docker CLI (uses the mounted host socket). A full build also needs on
the agent: **JDK 25**, **Node 22**, **Trivy**, **gitleaks** (and for cloud stages: **aws-cli**, **kubectl**).
Install these in a custom agent image or on a connected node; linting needs none of them.
