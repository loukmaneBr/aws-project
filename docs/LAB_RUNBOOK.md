# Lab runbook — running Aulara on EKS yourself, step by step

Follow this document from top to bottom the first time. It tells you, for every step: **what to do**, **what
it does**, **what you should see**, **how long it takes**, and **what to do if it fails**.

- **Part A** — before the lab (on your PC, once)
- **Part B** — start the lab and open CloudShell (every session)
- **Part C** — tools and code in CloudShell (first session; re-check every session)
- **Part D** — one-time AWS setup (first session only)
- **Part E** — every session: start the platform (Jenkins deploys for you)
- **Part F** — during the session: changing code, re-deploying, looking at Jenkins
- **Part G** — end of session: safe teardown (never skip)
- **Part H** — troubleshooting
- **Appendix** — checklists

## Quick start — one command each (every session after the first)

Once Parts A, C.1 and D are done (first session), a whole session is three commands in CloudShell:

```bash
cd ~/aws-project && git pull
./scripts/aws/lab.sh up dev          # or: up demo   (≈ 25–40 min, unattended; demo measured: 24 min)
# … work, present …
./scripts/aws/lab.sh down            # ≥ 30 min before the lab timer ends (≈ 20–25 min; measured: 20 min)
```
Then **End Lab**. Other commands:

| Command | What it does |
|---|---|
| `./scripts/aws/lab.sh up dev` / `up demo` | RDS start ‖ session infrastructure (Terraform), database layer (Multi-AZ on for demo, off for dev), cluster add-ons, waits for Jenkins to deploy the 9 services, restores the latest S3 backup **once per cluster**, smoke test, prints the Namecheap CNAME to set (E.6). |
| `./scripts/aws/lab.sh down` | Freeze, drain, **verified backup to S3**, delete the ALB/volumes, destroy the session layer, stop RDS, then checks that nothing billable by the hour remains. Aborts and puts the app back if the backup cannot be verified. |
| `./scripts/aws/lab.sh status` | What runs now: cluster, nodes, application, ALB, last Jenkins build, RDS. |
| `./scripts/aws/lab.sh check` | Read-only health audit (nodes, pods, restarts, ERROR logs, Redis Sentinel on demo, DLQ, Prometheus targets and alerts, RDS settings, CloudWatch alarms, Jenkins, smoke test). Exit 1 on a problem. |
| `./scripts/aws/lab.sh logs` | Watch the running (or last) `up`/`down`. |
| `./scripts/aws/lab.sh jenkins [N]` | Result of every Jenkins build and the last N lines (default 60) of the latest one — no tunnel or UI needed. |

**Good to know**
- `up` and `down` run **detached**: Ctrl-C or closing the browser tab does not stop them (no tmux needed);
  `logs` shows them again. The full log and each Terraform/restore log are in `~/aulara-lab-logs/`.
- **Keep CloudShell awake.** After ~20 min without a key press, CloudShell closes the session and stops
  *everything* running in it — screen output and mouse clicks do not count as activity (tested). While
  `up`/`down` runs, press **Enter** in the terminal every ~10 min — the watcher prints a reminder. If it closed
  anyway: **Reconnect**, then run the same command again.
- Both are **idempotent**: after any failure — or after CloudShell closed the session — reconnect and run the
  **same command again**: it resumes; nothing existing is re-created, the backup is not restored twice, and a
  Terraform state lock left by the closed session is removed automatically. `up` on an environment that is
  already up changes nothing (both Terraform layers "up to date", add-ons left as they are) and ends with the
  smoke test in ≈ 2 min — a safe way to re-check it.
- `up` refuses to start `demo` while `dev` runs (they share the session state): `down` first. It also refuses
  a Terraform plan that would delete or replace the EKS cluster, its nodes or anything in the database layer.
- Jenkins stays the only CI/CD: `up` never deploys the application itself, it waits for Jenkins' build (and
  shows its log if it fails). Images are tagged by a hash of their sources (`src-…`), so a commit that only
  changes infrastructure or docs re-uses the images already in ECR (deploy in ≈ 5 min, no rebuild).
- Grafana/Prometheus have no public address (by design). From **your PC**, with the lab credentials in
  `%USERPROFILE%\.aws\credentials` (F.3 step 2) and kubectl installed:
  `aws eks update-kubeconfig --name aulara --region us-east-1`, then
  `kubectl -n monitoring port-forward svc/kube-prometheus-stack-grafana 3000:80` → **http://localhost:3000**
  (user `admin`, password: `kubectl -n monitoring get secret kube-prometheus-stack-grafana -o jsonpath='{.data.admin-password}'`,
  base64-decoded). Prometheus: `port-forward svc/kube-prometheus-stack-prometheus 9090:9090`. Without any
  tunnel: AWS console → CloudWatch → **Container Insights** (cluster `aulara`).

Parts E and G below are what `lab.sh` does, step by step — use them to understand it or to run a step by hand.

> Where commands run: everything in Parts C–G runs in **AWS CloudShell** (a Linux terminal in the browser),
> not in PowerShell on your PC — except the optional Jenkins UI access in Part F.3.

> Time: first session ≈ 1 h 15 min before the app is online (one-time setup + first full build).
> Following sessions ≈ 35–40 min.

---

## Part A — Before the lab (on your PC, once)

### A.1 Confirm your domain
Open `terraform/environments/foundation.tfvars` and check:

```hcl
domain_name   = "aulara.study" # <-- your Namecheap domain
app_subdomain = "app"          # application URL: https://app.aulara.study
```

`domain_name` must be **exactly** the domain you bought at Namecheap. If it differs, change it, commit and
push (CloudShell clones the repository from GitHub, so the change must be on GitHub).

### A.2 Create a GitHub token for Jenkins (read-only)
The repository is private, so Jenkins (and CloudShell's `git clone`) need a token.

1. GitHub → your avatar → **Settings** → **Developer settings** → **Personal access tokens** →
   **Fine-grained tokens** → **Generate new token**.
2. Name: `aulara-jenkins`. Expiration: until after your defence.
3. **Repository access** → *Only select repositories* → `aws-project`.
4. **Permissions** → *Repository permissions* → **Contents: Read-only** (Metadata: Read-only is added
   automatically). Nothing else.
5. **Generate** → copy the token (starts with `github_pat_`) into your password manager. GitHub shows it once.

It can only read this one repository; it cannot push or change anything.

### A.3 Have Namecheap open
Namecheap → **Domain List** → your domain → **Manage** → **Advanced DNS**. You will add records there in D.3
(once) and E.6 (every session).

---

## Part B — Start the lab and open CloudShell (every session)

1. AWS Academy → your course → **Modules** → **Learner Lab** → **Start Lab**.
2. Wait until the dot next to **AWS** is **green** (1–3 min).
3. Click **AWS** → the AWS console opens. Check the region (top right) is **N. Virginia (us-east-1)**.
4. Open **CloudShell**: the `>_` icon in the top bar. A terminal opens at the bottom (first time: ~1 min).

**Important about CloudShell**
- Its home directory (`~`, 1 GB) **persists between sessions**; everything else (e.g. `/tmp`) is wiped.
- It disconnects after ~20–30 min **without keyboard activity**. Long commands (`terraform apply` ≈ 20 min)
  should run inside **tmux** so a disconnection does not kill them:
  ```bash
  tmux new -A -s aulara        # start or re-attach the "aulara" tmux session
  ```
  If CloudShell reconnects, run the same command to get your terminal back. (If `tmux` is not installed:
  `sudo dnf install -y tmux`.)
- The lab timer (top of the Learner Lab page, ~4 h) is your session. When it ends, AWS **stops EC2
  instances but does NOT delete EKS, the NAT Gateway or the load balancer** — they keep costing money. That is
  why Part G exists.

---

## Part C — Tools and code in CloudShell

### C.1 Install Terraform, Helm and kubectl (first session; skip what is already there)
```bash
mkdir -p ~/bin && cd ~/bin
[ -x ~/bin/terraform ] || { curl -fsSLo tf.zip https://releases.hashicorp.com/terraform/1.17.1/terraform_1.17.1_linux_amd64.zip && unzip -o tf.zip terraform && rm tf.zip; }
[ -x ~/bin/helm ] || curl -fsSL https://raw.githubusercontent.com/helm/helm/main/scripts/get-helm-3 | HELM_INSTALL_DIR=~/bin USE_SUDO=false bash
command -v kubectl >/dev/null || { curl -fsSLo ~/bin/kubectl "https://dl.k8s.io/release/$(curl -fsSL https://dl.k8s.io/release/stable.txt)/bin/linux/amd64/kubectl" && chmod +x ~/bin/kubectl; }
```
**What it does:** downloads the three binaries into `~/bin` (persistent). Terraform is pinned to 1.17.1, the
version the code was validated with.

### C.2 Environment of the shell (EVERY session — copy this block first)
```bash
export PATH=~/bin:$PATH
export TF_PLUGIN_CACHE_DIR=/tmp/tf-plugins && mkdir -p $TF_PLUGIN_CACHE_DIR
export ACCOUNT=$(aws sts get-caller-identity --query Account --output text)
export BUCKET=aulara-tfstate-$ACCOUNT
echo "account $ACCOUNT, state bucket $BUCKET"; terraform version | head -1; helm version --short; kubectl version --client | head -1
```
**What it does:** puts the tools on the `PATH`; keeps Terraform's provider downloads (~700 MB) in `/tmp`
because the 1 GB home is too small; computes your account ID and the name of the Terraform state bucket.

**You should see:** your 12-digit account ID, `Terraform v1.17.1`, a Helm v3 version, a kubectl version.

### C.3 Get the code (first session), update it (every session)
First session:
```bash
cd ~ && git clone https://github.com/loukmaneBr/aws-project.git
```
Git asks **Username** → your GitHub username; **Password** → paste the token from A.2 (nothing is shown
while pasting — that is normal).

Every session:
```bash
cd ~/aws-project && git pull
```

---

## Part D — One-time AWS setup (first session only)

Order matters: each layer reads the outputs of the previous one.

### D.1 Bootstrap — the two S3 buckets (≈ 1 min)
```bash
cd ~/aws-project
./scripts/aws/bootstrap-buckets.sh
```
**What it does:** with the AWS CLI, creates (or, if they already exist, re-configures) `aulara-tfstate-<account>`
— it will store the state of the three Terraform layers — and `aulara-backups-<account>` — backups and incident
reports. Both: private, versioned, encrypted, HTTPS-only, with lifecycle rules.

Why not Terraform: the lab's service control policy denies `s3:GetBucketObjectLockConfiguration`, a call
Terraform's S3 bucket resource always makes (the error *"…not authorized to perform:
s3:GetBucketObjectLockConfiguration … explicit deny in a service control policy"*).

**You should see:** `ok` lines for each setting, then `state bucket: aulara-tfstate-…` (the same name as
`$BUCKET`) and `backups bucket: aulara-backups-…`. A `WARN` line means the lab refused one optional setting;
the buckets are still usable — send me the line if unsure. Safe to run again at any time.

### D.2 Foundation — network, ECR, backups, certificate, alerting (≈ 3 min)
```bash
terraform -chdir=terraform/foundation init -backend-config="bucket=$BUCKET"
terraform -chdir=terraform/foundation apply -var-file=../environments/foundation.tfvars
```
**What it does:** creates the VPC with its 6 subnets and route tables, the security groups, the 9 ECR
repositories, the backups bucket, the DynamoDB tables, the SNS topic, the remediation Lambda and the **ACM
certificate** request for `app.<your domain>`. All of this is (nearly) free and is **kept** between sessions.

**You should see:** `Plan: ~50 to add`; type `yes`; `Apply complete!` and a list of outputs.

If it fails with *AccessDenied* on one resource, copy the error (see Part H).

### D.3 Validate the certificate at Namecheap (5 min of work + 5–30 min of waiting)
```bash
terraform -chdir=terraform/foundation output -raw namecheap_instructions
```
**You should see** something like:
```
Namecheap > aulara.study > Advanced DNS > ADD NEW RECORD (type CNAME Record), once:
  Host: _3f1c9a….app   Value: _8d2e….xxxx.acm-validations.aws   TTL: Automatic   (validates app.aulara.study)
```
At Namecheap → **Advanced DNS** → **ADD NEW RECORD** → type **CNAME Record**:
- **Host**: exactly the `Host` value (e.g. `_3f1c9a….app`) — Namecheap adds the domain itself.
- **Value**: exactly the `Value`.
- **TTL**: Automatic → ✓ (save).

**Keep this record forever**: ACM uses it to renew the certificate every year.

Then wait until AWS sees it (this command blocks until the certificate is issued, up to 60 min):
```bash
terraform -chdir=terraform/foundation apply -var-file=../environments/foundation.tfvars -var wait_for_certificate_validation=true
terraform -chdir=terraform/foundation output acm_certificate_status       # expect "ISSUED"
```
You do **not** have to wait for it to continue: carry on with D.4 and D.5 in the meantime (in another tmux
window: `Ctrl-b c`; switch with `Ctrl-b n`). Until the certificate is `ISSUED`, the application is deployed in
HTTP only, automatically.

### D.4 Database — RDS PostgreSQL 17 (≈ 10–15 min)
```bash
terraform -chdir=terraform/database init -backend-config="bucket=$BUCKET"
terraform -chdir=terraform/database apply -var-file=../environments/dev.tfvars -var state_bucket=$BUCKET
```
**What it does:** creates `aulara-db` (db.t4g.small, encrypted, TLS required, reachable only from the EKS
nodes) with a random master password stored in the (encrypted) Terraform state. The application databases and
user are created later by the deployment, automatically.

**You should see:** `Plan: 4 to add` → `yes` → about 10 minutes of `Still creating...` → `Apply complete!`.

### D.5 Secrets in SSM Parameter Store (≈ 5 min)
Jenkins reads every secret from SSM Parameter Store (encrypted, free, persistent). You create them once.

```bash
# the GitHub token is typed (hidden), never stored in a file
read -rsp "GitHub token: " v; echo
aws ssm put-parameter --name /aulara/jenkins/github-token --type SecureString --value "$v" --overwrite >/dev/null && echo stored; unset v

# the application secrets: copied from the project's .env.prod (same admin account/e-mail, JWT secret,
# passwords, e-mail API key as the existing deployment); a missing one is generated. Values are never printed.
DRY_RUN=1 ./scripts/aws/ssm-secrets-from-env.sh dev     # preview: names + lengths only
./scripts/aws/ssm-secrets-from-env.sh dev
./scripts/aws/ssm-secrets-from-env.sh demo              # DEMO: same values + a generated Redis password
```
Existing parameters are kept; `OVERWRITE=1` replaces them (after you change `.env.prod`). Another file:
`./scripts/aws/ssm-secrets-from-env.sh dev path/to/file.env`. A value that looks like a placeholder
(`change-me`, `${…}`) is ignored, and the admin e-mail/password are then reported `MISSING`.

**Check** (names only, no values):
```bash
aws ssm get-parameters-by-path --path /aulara --recursive --query 'Parameters[].Name' --output table
```
You should see the 6 names. (`/aulara/jenkins/admin-password` appears later: the first Jenkins boot generates
it.)

The first session's one-time part is done. Continue with Part E (skip E.1: the database was just created and
is running).

---

## Part E — Every session: start the platform

Start every session with **B** (lab + CloudShell + tmux), **C.2** (environment) and **C.3** (`git pull`).

> Shortcut: `./scripts/aws/lab.sh up dev` (or `demo`) does E.1–E.8 in one command (see **Quick start**).

### E.1 Start the database (≈ 5–10 min; skip it in the first session)
```bash
cd ~/aws-project
./scripts/aws/rds-lifecycle.sh start
```
**What it does:** RDS was stopped at the end of the last session (storage-only billing); this starts it and
waits until it is `available`. You can run E.2 in another tmux window at the same time.

### E.2 Create the session infrastructure (≈ 20 min)
```bash
terraform -chdir=terraform/session init -backend-config="bucket=$BUCKET"
terraform -chdir=terraform/session apply -var-file=../environments/dev.tfvars -var state_bucket=$BUCKET
```
**What it does:** creates what bills by the hour — the NAT Gateway (internet access for the private
subnets), the **EKS cluster** (≈ 12–15 min), **2 worker nodes** (t3.large), the managed add-ons (network, DNS,
storage, metrics) and the **Jenkins** instance.

**You should see:** `Plan: ~25 to add` → `yes` → many `Still creating...` → `Apply complete!` and outputs
(`cluster_name`, `jenkins_instance_id`, `kubeconfig_command`, …).

**Meanwhile, Jenkins starts by itself** (≈ 10 min after its instance is created): it installs its tools,
configures itself from `jenkins/casc/aulara.yaml` and, about 2 minutes later, starts its first build. You do
not need to log in.

### E.3 Connect kubectl to the cluster (instant)
```bash
$(terraform -chdir=terraform/session output -raw kubeconfig_command)
kubectl get nodes
```
**What it does:** writes the cluster's address and authentication into `~/.kube/config`.

**You should see:** `Updated context arn:aws:eks:…:cluster/aulara`, then 2 nodes `Ready`.

### E.4 Install the cluster add-ons (≈ 5 min)
```bash
./scripts/aws/install-cluster-addons.sh dev
```
**What it does:** installs with Helm the **AWS Load Balancer Controller** (it turns the application's Ingress
into an internet-facing load balancer, the ALB) and **Prometheus + Grafana** (monitoring).

**You should see:** Helm `STATUS: deployed` lines, no `FATAL`. Check:
```bash
kubectl -n kube-system get deployment aws-load-balancer-controller     # READY 1/1
```

### E.5 Let Jenkins deploy — and watch it (first session ≈ 25–35 min; later ≈ 5–10 min)
**Nothing to type to start it.** Jenkins' build does, in order:
1. *Resolve images*: computes the image tag `src-<hash>` from the image sources (Dockerfile, pom.xml,
   aulara-common, aulara-frontend, the 8 services) and asks ECR whether those 9 images already exist.
   - first session (ECR empty), or the application code changed: builds, tests (`mvnw verify`), scans and
     pushes all 9 — ≈ 20–25 min;
   - otherwise (same sources — including commits that only change Terraform, scripts or docs): skips all
     that — seconds.
2. *Deploy*: waits for the cluster and the Load Balancer Controller (E.4), then, since the cluster is empty:
   creates the database user and the 6 databases on RDS, applies all the Kubernetes objects, waits until the
   9 services are ready, and prints the ALB name.

**Watch it from CloudShell:**
```bash
# images arriving in ECR (first session):
aws ecr describe-images --repository-name aulara-frontend --query 'imageDetails[].imageTags' --output text
# the application starting:
kubectl -n aulara get pods -w          # Ctrl-C to stop watching
```
**You should see** first the datastores (`mongodb-0`, `redis-0`, `rabbitmq-0`), then the 9 services going to
`1/1 Running`. A few restarts at the beginning are normal while dependencies start.

If no pod appears after ~40 min, look at the Jenkins build (Part F.3) or Part H.

### E.6 Point your domain at this session's load balancer (2 min + 1–5 min DNS)
```bash
kubectl -n aulara get ingress aulara
# or, with the Namecheap instructions and a DNS check:
./scripts/aws/show-endpoint.sh
```
**You should see** `ADDRESS` = `k8s-aulara-…us-east-1.elb.amazonaws.com` — the **ALB DNS name**. It is new
every session (the ALB is re-created), so this step is done every session.

Namecheap → **Advanced DNS**:
- first time: **ADD NEW RECORD** → **CNAME Record**, Host `app`, Value = the ALB DNS name, TTL **1 min**;
- next sessions: **edit** the existing `app` record and replace the Value.

Do **not** touch the `_…acm-validations…` record from D.3.

### E.7 Check the application
```bash
ALB=$(kubectl -n aulara get ingress aulara -o jsonpath='{.status.loadBalancer.ingress[0].hostname}')
curl -sI "http://$ALB/" | head -1                     # works immediately, without DNS
nslookup app.aulara.study                             # (your domain) must show the ALB name
```
Then in your browser: **https://app.\<your domain\>** (or `http://` if the certificate was not yet issued at
deployment time). Log in with the platform admin e-mail/password from D.5.

### E.8 Restore the previous session's data (from the second session on)
In-cluster data (MongoDB, Redis revocations, failed-message queue) is lost with the cluster; PostgreSQL is
on RDS and survives. Restore the last backup taken by `cleanup.sh`:
```bash
aws s3 ls s3://aulara-backups-$ACCOUNT/backups/          # pick the latest stamp
RESTORE_CONFIRM=yes ./scripts/aws/restore.sh s3://aulara-backups-$ACCOUNT/backups/<stamp>
```

---

## Part F — During the session

### F.1 Changing code
Commit and push to `main` (from your PC as usual). Within ~2 minutes Jenkins notices the new commit, builds
and tests it, pushes the new images and updates the running services **one at a time** (no downtime).

### F.2 When a plain image update is not enough
The automatic update only changes images. Use a **full deployment** (`FULL_DEPLOY`) when:
- you changed Kubernetes manifests or configuration (`deploy/k8s/…`);
- the certificate became `ISSUED` during the session and you want HTTPS now.
In the Jenkins UI (F.3): job **aulara** → **Build with Parameters** → tick **FULL_DEPLOY** → **Build**.

### F.3 Opening the Jenkins UI (optional)
Jenkins has **no public address** (by design). You reach it through an encrypted tunnel from **your PC**:

1. On your PC, once: install the **AWS CLI v2** and the **Session Manager plugin** for Windows (AWS
   documentation: "Install the Session Manager plugin for the AWS CLI").
2. Every session: Learner Lab → **AWS Details** → **AWS CLI: Show** → copy the three lines into
   `%USERPROFILE%\.aws\credentials` (replace the old ones; they change every session). Do this yourself; never
   paste them in a chat or a repository.
3. In CloudShell, get the instance ID and the admin password:
   ```bash
   terraform -chdir=terraform/session output -raw jenkins_instance_id; echo
   aws ssm get-parameter --name /aulara/jenkins/admin-password --with-decryption --query Parameter.Value --output text
   ```
4. In PowerShell on your PC (keep the window open while you use Jenkins):
   ```powershell
   aws ssm start-session --region us-east-1 --target <jenkins_instance_id> --document-name AWS-StartPortForwardingSession --parameters portNumber=8080,localPortNumber=8080
   ```
5. Browser → **http://localhost:8080** → user `admin`, the password from step 3.

You will see the job **aulara**, its builds, the console log of each stage, and **Build with Parameters**.

---

## Part G — End of session (never skip — a forgotten stack costs ≈ $10 per day)

Start it **at least 30 minutes before the lab timer ends**.

> Shortcut: `./scripts/aws/lab.sh down` does G.1 and G.2 in one command (see **Quick start**).

### G.1 Teardown (≈ 15–25 min)
```bash
cd ~/aws-project
export TF_VAR_state_bucket=$BUCKET
CLEANUP_CONFIRM=yes S3_BUCKET=aulara-backups-$ACCOUNT TERRAFORM_DESTROY=1 TF_SESSION_DIR=terraform/session \
  TF_VAR_FILE=../environments/dev.tfvars RDS_ACTION=stop AWS_VERIFY=1 ./scripts/aws/cleanup.sh
```
**What it does, in order:**
1. **Freezes deployments** (Jenkins refuses to deploy from now on), pins autoscaling, **stops incoming
   traffic**, **holds the scheduled jobs**, then **waits until every pending event is processed** (nothing in
   flight is lost).
2. **Backs up** MongoDB, the Redis revocations and the failed-message queue to S3 and **verifies** the backup
   (checksums + a test restore).
3. Only with a verified backup: deletes the Ingress (→ the ALB), the namespaces (→ the EBS volumes), runs
   `terraform destroy` on the **session** layer (EKS, nodes, NAT, Jenkins), **stops RDS**, and checks that no
   billable `aulara` resource remains.

If anything fails in 1 or 2, it **aborts and puts the application back** as it was — nothing is deleted. Fix
the problem (Part H) and run it again.

**You should see** at the end: `Destroy complete!`, RDS `stopped`, and the final check with nothing billable.

### G.2 Double-check (1 min)
```bash
aws eks list-clusters --query clusters                                                   # []
aws ec2 describe-nat-gateways --filter Name=state,Values=available --query 'NatGateways[].NatGatewayId'   # []
aws elbv2 describe-load-balancers --query 'LoadBalancers[].LoadBalancerName'              # [] (no k8s-aulara-…)
./scripts/aws/rds-lifecycle.sh status                                                    # stopped
```
Then **End Lab** in Learner Lab.

**Kept until next session** (≈ $0.09/day): VPC, ECR images, S3 backups, the stopped RDS, the certificate, the
SSM secrets. AWS restarts a stopped RDS automatically after 7 days: if your next session is further away, run
`./scripts/aws/rds-lifecycle.sh ensure-stopped` in a short session, or see `rds-lifecycle.sh` for
`delete-with-snapshot`.

---

## Part H — Troubleshooting

| Symptom | Likely cause | What to do |
|---|---|---|
| `terraform …` : `Error acquiring the state lock` | a previous run was interrupted (CloudShell disconnected) | make sure no other terraform runs, then `terraform -chdir=terraform/<layer> force-unlock <LOCK_ID>` (ID in the message) |
| `AccessDenied` / `not authorized to perform` in a Terraform apply | the lab's `LabRole` does not allow that action | copy the full error and send it to me; NAT refused → set `network_mode = "public-nodes"` in `dev.tfvars` |
| D.3 apply waits more than 30 min | wrong Host/Value at Namecheap | compare with `namecheap_instructions`: Host without the domain, no trailing dot; `nslookup -type=CNAME <full record name>` |
| No pod in `aulara` after 40 min | Jenkins build failed or still running | F.3 → job **aulara** → last build → *Console Output*; most common: missing `/aulara/jenkins/github-token` (add it, then **Build Now**) or a missing `/aulara/dev/…` secret (the log says which) |
| `aws ec2 get-console-output --instance-id <jenkins id> --latest --output text` ends with `failed to solve … exit code: 100` / `Unable to connect to deb.debian.org` | the Jenkins image build lost the network 5 times in a row (user data retries apt, curl and the build) | `terraform -chdir=terraform/session apply -var-file=../environments/$ENV.tfvars -var state_bucket=$BUCKET -replace='aws_instance.jenkins[0]'` (only the Jenkins EC2 instance is recreated, ≈ 8 min) |
| `kubectl logs` → `remote error: tls: internal error`; `kubectl top` → `Metrics API not available`; `kubectl get csr` shows `kubelet-serving` requests from `assumed-role/LabRole/…` (`Pending`, or `Approved` without certificate) | LabRole has a STANDARD access entry, so the nodes do not authenticate as `system:node` and EKS never signs their certificates | `terraform … session apply` (LabRole becomes the nodes' `EC2_LINUX` entry), then `./scripts/aws/install-cluster-addons.sh $ENV` (Jenkins token); the next kubelet request (≤ 15 min) is issued automatically |
| Jenkins build fails at checkout: `Invalid username or token` / `Authentication failed for https://github.com/...` | `/aulara/jenkins/github-token` is wrong, expired or revoked (Jenkins reads it at boot) | create a new fine-grained token (A.2), store it (`put /aulara/jenkins/github-token`, D.5), then `./scripts/aws/jenkins-reload-secrets.sh` (reloads it into the running Jenkins, no instance replacement) |
| Jenkins build log: `waiting for the Jenkins Kubernetes token` | `install-cluster-addons.sh` not run yet in this session; or, token present, Jenkins cannot reach the private API endpoint (kubectl hangs in the container: the EKS cluster security group lacks the 443 rule from the Jenkins SG, `aws_vpc_security_group_ingress_rule.api_from_jenkins`) | run it; for the rule, the next session `apply` creates it (in a running session add it with `aws ec2 authorize-security-group-ingress`); the build continues by itself |
| Jenkins UI not reachable | tunnel not running / old credentials | re-copy the credentials (F.3 step 2), restart the `start-session` command |
| Pods `ImagePullBackOff` | images not in ECR for that tag | wait for the build's *Push to ECR* stage; check with `aws ecr describe-images` (E.5) |
| Pods `CrashLoopBackOff` for > 5 min | a dependency or a secret | `kubectl -n aulara logs deploy/<service> --tail=50` and send me the output |
| `ADDRESS` of the Ingress stays empty | Load Balancer Controller missing or refused | `kubectl -n kube-system logs deploy/aws-load-balancer-controller --tail=50`; re-run E.4 |
| creating any Service fails `failed calling webhook "mservice.elbv2.k8s.aws" … x509: certificate signed by unknown authority` | the controller chart was upgraded with `keepTLSSecret=false` (its 3.x default): a new webhook CA, while the pods still serve the old certificate for 1-2 min | wait 2 min and re-run; `install-cluster-addons.sh` now sets `keepTLSSecret=true`, skips an upgrade that changes nothing, waits for 3 webhook successes in a row and retries the Prometheus install |
| Browser: certificate error on https | DNS still points to an old ALB, or HTTPS not enabled yet | redo E.6; if the certificate became `ISSUED` mid-session, run a `FULL_DEPLOY` build (F.2) |
| `cleanup.sh` aborts on the drain | an event cannot be processed | the app is restored automatically; look at the message, then re-run; `DRY_RUN=1` shows the plan |
| `lab.sh down` / `cleanup.sh`: `backup failed` after `mongosh … Assertion failed: shutdown_wrap_template_` | pods created while the CloudWatch add-on auto-instrumented everything (clusters from before the add-on fix) carry OpenTelemetry agents; its `NODE_OPTIONS` crashes `mongosh` | nothing was deleted (the app is restored). `./scripts/aws/lab.sh check` lists the pods; `kubectl -n aulara rollout restart statefulset mongodb rabbitmq redis`, wait for `rollout status`, run `lab.sh down` again |
| `lab.sh up` stops with `the Jenkins build failed` | compile/test/scan error, or a push made during a teardown | `./scripts/aws/lab.sh jenkins 120` shows the build log; fix, push (Jenkins builds within 2 min), run `lab.sh up` again — it resumes at the waiting step |
| `lab.sh up`/`down` printed `LAB-RESULT: FAILED` | the step named just above | fix the cause, run the same command again (it resumes); per-step logs in `~/aulara-lab-logs/` |
| after CloudShell closed an idle session during `lab.sh up`: `ResourceInUseException` / `already exists` for the EKS cluster or node group | Terraform was stopped while AWS was still creating it, so it is not in the Terraform state | `terraform -chdir=terraform/session import -var-file=../environments/<env>.tfvars -var state_bucket=$BUCKET aws_eks_cluster.main aulara` (node group: `aws_eks_node_group.main aulara:aulara-<env>`), then `lab.sh up <env>` again |
| CloudShell disconnected during a command | inactivity timeout (~20 min without a key press; clicks do not count) — CloudShell then stops every process, tmux included | reconnect; `lab.sh up/down`: run the same command again (it resumes); a manual command: re-run it (Terraform continues where it stopped; a stale lock: `force-unlock`, see the first row) |

---

## Appendix — checklists

**First session**
- [ ] A.1 domain confirmed and pushed · A.2 GitHub token created
- [ ] B lab started, CloudShell, tmux
- [ ] C.1 tools · C.2 environment · C.3 clone
- [ ] D.1 `bootstrap-buckets.sh` · D.2 foundation · D.3 Namecheap validation CNAME (+ wait apply)
- [ ] D.4 database · D.5 SSM secrets
- [ ] E.2 session apply · E.3 kubeconfig · E.4 add-ons
- [ ] E.5 Jenkins deployed (pods Running) · E.6 Namecheap `app` CNAME · E.7 app opens
- [ ] G.1 cleanup · G.2 double-check · End Lab

**Every following session — with `lab.sh`**
- [ ] B (Start Lab, CloudShell) · `cd ~/aws-project && git pull`
- [ ] `./scripts/aws/lab.sh up dev` (or `demo`) · update the `app` CNAME it prints · `./scripts/aws/lab.sh check`
- [ ] … work …
- [ ] `./scripts/aws/lab.sh down` · End Lab

**Every following session — by hand**
- [ ] B · C.2 · C.3 `git pull`
- [ ] E.1 RDS start · E.2 session apply · E.3 kubeconfig · E.4 add-ons
- [ ] E.5 wait for Jenkins · E.6 update the `app` CNAME · E.7 check · E.8 restore
- [ ] … work …
- [ ] G.1 cleanup · G.2 double-check · End Lab
