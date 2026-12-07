# Guide CI/CD Jenkins

> **Public** : soutenance, maintenance du pipeline.
>
> **Périmètre** :
> - l'instance Jenkins créée à chaque session (`terraform/session/jenkins.tf`,
>   `jenkins-user-data.sh.tftpl`) ;
> - sa configuration as code (`jenkins/casc/aulara.yaml`, `jenkins/init.groovy.d/`, `jenkins/plugins.txt`) ;
> - le pipeline (`Jenkinsfile`) et les scripts qu'il appelle (`scripts/aws/jenkins-kubeconfig.sh`,
>   `deploy-eks.sh`).
>
> **Documents liés** :
> - [ARCHITECTURE_AND_INFRASTRUCTURE.md](ARCHITECTURE_AND_INFRASTRUCTURE.md)
> - [SCRIPTS_GUIDE.md](SCRIPTS_GUIDE.md)
> - [TERRAFORM_GUIDE.md](TERRAFORM_GUIDE.md)

**Légende** :
- ✅ testé dans le Learner Lab ;
- 🧪 testé localement (contrôleur Docker jetable, `aws`/`kubectl` simulés) ;
- 🟨 non testé ;
- 🔭 futur.

---

## Table des matières

1. [Vue d'ensemble et choix de Jenkins](#1-vue-densemble-et-choix-de-jenkins)
2. [Infrastructure Jenkins sur AWS](#2-infrastructure-jenkins-sur-aws)
3. [Séquence complète CI/CD](#3-séquence-complète-cicd)
4. [Configuration as Code (JCasC + Job DSL)](#4-configuration-as-code)
5. [Authentification GitHub et déclenchement des builds](#5-authentification-github-et-déclenchement-des-builds)
6. [Le Jenkinsfile, étape par étape](#6-le-jenkinsfile-étape-par-étape)
7. [Images Docker et ECR](#7-images-docker-et-ecr)
8. [Déploiement Kubernetes et identité](#8-déploiement-kubernetes-et-identité)
9. [Gestion des credentials](#9-gestion-des-credentials)
10. [Rollback](#10-rollback)
11. [Gestion des échecs](#11-gestion-des-échecs)
12. [Mode local](#12-mode-local)
13. [Problèmes réels rencontrés](#13-problèmes-réels-rencontrés)
14. [Faiblesses et incohérences connues](#14-faiblesses-et-incohérences-connues)
15. [Implémenté / testé / futur](#15-implémenté--testé--futur)
16. [Questions probables du jury](#16-questions-probables-du-jury)

---

## 1. Vue d'ensemble et choix de Jenkins

Jenkins est **le seul chemin vers ECR et EKS** en DEV comme en DEMO. Le `Jenkinsfile` racine regroupe les cinq
anciens workflows GitHub Actions (ci, security, release, deploy, rollback) et y ajoute le build du frontend.

| Ancien workflow GitHub Actions | Étape(s) du Jenkinsfile |
|---|---|
| `ci.yml` (build, tests tenant-isolation et failure-mode) | **Build & test (backend, JDK 25)** |
| — (nouveau) | **Build frontend (npm)** |
| `security.yml` (Trivy fs + gitleaks) | **Security scans** (parallèle) |
| `release.yml` (build, scan, push) | **Build images**, **Scan images (Trivy)**, **Push to ECR** |
| `deploy.yml` | **Deploy to EKS** |
| `rollback.yml` | **Rollback** |

### Pourquoi Jenkins (et pas…)

| Alternative | Avantage | Pourquoi écartée ici |
|---|---|---|
| **GitHub Actions** (hébergé) | Rien à opérer, webhooks natifs | Les runners hébergés n'atteignent pas l'endpoint privé d'EKS ni le VPC. Ils exigeraient des clés AWS longue durée (les identifiants du lab changent à chaque session ; OIDC est impossible sans création de rôle IAM). Le cahier des charges demandait aussi Jenkins. |
| GitHub Actions self-hosted runner | Pas de clés (rôle d'instance) | Équivalent à une EC2 Jenkins, sans l'UI, le JCasC et le Job DSL ; la gestion de l'enregistrement du runner à chaque session serait à refaire. |
| AWS CodePipeline / CodeBuild | Managé, IAM natif | Demande des rôles de service dédiés (création de rôle interdite) ; CodeBuild en VPC demanderait aussi un rôle. |
| GitLab CI, Argo CD (GitOps) | Argo CD : réconciliation continue, rollback par git | Composant de plus dans le cluster, à recréer à chaque session ; une dépendance à GitHub pour le pull resterait. 🔭 Piste intéressante. |

**Avantages retenus** :
- tourne **dans le VPC** : accès privé à EKS et à ECR, identité par rôle d'instance (LabRole), **aucune clé
  AWS stockée** ;
- entièrement **reconstruit à chaque session** depuis le code (JCasC) : aucune configuration manuelle,
  aucune dérive.

**Inconvénients assumés** :
- une instance à payer pendant la session (t3.medium, ~0,17 $ par session) ;
- un premier boot long (build de l'image Jenkins) ;
- pas de webhook, donc du polling ;
- une seule instance (SPOF du déploiement, pas de l'application).

---

## 2. Infrastructure Jenkins sur AWS

### 2.1 L'instance (`terraform/session/jenkins.tf`, `aws_instance.jenkins`)

| Réglage | Valeur | Justification |
|---|---|---|
| AMI | Amazon Linux 2023 la plus récente (`data.aws_ami.al2023`), `lifecycle { ignore_changes = [ami] }` | Image à jour à chaque nouvelle session, sans remplacement en cours de session (§13). |
| Type | `t3.medium` (4 Gio) + **swap de 4 Gio** | t3.small (2 Gio) ne supporte pas Maven + Testcontainers + Docker build de 9 images. |
| Sous-réseau | `app[0]` privé (AZ a) ; public seulement en mode de repli `public-nodes` | Aucune exposition. |
| Security group | `aulara-jenkins` : **aucune règle entrante**, sortie libre | — |
| Profil IAM | `LabInstanceProfile` (LabRole) | Pas de clés : ECR, S3 (lecture du state), SSM, EKS. |
| IMDS | v2 obligatoire, hop limit **2** | Le conteneur Jenkins (un saut réseau de plus) doit pouvoir obtenir les credentials de l'instance. |
| Disque | gp3 40 Go chiffré, supprimé avec l'instance | Caches Maven et npm, couches Docker. |
| `user_data` | `templatefile(...)` avec `plugins.txt`, `casc/aulara.yaml`, `build-on-start.groovy`, nom du cluster, région, environnement, registry ECR, bucket de state, dépôt et branche | Toute la configuration vient du dépôt. |
| `user_data_replace_on_change` | `true` | Un changement de JCasC ou de plugins recrée l'instance au prochain apply (pas de dérive). |
| `depends_on` | `aws_route.app_default` | Sans route NAT, le boot (dnf, apt, curl) échouerait. |

### 2.2 Le bootstrap (`terraform/session/jenkins-user-data.sh.tftpl`)

```mermaid
flowchart TB
  u1[dnf install docker git<br/>swap 4 Gio] --> u2[attendre le miroir Debian<br/>NAT tout neuf : jusqu'à ~5 min]
  u2 --> u3[écrire plugins.txt + casc/aulara.yaml]
  u3 --> u4["secrets SSM (xtrace coupé)<br/>admin-password : créé au tout premier boot<br/>github-token : lu"]
  u4 --> u5[secrets/ADMIN_PASSWORD, secrets/GITHUB_TOKEN<br/>uid 1000, mode 600]
  u5 --> u6[Dockerfile : jenkins/jenkins:lts-jdk21<br/>+ JDK 25 · Node 22 · Trivy · gitleaks · kubectl · AWS CLI · jq]
  u6 --> u7[docker build, jusqu'à 5 tentatives<br/>apt et curl avec retries]
  u7 --> u8[volume jenkins_home + init.groovy.d/build-on-start.groovy]
  u8 --> u9[docker run -p 127.0.0.1:8080:8080<br/>socket Docker monté · CASC_JENKINS_CONFIG]
```

Détails importants :
- **`127.0.0.1:8080`** : l'UI n'écoute que sur la boucle locale de l'instance. On y accède par
  `aws ssm start-session --document-name AWS-StartPortForwardingSession` (output `jenkins_ui_command`) :
  pas de port ouvert, pas de SSH, pas de bastion.
- **Socket Docker de l'hôte monté** (`/var/run/docker.sock`, `--group-add docker`) : les étapes
  `docker build/push` du pipeline utilisent le démon de l'hôte. **Faiblesse** : l'accès au socket Docker
  revient à être root sur l'instance (§14).
- **Variables d'environnement du conteneur** : `AWS_REGION`, `EKS_CLUSTER`, `AULARA_ENV`, `ECR_REGISTRY`,
  `STATE_BUCKET`, `REPO_URL`, `REPO_BRANCH`. JCasC les injecte dans la configuration et dans les variables
  globales des builds.
- **Le mot de passe admin** est généré **une seule fois** (premier boot de toute l'histoire du compte) et
  conservé dans SSM `/aulara/jenkins/admin-password` : identique d'une session à l'autre.
- **Retries réseau** (`Acquire::Retries "10"`, `.curlrc` avec `retry = 6`, 5 builds) : un NAT tout juste créé
  perd des connexions pendant quelques minutes (§13).

### 2.3 Pourquoi Jenkins dans Docker sur EC2, et non dans le cluster EKS

| Option | Pour | Contre |
|---|---|---|
| **Docker sur EC2 (retenue)** | Démarre **en parallèle** du cluster ; build Docker simple (socket de l'hôte) ; une panne du cluster n'emporte pas la CI | Une instance de plus à payer |
| Jenkins dans EKS (Helm) + agents Kubernetes | Pas d'EC2 dédiée | Dépend du cluster qu'il doit déployer (œuf et poule) ; build d'images sans démon Docker (Kaniko ou BuildKit) ; consomme la RAM des nœuds déjà serrés |

---

## 3. Séquence complète CI/CD

### 3.1 Premier build d'une session (cluster vide)

```mermaid
sequenceDiagram
  autonumber
  participant Op as lab.sh up (CloudShell)
  participant TF as terraform session
  participant J as Jenkins EC2
  participant GH as GitHub (privé)
  participant ECR
  participant SSM
  participant S3 as S3 tfstate
  participant EKS
  Op->>TF: apply (NAT, EKS, nœuds, Jenkins)
  TF->>J: user_data : build image + docker run
  J->>J: JCasC crée l'admin, le credential github, le job aulara
  J->>J: build-on-start.groovy : planifie un build (~15 s après le démarrage)
  J->>GH: checkout (x-access-token + PAT de SSM)
  J->>J: Resolve images : tag src-<sha1 de l'arborescence des sources>
  J->>ECR: describe-images pour les 9 images avec ce tag
  alt toutes présentes
    J->>J: build, tests, scans, push ignorés
  else images manquantes
    J->>J: mvnw verify + junit · npm ci && build
    par
      J->>J: trivy fs (CRITICAL corrigeables, bloquant)
    and
      J->>J: gitleaks detect --redact (bloquant)
    end
    J->>J: docker build (manquantes uniquement)
    J->>J: trivy image HIGH,CRITICAL (non bloquant)
    J->>ECR: docker push
  end
  J->>SSM: jenkins-kubeconfig.sh : attend /aulara/jenkins/kube-token valide pour CE cluster
  Op->>EKS: install-cluster-addons.sh (SA jenkins-deployer → SSM, ALB controller, Prometheus)
  J->>EKS: namespace gelé ? (aulara.io/deploy-freeze)
  J->>EKS: attend le Deployment aws-load-balancer-controller
  J->>S3: deploy-eks.sh lit les outputs foundation et database
  J->>SSM: secrets /aulara/<env>/AULARA_*
  J->>EKS: Secret rds-master · Job db-init · apply overlay · rollouts
  EKS->>ECR: pull des images (couches via le gateway endpoint S3)
  J-->>Op: (lab.sh wait_app observe 9/9 Deployments + ALB)
```

### 3.2 Build suivant (push sur `main` pendant la session)

```mermaid
sequenceDiagram
  participant Dev as Développeur
  participant GH as GitHub
  participant J as Jenkins
  participant ECR
  participant EKS
  Dev->>GH: git push main
  loop toutes les ~2 min (pollSCM H/2)
    J->>GH: nouveau commit ?
  end
  J->>J: nouveau tag src-<hash> (si les sources des images ont changé)
  J->>J: build, tests, scans, push des images manquantes
  J->>EKS: pour chaque service : kubectl set image + rollout status (240 s)
  J->>EKS: puis le frontend
  J-->>Dev: log : nom DNS de l'ALB
```

Un commit qui ne touche **que** `terraform/`, `scripts/`, `deploy/`, `jenkins/` ou la documentation garde le
**même tag** : les images sont réutilisées et le build se limite au déploiement. ⚠️ Dans ce cas, le chemin de
mise à jour fait un `set image` avec le même tag, donc **aucun changement de manifest n'est appliqué** (par
exemple une ConfigMap modifiée). Il faut alors lancer le build avec `FULL_DEPLOY=true`.

---

## 4. Configuration as Code

### 4.1 `jenkins/casc/aulara.yaml`

| Section | Contenu | Remarque |
|---|---|---|
| `jenkins.systemMessage` | « Aulara CI/CD (${AULARA_ENV}) – configured as code, recreated every lab session » | — |
| `numExecutors: 1` | Un build à la fois sur le contrôleur | Cohérent avec `disableConcurrentBuilds()` et la RAM de 4 Gio. |
| `securityRealm.local` | Utilisateur `admin` uniquement, `allowsSignup: false`, mot de passe `${ADMIN_PASSWORD}` (fichier `/run/secrets/ADMIN_PASSWORD`) | — |
| `authorizationStrategy` | `loggedInUsersCanDoAnything`, `allowAnonymousRead: false` | 🧪 Anonyme → 403. Pas de RBAC fin : un seul utilisateur. |
| `globalNodeProperties.envVars` | `AULARA_ENV`, `ECR_REGISTRY`, `STATE_BUCKET`, `JAVA_HOME=/usr/lib/jvm/temurin-25-jdk-amd64` | Les builds utilisent le JDK 25 ; le contrôleur tourne sur le JDK 21 de l'image officielle. |
| `unclassified.location.url` | `http://localhost:8080/` | Accès par port forwarding. |
| `credentials` | `usernamePassword` id `github`, username `x-access-token`, password `${GITHUB_TOKEN:-}` | Le format `x-access-token` + PAT est accepté par GitHub en HTTPS. |
| `jobs` (Job DSL) | `pipelineJob('aulara')`, `pollSCM('H/2 * * * *')`, `cpsScm` git `${REPO_URL}` branche `${REPO_BRANCH}`, `scriptPath('Jenkinsfile')`, `lightweight(true)` | `lightweight` : lit seulement le Jenkinsfile avant le checkout complet. |

**Pourquoi JCasC + Job DSL** : l'instance est **détruite à chaque session**. Toute configuration faite à la
main dans l'UI serait perdue. JCasC rend Jenkins reproductible, versionné et revu comme du code.
**Alternative** : une image Jenkins pré-construite avec la configuration, poussée dans ECR. Le boot serait
plus rapide (pas de build de 5 à 10 min), mais l'image serait à reconstruire à chaque changement. 🔭 À
envisager, surtout pour épingler les plugins.

### 4.2 `jenkins/init.groovy.d/build-on-start.groovy`

- Thread lancé au démarrage. Il attend `InitMilestone.COMPLETED` + 15 s, puis attend que le job `aulara`
  existe (Job DSL peut le créer un peu plus tard ; jusqu'à 2 min).
- Si le job n'est ni en cours ni en file d'attente, il appelle `scheduleBuild2(0)`.
- Il s'exécute en **SYSTEM** (`ACL.as2(ACL.SYSTEM2)`) : un thread d'arrière-plan est anonyme, et un anonyme
  ne voit pas le job.

**Pourquoi ce script, en plus du polling** :
1. Le **premier poll** d'un job neuf déclenche déjà un build (aucune révision précédente). Mais si le build
   précédent a échoué **avant le checkout** (par exemple un mauvais token GitHub), le polling n'a aucune
   révision de référence et ne relance jamais rien.
2. Après `jenkins-reload-secrets.sh` (nouveau token), on veut un build immédiat.
3. `queue()` de JCasC ne fonctionne pas : la file sauvegardée est rechargée **après** et l'écrase.

Un build redondant est sans danger : les images du tag sont réutilisées, et le build ne fait que redéployer.

### 4.3 Plugins (`jenkins/plugins.txt`)

`workflow-aggregator`, `pipeline-stage-view`, `git`, `junit`, `docker-workflow`, `timestamper`,
`configuration-as-code`, `job-dsl`.

**Minimalisme volontaire** : moins de plugins, c'est moins de surface d'attaque et moins de conflits.
**Faiblesse** : **aucune version n'est épinglée** (`jenkins-plugin-cli` prend la dernière compatible). Deux
sessions peuvent donc avoir des plugins différents (§14).

---

## 5. Authentification GitHub et déclenchement des builds

- **Dépôt privé** `loukmaneBr/aws-project`, branche `main` (`var.jenkins_repo_url`,
  `var.jenkins_repo_branch`).
- **Token** : un Personal Access Token en lecture seule, stocké **à la main** une fois dans SSM
  `/aulara/jenkins/github-token` (SecureString). Il est lu au boot par le user-data, écrit dans
  `/run/secrets/GITHUB_TOKEN` (mode 600), puis injecté dans le credential `github` par JCasC.
- Si le paramètre manque, le boot continue avec un avertissement, et le clone échoue de façon visible.

**Pourquoi le polling (`H/2 * * * *`) et pas un webhook** : Jenkins n'a **aucun port entrant** et pas d'IP
publique. GitHub ne peut pas l'atteindre. Le polling est **sortant uniquement** (via le NAT), ce qui préserve
l'isolation. `H` répartit la minute exacte pour éviter les pics.

| Option | Pourquoi pas |
|---|---|
| Webhook GitHub direct | Il faudrait exposer Jenkins (ALB ou IP publique) : surface d'attaque. |
| Webhook via un relais (API Gateway + Lambda → SQS → Jenkins qui lit SQS) | Plus de composants ; gain de ~1 min de latence seulement. 🔭 |
| GitHub App au lieu d'un PAT | Tokens courts, permissions par dépôt ; plus complexe à mettre en place. 🔭 |

**Latence** : un push est pris en compte en **≤ 2 min**, plus la durée du build.

---

## 6. Le Jenkinsfile, étape par étape

### 6.1 Paramètres

| Paramètre | Défaut | Rôle |
|---|---|---|
| `IMAGE_REGISTRY` | vide → `ECR_REGISTRY` du contrôleur | Préfixe de registry. |
| `IMAGE_TAG` | vide → tag de contenu `src-<hash>` | Forcer un tag. |
| `FORCE_REBUILD` | `false` | Reconstruire même si ECR a déjà le tag. |
| `FULL_DEPLOY` | `false` | Ré-appliquer tout l'overlay (`deploy-eks.sh`) même si l'application tourne. |
| `PUSH_IMAGES`, `DEPLOY` | `false` | **Mode local seulement** : toujours actifs en session EKS. |
| `ROLLBACK_TAG` | vide | Redéployer un tag connu, sans build. |
| `AWS_REGION`, `EKS_CLUSTER` | `us-east-1`, `aulara` | — |

**Options** :
- `timestamps()` ;
- `disableConcurrentBuilds()` : deux déploiements ne se chevauchent jamais ;
- `buildDiscarder(logRotator(numToKeepStr: '20'))`.

**Environnement** : `SERVICES` (8 services backend) ; `REG = IMAGE_REGISTRY ?: ECR_REGISTRY`.

**Deux modes**, choisis par la présence de `AULARA_ENV` (posée par le contrôleur de session) :
- **local** : aucune connexion AWS, push et déploiement désactivés ;
- **session EKS** : push et déploiement toujours actifs.

### 6.2 Étapes

```mermaid
flowchart LR
  R{ROLLBACK_TAG ?} -- oui --> RB[Rollback]
  R -- non --> RI[Resolve images]
  RI --> BL{BUILD_LIST vide ?}
  BL -- non --> BT[Build & test<br/>mvnw verify]
  BT --> FE[Build frontend<br/>npm ci && build]
  FE --> SC[Security scans<br/>trivy fs ‖ gitleaks]
  SC --> BI[Build images]
  BI --> SI[Scan images<br/>non bloquant]
  SI --> PU[Push to ECR]
  PU --> DE[Deploy to EKS]
  BL -- oui --> DE
  RB --> P[post : docker image prune]
  DE --> P
```

| # | Étape | Condition (`when`) | Ce qu'elle fait | Pourquoi | Si elle échoue |
|---|---|---|---|---|---|
| 1 | **Rollback** | `ROLLBACK_TAG` non vide | kubeconfig (SSM) → contrôle du gel → `set image` + `rollout status` (180 s), un service à la fois, puis le frontend | Retour arrière rapide sans rebuild | Build en échec ; le rollout bloqué laisse l'ancien ReplicaSet servir (`maxUnavailable 0`) |
| 2 | **Resolve images** | pas de rollback | Calcule `TAG` ; interroge ECR pour les 9 images ; produit `BUILD_LIST` | Ne reconstruire que ce qui manque : une nouvelle session sur le même code déploie en ~2 min au lieu de ~15 à 20 | Erreur d'accès ECR → l'image est considérée manquante → reconstruite (comportement sûr) |
| 3 | **Build & test (backend, JDK 25)** | `BUILD_LIST` non vide | `./mvnw -B --no-transfer-progress verify` ; `junit '**/target/surefire-reports/*.xml'` (toujours) | Suite complète, y compris les tests `@Tag("tenant-isolation")` et `@Tag("failure-mode")`, qui étaient des checks séparés sous GitHub Actions | **Arrêt** : aucune image construite ni déployée |
| 4 | **Build frontend (npm)** | idem | `npm ci && npm run build` dans `aulara-frontend` | `npm ci` : installation reproductible depuis le lockfile | Arrêt |
| 5 | **Security scans** (parallèle) | idem | `trivy fs --scanners vuln --severity CRITICAL --ignore-unfixed --exit-code 1` ‖ `gitleaks detect --source . --redact --no-banner` (config `.gitleaks.toml`) | Bloquer les dépendances CRITICAL **corrigeables** et les secrets commités | Arrêt (les deux branches s'exécutent ; l'une ou l'autre en échec fait échouer l'étape) |
| 6 | **Build images** | idem | Pour chaque image de `BUILD_LIST` : `docker build` (frontend : son Dockerfile multi-stage ; services : `Dockerfile` racine avec `--build-arg SERVICE`, qui copie le jar produit par `verify`) | Une seule image paramétrée pour 8 services | Arrêt |
| 7 | **Scan images (Trivy)** | idem | `trivy image --severity HIGH,CRITICAL --exit-code 0` | Visibilité sur les CVE de l'image de base | **Jamais bloquant** (faiblesse, §14) |
| 8 | **Push to ECR** | `BUILD_LIST` non vide et (session ou `PUSH_IMAGES`) | `aws ecr get-login-password \| docker login --password-stdin` ; `docker push` | Identité de l'instance : aucune clé | Arrêt ; les images déjà poussées restent (inoffensif : tag de contenu) |
| 9 | **Deploy to EKS** | pas de rollback et (session ou `DEPLOY`) | Voir §8 | — | Arrêt ; l'application précédente continue de tourner |
| post | `docker image prune -f` | toujours | Nettoie les images orphelines | Disque de 40 Go | Ignoré (`\|\| true`) |

### 6.3 Le tag de contenu (`Resolve images`)

```groovy
l=$(git ls-tree -r HEAD -- Dockerfile pom.xml .mvn mvnw aulara-common aulara-frontend ${SERVICES} 2>/dev/null)
if [ -n "$l" ]; then printf '%s' "$l" | sha1sum | cut -c1-12 | sed 's/^/src-/'; else echo "build-$BUILD_NUMBER"; fi
```

- `git ls-tree -r` liste le **hash git de chaque fichier** qui entre dans les images. Le SHA-1 de cette liste
  est une **empreinte du contenu**, indépendante du commit.
- Avantages :
  - un commit d'infrastructure ou de documentation ne reconstruit rien ;
  - une nouvelle session sur le même code réutilise les images ;
  - le tag est **reproductible** (même contenu, même tag).
- **Limite** : c'est une empreinte **globale**. Modifier un seul service change le tag des neuf images ; les
  neuf sont donc absentes d'ECR et toutes reconstruites. 🔭 Un tag par image (hash de son propre répertoire
  et de `aulara-common`) éviterait cela.
- **Dépôts ECR `MUTABLE`** : un tag pourrait être écrasé. Avec un tag de contenu, ce n'est pas grave (même
  contenu attendu), mais `IMMUTABLE` serait plus rigoureux. 🔭

---

## 7. Images Docker et ECR

**Image des services** (`Dockerfile` racine) :

```dockerfile
FROM eclipse-temurin:25-jre
ARG SERVICE
WORKDIR /app
COPY ${SERVICE}/target/*.jar app.jar
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=25.0"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
```

- Le jar est **construit sur l'agent** par `mvnw verify`, puis copié : le build Docker est rapide et réutilise
  le cache Maven.
- Sur Kubernetes, `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=65.0` (ConfigMap `aulara-values`) **remplace** la
  valeur de 25 %, pensée pour neuf JVM sur un portable, avec une limite mémoire de pod de 900 Mi.
- **Faiblesses** : pas d'instruction `USER`, donc le processus tourne en **root** ; JRE complet plutôt
  qu'une image distroless ; pas de `HEALTHCHECK` (inutile sous Kubernetes, qui a ses probes).

**ECR** (`terraform/foundation/storage.tf`) :
- 9 dépôts `aulara-<image>` ;
- `scan_on_push` (scan basique ECR, en plus de Trivy) ;
- chiffrement AES256 ;
- lifecycle :
  1. les images **non tagguées** expirent après 1 jour ;
  2. on garde les **5** images tagguées les plus récentes (`ecr_keep_tagged_images`).
- **Conséquence pour le rollback** : seuls les 5 derniers tags par dépôt sont disponibles.

**Pull par les nœuds** : l'API ECR passe par le NAT, les couches (S3) par le **gateway endpoint S3**
(gratuit, sans traitement NAT).

---

## 8. Déploiement Kubernetes et identité

### 8.1 Contexte d'identité

`LabRole` est l'access entry **`EC2_LINUX`** des nœuds. EKS n'accepte qu'une entrée par rôle, donc Jenkins,
qui tourne aussi en `LabRole`, serait vu comme un **nœud** s'il utilisait `aws eks update-kubeconfig`.
Il utilise donc :

1. `install-cluster-addons.sh` (lancé depuis CloudShell, administrateur du cluster) crée
   `kube-system/jenkins-deployer`, le lie à `cluster-admin`, et écrit le token dans SSM
   `/aulara/jenkins/kube-token`.
2. `scripts/aws/jenkins-kubeconfig.sh` (au début des étapes **Deploy** et **Rollback**) :
   - attend que le cluster soit `ACTIVE` ;
   - écrit un kubeconfig avec ce token ;
   - **boucle jusqu'à 30 min** tant que `kubectl auth can-i '*' '*'` échoue. Au début d'une session, SSM
     contient encore le token du cluster précédent, refusé par le nouveau.
3. La connexion à l'API passe par l'**endpoint privé**, autorisé par la règle `api_from_jenkins` (443 depuis
   `aulara-jenkins` vers le SG de cluster).

### 8.2 Déroulement de l'étape Deploy

```text
1. jenkins-kubeconfig.sh
2. gel ?  annotation aulara.io/deploy-freeze sur le namespace aulara → exit 1 "Deploy blocked"
3. attendre le Deployment aws-load-balancer-controller (60 × 30 s), puis rollout status (600 s)
4a. cluster vide (pas de deployment/api-gateway) OU FULL_DEPLOY=true :
      IMAGE_TAG=$TAG TF_STATE_BUCKET=$STATE_BUCKET SECRETS_SSM_PATH=/aulara/$AULARA_ENV HTTPS=auto \
        ./scripts/aws/deploy-eks.sh $AULARA_ENV
4b. sinon : pour chaque service, puis le frontend :
      kubectl set image deployment/<svc> app=$REG/aulara-<svc>:$TAG
      kubectl rollout status deployment/<svc> --timeout=240s
    puis affichage du nom DNS de l'ALB
```

**Pourquoi un Deployment à la fois** : la capacité des nœuds est calculée au plus juste
(`docs/AWS_ARCHITECTURE.md` §8). Avec `maxSurge 1`, mettre à jour un seul Deployment à la fois garantit qu'il
n'existe **jamais plus d'un pod en surplus** dans le cluster. Mettre à jour les neuf en même temps créerait
neuf pods de 512 Mi supplémentaires, qui resteraient `Pending`.

**Pourquoi l'attente de l'ALB controller** : le premier build démarre pendant que Terraform et les add-ons
s'installent encore. Sans le controller, le webhook refuse les Services et l'Ingress ne produit pas d'ALB.

**Pourquoi le gel** : `cleanup.sh` et `restore_once` posent `aulara.io/deploy-freeze`. Un build qui
déploierait pendant un drain ou une restauration casserait l'invariant « aucune requête, aucun producteur ».

**Zero downtime** : il repose sur le component `eks`, qui fournit les readiness gates de l'ALB,
`preStop sleep 20`, une grace period de 45 s et `maxSurge 1 / maxUnavailable 0`
([ARCHITECTURE_AND_INFRASTRUCTURE.md](ARCHITECTURE_AND_INFRASTRUCTURE.md) §7.1).

### 8.3 Ce que fait `deploy-eks.sh` pour Jenkins

Lecture des outputs Terraform **directement dans S3** (pas besoin de Terraform sur l'agent), puis lecture des
secrets SSM, rendu Kustomize, Job `db-init`, apply et rollouts. Détails : [SCRIPTS_GUIDE.md](SCRIPTS_GUIDE.md)
§9.

---

## 9. Gestion des credentials

| Secret | Stockage | Écrit par | Lu par | Exposition |
|---|---|---|---|---|
| Mot de passe admin Jenkins | SSM `/aulara/jenkins/admin-password` | user-data (premier boot ever) | user-data → `/run/secrets/ADMIN_PASSWORD` → JCasC | Jamais affiché ; récupéré via l'output `jenkins_admin_password_command` |
| PAT GitHub | SSM `/aulara/jenkins/github-token` | l'opérateur (une fois) | user-data / `jenkins-reload-secrets.sh` → `/run/secrets/GITHUB_TOKEN` → credential `github` | Masqué dans les logs par le plugin credentials |
| Token Kubernetes | SSM `/aulara/jenkins/kube-token` | `install-cluster-addons.sh` (chaque cluster) | `jenkins-kubeconfig.sh` | Fichier `~/.kube/config` dans le conteneur (umask 077) |
| Identifiants AWS | **aucun stockage** | — | IMDSv2 (rôle d'instance) | Temporaires, renouvelés automatiquement |
| Secrets applicatifs | SSM `/aulara/<env>/AULARA_*` | `ssm-secrets-from-env.sh` | `deploy-eks.sh` | `generated/secrets.env` temporaire (umask 077, supprimé par trap) |
| Mot de passe maître RDS | state Terraform `database` (S3 chiffré) | Terraform | `deploy-eks.sh` (lecture du state) | Secret Kubernetes `rds-master` |

**Principes** :
- aucune clé AWS longue durée ;
- secrets dans SSM SecureString ;
- `{ set +x; }` dans le user-data ;
- jamais de valeur en argument de commande visible.

**Limites** :
- le PAT est un secret longue durée ;
- le token Kubernetes ne périme pas avant la destruction du cluster ;
- un build Jenkins (donc tout code du dépôt exécuté par le pipeline) peut lire tous ces secrets, car le
  pipeline s'exécute sur le contrôleur, avec son identité et ses fichiers.

---

## 10. Rollback

| Mécanisme | Comment | Délai | Limite |
|---|---|---|---|
| **`ROLLBACK_TAG`** (Jenkins) | Build paramétré avec un tag existant dans ECR → `set image` service par service | ~1 à 3 min | Seulement les **5 derniers tags** gardés par ECR ; ne restaure **pas** les manifests ni la configuration ; ne revient pas sur une migration de base de données |
| `kubectl rollout undo deployment/<svc>` (manuel) | Revient au ReplicaSet précédent | secondes | Historique de ReplicaSets du cluster courant seulement (perdu à chaque session) |
| `git revert` + push | Nouveau build complet → nouveau tag de contenu | ~15 à 20 min | Le plus traçable ; seul moyen de revenir sur des manifests (avec `FULL_DEPLOY`) |
| Rollout bloqué | `maxUnavailable 0` : l'ancienne version continue de servir tant que la nouvelle n'est pas Ready ; `rollout status` expire (240 s) et le build échoue | — | Le Deployment reste « en cours » avec un pod en échec : un rollback manuel ou un correctif est nécessaire |

**Point de vigilance (bases de données)** : les migrations Flyway s'exécutent au démarrage des services. Un
rollback d'image **après** une migration incompatible peut échouer, parce que l'ancienne version du code
attend l'ancien schéma. Le projet suppose des migrations rétrocompatibles (expand/contract). Ce n'est pas
vérifié automatiquement par le pipeline. 🔭

🟨 `ROLLBACK_TAG` n'a pas été exécuté sur AWS dans cette série (🧪 validé localement avec `kubectl`
simulé).

---

## 11. Gestion des échecs

| Échec | Effet | Récupération |
|---|---|---|
| Tests Maven rouges | Build FAILURE avant toute image ; rapport JUnit publié | Corriger, pousser : nouveau build dans les 2 min |
| CVE CRITICAL corrigeable (`trivy fs`) | FAILURE | Monter la version de la dépendance |
| Secret détecté (gitleaks) | FAILURE ; la valeur est masquée (`--redact`) | Retirer le secret **et le faire tourner** ; allowlist si faux positif (`.gitleaks.toml`) |
| Réseau (Maven Central, npm) | FAILURE | Relancer (pas de retry automatique dans le Jenkinsfile) |
| Push ECR | FAILURE | Relancer (idempotent) |
| Token Kubernetes absent ou périmé | `jenkins-kubeconfig.sh` attend 30 min, puis échoue | `install-cluster-addons.sh` |
| Namespace gelé | « Deploy blocked » → FAILURE (voulu) | Le prochain push redéploie ; `lab.sh check` signale ce cas comme un avertissement et non une panne |
| Rollout qui n'aboutit pas | FAILURE après 240 s | `kubectl rollout undo` ou correctif |
| Jenkins lui-même en panne | Plus de déploiement ; **l'application continue** | `jenkins-reload-secrets.sh` ; ou `terraform apply` de la session (recrée l'instance) |
| Échec pendant `lab.sh up` | `wait_app` laisse **300 s** à un correctif poussé (poll de 2 min), puis affiche les 40 dernières lignes du build et sort en erreur | Corriger, pousser, relancer `lab.sh up` |

**Observabilité du pipeline sans l'UI** : `./scripts/aws/lab.sh jenkins [N]` liste les résultats des builds et
les N dernières lignes du dernier log, via **SSM Run Command**. Pas besoin de port forwarding.

---

## 12. Mode local

- Le contrôleur local (`jenkins/Dockerfile` + `jenkins/docker-compose.yml`, sécurité désactivée) a servi à la
  validation avant AWS ; il a été retiré du dépôt. Seul le contrôleur EC2 de la session est utilisé.
- Sans `AULARA_ENV`, le Jenkinsfile build, teste, scanne et construit les images **sans AWS** ; push et
  déploiement uniquement si `PUSH_IMAGES` / `DEPLOY` sont cochés.
- 🧪 Validé localement (`jenkins/README.md`) avec un contrôleur jetable, les mêmes plugins et le même
  `casc/aulara.yaml` :
  - anonyme → 403, connexion admin ;
  - job, trigger, credential et variables conformes ;
  - premier build lancé par le premier poll ;
  - chemins ECR vide (9 images construites), ECR plein (étapes de build ignorées, rolling update) et cluster
    vide (déploiement initial), avec `aws` / `kubectl` simulés.

---

## 13. Problèmes réels rencontrés

| Problème | Cause racine | Correction | Leçon |
|---|---|---|---|
| Build de l'image Jenkins en échec au boot | Le NAT fraîchement créé perd des connexions pendant quelques minutes | Attente du miroir Debian, `Acquire::Retries`, `.curlrc`, 5 tentatives de build (le cache des couches est gardé) | Le premier contact réseau d'une infrastructure neuve est instable. |
| Jenkins **remplacé** lors d'une relance de `lab.sh up` | Nouvelle AMI AL2023 publiée pendant la session (`most_recent = true`) | `ignore_changes = [ami]` | Rendre les plans déterministes. |
| Jenkins ne pouvait pas déployer : il était vu comme un nœud | LabRole = access entry `EC2_LINUX` ; une seule entrée par rôle | Token de ServiceAccount via SSM | Contrainte IAM du lab. |
| `kubectl` de Jenkins en timeout | Le SG de cluster n'admet que lui-même | Règle `api_from_jenkins` (443) | L'endpoint privé reste soumis aux SG. |
| Déploiement pendant un `down` | Push → poll → deploy pendant le drain | Annotation de gel vérifiée par le Jenkinsfile + `jenkins_pause` (`docker stop` du conteneur via SSM ; l'annotation disparaît avec le namespace) | Les producteurs incluent la CI. |
| Pas de nouveau build après un échec avant checkout | Le polling n'a pas de révision de référence | `build-on-start.groovy` | — |
| Jenkins en avance sur le cluster | Le premier build démarre avant les add-ons | `jenkins-kubeconfig.sh` attend un token **valide pour ce cluster** ; l'étape Deploy attend l'ALB controller | Ordonnancer par conditions, pas par délais fixes. |

---

## 14. Faiblesses et incohérences connues

| # | Faiblesse | Risque | 🔭 Correction |
|---|---|---|---|
| J1 | **Scan d'images Trivy non bloquant** (`--exit-code 0`) | Des images avec CVE HIGH/CRITICAL partent en production | `--exit-code 1 --ignore-unfixed --severity CRITICAL` + `.trivyignore` justifié |
| J2 | **Plugins non épinglés** ; Trivy, gitleaks, kubectl, Node installés au boot par `curl \| sh` et « latest » | Supply chain ; builds non reproductibles d'une session à l'autre | `plugins.txt` avec versions, outils à versions fixes et sommes de contrôle, image figée dans ECR |
| J3 | **`cluster-admin`** pour Jenkins, token sans expiration courte | Jenkins compromis = cluster compromis | ClusterRole minimal, `kubectl create token --duration` |
| J4 | **Socket Docker monté** dans le conteneur Jenkins | Équivaut à root sur l'instance (qui a LabRole) | Kaniko ou BuildKit rootless, agents éphémères |
| J5 | Builds exécutés **sur le contrôleur** (`agent any`, `numExecutors: 1`) | Un build malveillant a accès aux secrets du contrôleur | Agents séparés |
| J6 | **Un seul utilisateur admin** et `loggedInUsersCanDoAnything` | Pas de séparation des rôles | Matrix auth, SSO |
| J7 | **PAT GitHub longue durée** | Fuite = accès en lecture au dépôt | GitHub App |
| J8 | **Polling** au lieu de webhook | Jusqu'à 2 min de latence ; appels réguliers à GitHub | Relais webhook → SQS |
| J9 | **Tag de contenu global** | Un changement sur un service reconstruit les 9 images | Tag par image |
| J10 | Dépôts ECR **`MUTABLE`** | Écrasement de tag possible | `IMMUTABLE` |
| J11 | `set image` avec le même tag n'applique pas les changements de manifests | ConfigMap modifiée ignorée sans `FULL_DEPLOY` | Toujours `kubectl apply` de l'overlay rendu |
| J12 | **Commentaires obsolètes** : l'en-tête du `Jenkinsfile` et `jenkins/README.md` disent que les images sont taguées « git commit (12 chars) » | Confusion ; le code utilise `src-<hash>` (paramètre `IMAGE_TAG` correctement documenté) | Mettre à jour les deux commentaires |
| J13 | Aucun retry dans le Jenkinsfile (Maven, npm, push) | Échec sur une erreur réseau transitoire | `retry(3)` sur les étapes réseau |
| J14 | Pas de tests de bout en bout après le déploiement (seul `lab.sh` fait un smoke test) | Régression fonctionnelle non détectée par la CI | Étape de smoke test post-déploiement dans le Jenkinsfile |
| J15 | gitleaks passe alors que `.env.prod` est suivi dans git (et `.env` reste dans l'historique) | Faux sentiment de sécurité : les règles détectent des formats connus et des heuristiques, pas n'importe quel mot de passe | Retirer ces fichiers du dépôt, règle gitleaks dédiée aux fichiers `.env*` |

---

## 15. Implémenté / testé / futur

| Élément | Statut |
|---|---|
| Instance Jenkins privée, JCasC, Job DSL, build au démarrage | ✅ (build #1 SUCCESS dans la session DEMO) |
| Réutilisation des images ECR (aucun rebuild sur le même contenu) | ✅ |
| Déploiement initial automatique (`deploy-eks.sh`) | ✅ |
| Rolling update service par service sur push | ✅ (chemin exécuté lors des builds suivants) / 🧪 |
| Gel des déploiements pendant `down` et la restauration | ✅ (`check` signale l'échec « frozen » comme un avertissement) |
| `ROLLBACK_TAG` | 🧪 local, 🟨 AWS |
| `jenkins-reload-secrets.sh` | 🟨 |
| Webhook, agents éphémères, image figée, scan bloquant | 🔭 |

---

## 16. Questions probables du jury

**Q1. Pourquoi Jenkins plutôt que GitHub Actions, que le projet utilisait déjà ?**
> Les runners hébergés sont hors du VPC : ils ne peuvent pas joindre l'endpoint privé d'EKS. Ils exigeraient
> aussi des clés AWS longue durée : l'OIDC demande de créer un rôle IAM, ce qui est interdit dans le lab, et
> les identifiants du lab changent à chaque session. Jenkins dans le VPC utilise le rôle d'instance (zéro
> clé) et l'endpoint privé.
>
> *Relance : « Un runner self-hosted aurait fait pareil. »* → Oui, pour l'accès. Jenkins apporte en plus le
> JCasC et le Job DSL (reconstruction complète à chaque session), une UI de builds, le Job DSL pour les
> triggers, et c'était une exigence du sujet.

**Q2. Comment Jenkins est-il configuré si l'instance est détruite à chaque session ?**
> Tout est dans le dépôt :
> - `plugins.txt` ;
> - `casc/aulara.yaml` (admin, credential, variables, job) ;
> - `build-on-start.groovy` ;
> - le Jenkinsfile.
>
> Terraform les injecte dans le user-data (`templatefile`). Au boot, l'image est construite, le conteneur
> démarre avec `CASC_JENKINS_CONFIG`, et le premier build déploie la session. `user_data_replace_on_change`
> recrée l'instance si cette configuration change.

**Q3. Comment un push déclenche-t-il un déploiement, sans webhook ?**
> `pollSCM H/2` : Jenkins interroge GitHub toutes les deux minutes, en sortie uniquement. Un webhook
> exigerait d'exposer Jenkins sur Internet. Le compromis est jusqu'à 2 min de latence en échange d'aucun port
> entrant.

**Q4. Expliquez le tag `src-<hash>`.**
> C'est le SHA-1 (12 caractères) de la liste `git ls-tree` des fichiers qui entrent dans les images. Même
> contenu, même tag, quel que soit le commit. Si ECR a déjà les 9 images, le build saute directement au
> déploiement : une nouvelle session sur le même code est déployée en ~2 min.
>
> *Relance : « Et si je modifie un seul service ? »* → Le tag change pour les neuf images, qui sont toutes
> reconstruites : limite connue (J9). Un tag par image serait l'amélioration.

**Q5. Quels contrôles de sécurité sont bloquants ?**
> Les tests (y compris l'isolation des tenants), `trivy fs` sur les CVE CRITICAL **corrigeables** des
> dépendances, et gitleaks. Le scan des images, lui, est **non bloquant** (J1) : les images de base JRE
> contiennent souvent des CVE sans correctif. Il faudrait au minimum bloquer les CRITICAL corrigeables.

**Q6. Comment Jenkins s'authentifie-t-il auprès d'AWS et de Kubernetes ?**
> - **AWS** : rôle d'instance (`LabInstanceProfile`) via IMDSv2, avec un hop limit de 2 pour le conteneur.
>   Aucune clé.
> - **Kubernetes** : le token du ServiceAccount `jenkins-deployer`, depuis SSM, car LabRole est déjà
>   l'identité « nœud » dans EKS. `jenkins-kubeconfig.sh` valide le token par `auth can-i` pour écarter un
>   token d'un cluster précédent.

**Q7. Pourquoi mettre à jour les déploiements un par un ?**
> Contrainte de capacité : avec `maxSurge 1`, un seul pod de surplus à la fois dans le cluster. Neuf mises à
> jour simultanées demanderaient ~4,5 Gio de requests supplémentaires, et les pods resteraient `Pending`.

**Q8. Comment revenez-vous en arrière ?**
> `ROLLBACK_TAG=<tag>` redéploie une version précédente encore présente dans ECR (5 tags gardés), sans
> rebuild. Sinon, `kubectl rollout undo`, ou `git revert` + push pour un retour traçable.
>
> *Relance : « Et les migrations de base ? »* → Flyway s'exécute au démarrage. Un rollback après une migration
> non rétrocompatible peut casser l'ancienne version ; on s'appuie sur des migrations expand/contract, ce qui
> n'est pas vérifié automatiquement.

**Q9 (piège). Votre build Jenkins a accès au socket Docker de l'hôte. Quelles conséquences ?**
> Tout code exécuté par un build (un test, un plugin Maven compromis) peut lancer un conteneur privilégié et
> devenir root sur l'instance, donc obtenir LabRole et tous les secrets SSM. C'est la faiblesse J4. Les
> mitigations : ne builder que la branche `main` d'un dépôt privé (pas de PR externes), et des agents
> éphémères avec Kaniko ou BuildKit rootless comme correction.

**Q10 (piège). Le Jenkinsfile dit que le tag est le commit git. Qui a raison ?**
> Le code : `Resolve images` calcule `src-<hash>` (tag de contenu), et la description du paramètre
> `IMAGE_TAG` le dit correctement. L'en-tête du Jenkinsfile et `jenkins/README.md` sont restés à l'ancienne
> logique : incohérence documentée (J12), à corriger.

**Q11. Que se passe-t-il si un push arrive pendant `lab.sh down` ?**
> `lab.sh` arrête d'abord le conteneur Jenkins (`jenkins_pause` : `docker stop` via SSM Run Command), car le
> gel est une annotation du namespace, et ce namespace est supprimé pendant le teardown. Sans cet arrêt, un
> build après la suppression redéploierait dans un cluster mourant et créerait un ALB orphelin. En plus,
> `cleanup.sh` pose l'annotation `aulara.io/deploy-freeze`, que le Jenkinsfile vérifie avant tout déploiement
> ou rollback (« Deploy blocked »). Si le teardown abandonne, `jenkins_resume` redémarre le conteneur.
