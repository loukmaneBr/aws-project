# Guide des scripts d'automatisation (`scripts/aws/`)

> **Public** : opérateur de session, soutenance.
>
> **Périmètre** : les 19 fichiers de `scripts/aws/` (≈ 2 300 lignes de Bash et Python) qui créent,
> vérifient, sauvegardent, restaurent et détruisent l'environnement Aulara dans le Learner Lab.
>
> **Documents liés** :
> - [ARCHITECTURE_AND_INFRASTRUCTURE.md](ARCHITECTURE_AND_INFRASTRUCTURE.md)
> - [JENKINS_GUIDE.md](JENKINS_GUIDE.md)
> - [TERRAFORM_GUIDE.md](TERRAFORM_GUIDE.md)
> - procédure pas à pas : [`docs/LAB_RUNBOOK.md`](../LAB_RUNBOOK.md)

**Légende** :
- ✅ testé dans le Learner Lab ;
- 🧪 testé en local (kind) seulement ;
- 🟨 non testé ;
- 🔭 amélioration future.

---

## Table des matières

1. [Vue d'ensemble et carte des dépendances](#1-vue-densemble-et-carte-des-dépendances)
2. [Principes communs à tous les scripts](#2-principes-communs-à-tous-les-scripts)
3. [`lab.sh` — le point d'entrée unique](#3-labsh--le-point-dentrée-unique)
4. [`lib.sh` — bibliothèque partagée](#4-libsh--bibliothèque-partagée)
5. [`bootstrap-buckets.sh`](#5-bootstrap-bucketssh)
6. [`ssm-secrets-from-env.sh` — gestion des secrets](#6-ssm-secrets-from-envsh--gestion-des-secrets)
7. [`rds-lifecycle.sh` — cycle de vie RDS](#7-rds-lifecyclesh--cycle-de-vie-rds)
8. [`install-cluster-addons.sh` — add-ons du cluster](#8-install-cluster-addonssh--add-ons-du-cluster)
9. [`deploy-eks.sh` et `show-endpoint.sh` — déploiement](#9-deploy-ekssh-et-show-endpointsh--déploiement)
10. [Scripts Jenkins : `jenkins-kubeconfig.sh`, `jenkins-reload-secrets.sh`](#10-scripts-jenkins)
11. [`cleanup.sh` — arrêt sûr de la session](#11-cleanupsh--arrêt-sûr-de-la-session)
12. [Sauvegarde : `backup.sh`, `verify-backup.sh`, `verify-counts.sh`, `redis-state.sh`, `rabbit_dlq.py`](#12-sauvegarde)
13. [Restauration : `restore.sh`, `reseed.sh`](#13-restauration)
14. [`rabbitmq-queue-migration.sh`](#14-rabbitmq-queue-migrationsh)
15. [Tableau récapitulatif : idempotence, confirmation, retries](#15-tableau-récapitulatif)
16. [Problèmes réels et leçons](#16-problèmes-réels-et-leçons)
17. [Faiblesses et améliorations](#17-faiblesses-et-améliorations)
18. [Questions probables du jury](#18-questions-probables-du-jury)

---

## 1. Vue d'ensemble et carte des dépendances

| Script | Rôle | Appelé par | Destructif ? |
|---|---|---|---|
| `lab.sh` | Orchestrateur : `up`, `down`, `status`, `check`, `logs`, `jenkins` | l'opérateur (CloudShell) | `down` oui |
| `lib.sh` | Constantes et fonctions partagées (sourcé) | presque tous | — |
| `bootstrap-buckets.sh` | Crée les buckets S3 de state et de sauvegarde (une fois) | l'opérateur | non |
| `ssm-secrets-from-env.sh` | `.env.prod` → SSM `/aulara/<env>/AULARA_*` | `lab.sh up` (étape 3) | non (ne remplace pas sans `OVERWRITE=1`) |
| `rds-lifecycle.sh` | start / stop / snapshot / restore / Multi-AZ / failover | `lab.sh`, `cleanup.sh`, `backup.sh` | `delete-with-snapshot` |
| `install-cluster-addons.sh` | SA Jenkins, ALB controller, Prometheus/Grafana, (CA) | `lab.sh up` (étape 6) | non |
| `deploy-eks.sh` | Rend l'overlay, initialise RDS, applique, attend les rollouts | **Jenkins** (premier déploiement ou `FULL_DEPLOY`) | non |
| `show-endpoint.sh` | Affiche le nom DNS de l'ALB et le CNAME Namecheap | `deploy-eks.sh`, `lab.sh up` | non (lecture seule) |
| `jenkins-kubeconfig.sh` | Kubeconfig Jenkins depuis le token SSM | **Jenkinsfile** | non |
| `jenkins-reload-secrets.sh` | Recharge JCasC et le token GitHub sur l'instance Jenkins | l'opérateur | redémarre Jenkins |
| `cleanup.sh` | Gel, drain, sauvegarde vérifiée, destruction | `lab.sh down` | **oui** |
| `backup.sh` | Sauvegarde des stores non persistants | `cleanup.sh` | non |
| `verify-backup.sh` | Vérification complète d'une sauvegarde | `backup.sh`, `restore.sh` | non |
| `verify-counts.sh` | Comptage des lignes et documents | `backup.sh`, `restore.sh` | non |
| `redis-state.sh` | Sauvegarde et restauration des révocations JWT | `backup.sh`, `restore.sh` | non (`SET … NX`) |
| `rabbit_dlq.py` | Export et republication de la DLQ | `backup.sh`, `restore.sh` | non |
| `restore.sh` | Restaure une sauvegarde dans le cluster | `lab.sh up` (étape 8) | **oui** (`--drop`) |
| `reseed.sh` | Jeu de données de démo via l'API | l'opérateur | non |
| `rabbitmq-queue-migration.sh` | Bascule broker unique → cluster quorum | l'opérateur | **oui** |

```mermaid
flowchart TB
  op([Opérateur CloudShell]) --> lab[lab.sh]
  lab -->|up 3| ssm[ssm-secrets-from-env.sh]
  lab -->|up 4, down 3| rds[rds-lifecycle.sh]
  lab -->|up 4-5| tf[(terraform session / database)]
  lab -->|up 6| addons[install-cluster-addons.sh]
  lab -->|up 7: attend| jenkins{{Jenkins}}
  jenkins --> jkc[jenkins-kubeconfig.sh]
  jenkins --> deploy[deploy-eks.sh]
  deploy --> show[show-endpoint.sh]
  lab -->|up 8| restore[restore.sh]
  restore --> vb[verify-backup.sh]
  restore --> rs[redis-state.sh]
  restore --> dlq[rabbit_dlq.py]
  restore --> vc[verify-counts.sh]
  lab -->|down 2| cleanup[cleanup.sh]
  cleanup --> backup[backup.sh]
  backup --> vc
  backup --> rs
  backup --> dlq
  backup --> vb
  cleanup --> tf
  cleanup --> rds
  addons -->|token| ssmstore[(SSM kube-token)]
  ssmstore --> jkc
  ssm --> ssmapp[(SSM /aulara/env)]
  ssmapp --> deploy
```

---

## 2. Principes communs à tous les scripts

| Principe | Mise en œuvre | Pourquoi |
|---|---|---|
| **Échouer vite et bruyamment** | `set -euo pipefail` partout ; `lab.sh` ajoute `set -E` et `trap '…' ERR`, qui affiche la ligne et la commande fautives | Un script d'infrastructure qui continue après une erreur peut détruire la mauvaise chose. |
| **Idempotence** | « create --dry-run=client \| apply », `helm upgrade --install`, `terraform plan` → rien si à jour, annotations de namespace (`restored-from`), états RDS transitoires attendus | CloudShell tue les processus : la réponse universelle est « relancer la même commande ». |
| **Confirmation explicite des actions destructives** | `CLEANUP_CONFIRM=yes`, `RESTORE_CONFIRM=yes`, `RDS_DELETE_CONFIRM=yes`, `FAILOVER_CONFIRM=yes`, `MIGRATION_CONFIRM=yes` ; `DRY_RUN=1` disponible | Pas de destruction par erreur de frappe. |
| **Secrets jamais affichés** | `{ set +x; }`, fichiers temporaires en `umask 077` ou `chmod 600`, `--value file://…`, credentials RabbitMQ passés par l'environnement et jamais en ligne de commande, `--redact` pour gitleaks | Les logs CloudShell et Jenkins sont lisibles. |
| **Ne jamais toucher aux ressources du lab** | Filtres `Project=aulara`, noms `aulara-*` ; aucun appel sur `MainMonitoringFunction`, `ModLabRole`… | Règle du Learner Lab. |
| **Une sortie lisible par machine** | `lab.sh` termine par `LAB-RESULT: OK` / `FAILED` ; `backup.sh` imprime en dernière ligne le dossier de sauvegarde | Enchaînements et supervision simples. |
| **Pas de `head` sous `pipefail`** | `sed -n 1p` (lit tout le flux) | SIGPIPE → code 141 (§16). |

---

## 3. `lab.sh` — le point d'entrée unique

**Fichier** : `scripts/aws/lab.sh` (472 lignes).
**Prérequis** : CloudShell du compte du lab avec `aws`, `terraform`, `kubectl`, `helm`, `jq`, `curl` et
`setsid` (installation unique : runbook C.1), la couche foundation appliquée une fois (runbook D), et un
`git pull` récent.

```text
./scripts/aws/lab.sh up dev|demo   démarre (ou reprend) l'environnement
./scripts/aws/lab.sh down          sauvegarde + vérifie, puis supprime tout ce qui est facturé à l'heure
./scripts/aws/lab.sh status        ce qui tourne (cluster, app, RDS, ALB, Jenkins)
./scripts/aws/lab.sh check         audit de santé en lecture seule (exit 1 si problème)
./scripts/aws/lab.sh logs          suit le up/down en cours (ou le dernier)
./scripts/aws/lab.sh jenkins [N]   résultats des builds + N dernières lignes, sans l'UI
```

### 3.1 Exécution détachée (`detach`, `watch_log`, `finish`)

```mermaid
sequenceDiagram
  participant T as Terminal CloudShell
  participant L as lab.sh (premier plan)
  participant D as lab.sh détaché (setsid nohup)
  participant F as ~/aulara-lab-logs/lab-up-<stamp>.log
  T->>L: ./lab.sh up demo
  L->>L: un up/down tourne déjà ? (lab.pid) -> le suivre
  L->>D: LAB_DETACHED=1 setsid nohup lab.sh up demo
  D->>F: toute la sortie
  L->>F: tail -f --pid (watch_log)
  loop toutes les 600 s
    L->>T: >>> appuyez sur Entrée (seule la frappe compte) <<<
  end
  T-->>L: Ctrl-C : arrête seulement le suivi
  D->>F: LAB-RESULT: OK | FAILED (trap finish EXIT)
```

- **`setsid`** : le processus a sa propre session, donc ni Ctrl-C ni la fermeture de l'onglet ne tuent
  Terraform ou kubectl.
- **Limite** : quand CloudShell ferme la session pour inactivité (~20 min sans frappe), **tous** les
  processus sont tués, y compris détachés. D'où le rappel toutes les 10 minutes et l'idempotence.
- `lab-last.log` est un lien symbolique vers le dernier log ; `lab.sh logs` le suit à nouveau.

### 3.2 Fonctions communes

| Fonction | Rôle | Détail important |
|---|---|---|
| `prereqs` | Vérifie les outils et attend les credentials | 12 essais × 5 s de `sts get-caller-identity` (credentials pas prêts juste après une reconnexion) ; exporte `TF_VAR_state_bucket` |
| `init_layers` | `terraform init` des 3 couches | À **chaque** exécution : CloudShell vide `/tmp` (cache des plugins dans `/tmp/tf-plugins`) |
| `clear_stale_locks` | Supprime un verrou S3 `.tflock` orphelin | **Uniquement** si `Who` = `cloudshell-user@*` **et** qu'aucun `terraform` ne tourne localement ; sinon `die` avec la commande `force-unlock` à lancer |
| `running_env` | Environnement actif (`aulara-dev` / `aulara-demo`) | Lu depuis l'output `node_group` du state de session |
| `tf_apply` | plan → contrôle → apply | Voir §3.3 |
| `jenkins_run` / `jenkins_status` / `jenkins_pause` / `jenkins_resume` / `jenkins_tail` | Pilotent Jenkins **via SSM Run Command** | Pas d'UI ni de port ouvert : lecture des logs de build dans le volume Docker |
| `wait_app` | Attend 9/9 Deployments et un ALB | Timeout `APP_TIMEOUT` (3600 s) ; un build Jenkins en échec doit le rester **300 s** avant d'abandonner (le temps qu'un correctif poussé soit pris par le poll de 2 min) |
| `restore_once` | Restaure la dernière sauvegarde **vérifiée**, une fois par cluster | Annotation `aulara.io/restored-from` ; gel des déploiements pendant la restauration |
| `smoke` | Test de fumée via l'ALB avec l'en-tête `Host` | Accueil 200 **et** login invalide 401 (prouve ALB → gateway → user-service → RDS), sans dépendre du DNS |
| `final_checks` | Vérifie qu'il ne reste rien de facturable | Appels `describe` **en direct** : EKS, NAT, ELB, EC2 (nœuds et Jenkins), volumes orphelins, état RDS |

### 3.3 `tf_apply` : un garde-fou contre les destructions

```bash
tf "$layer" plan -detailed-exitcode ... -out="$plan"     # 0 = rien à faire, 2 = changements
bad=$(tf "$layer" show -json "$plan" | jq -r --arg re "$protect" \
  '.resource_changes[]? | select((.change.actions | index("delete")) and (.address | test($re))) | .address')
[ -z "$bad" ] || die "... the plan would DELETE or REPLACE: $bad — refused"
tf "$layer" apply "$plan"                                 # on applique EXACTEMENT le plan contrôlé
```

- **Session** : regex `^aws_eks_(cluster|node_group)\.`. Remplacer le cluster ou le node group en pleine
  session détruirait l'application ; c'est refusé.
- **Database** : regex `.`. **Aucune** suppression ni remplacement dans la couche RDS n'est accepté
  automatiquement.
- Appliquer le fichier de plan (et non un nouveau `apply`) garantit que ce qui est appliqué est exactement ce
  qui a été contrôlé.

### 3.4 Workflow `up` (9 étapes)

```mermaid
flowchart TB
  s1[1 terraform init x3<br/>+ verrous orphelins] --> s2[2 gardes :<br/>foundation appliquée ?<br/>autre env actif ?]
  s2 --> s3[3 secrets SSM /aulara/env<br/>ssm-secrets-from-env.sh]
  s3 --> s4a[4a rds-lifecycle.sh start]
  s3 --> s4b[4b tf_apply session<br/>NAT · EKS · nœuds · Jenkins]
  s4a --> s5[5 tf_apply database<br/>Multi-AZ selon env]
  s5 --> join((attendre 4b))
  s4b --> join
  join --> s6[6 kubeconfig +<br/>install-cluster-addons.sh]
  s6 --> s7[7 wait_app :<br/>Jenkins construit / réutilise et déploie]
  s7 --> s8[8 restore_once<br/>dernière sauvegarde .verified]
  s8 --> s9[9 smoke 200/401<br/>+ show-endpoint CNAME]
  s9 --> ok([LAB-RESULT: OK])
```

| Étape | Ce qui se passe | Durée mesurée (DEMO depuis zéro) |
|---|---|---|
| 1 | `terraform init` des 3 couches, `clear_stale_locks database session` | < 1 min |
| 2 | `die` si la foundation n'a pas d'output `ecr_registry` ; `die` si un **autre** environnement tourne (DEV et DEMO partagent le state de session) | secondes |
| 3 | `ssm-secrets-from-env.sh <env>` : crée les paramètres manquants, **garde** les existants | secondes |
| 4 | **En parallèle** : démarrage RDS (`rds-start.log`) et `tf_apply session` | apply session **13,5 min**, RDS **6 min** |
| 5 | `tf_apply database` (après le démarrage de RDS : on ne modifie pas une instance arrêtée) | < 1 min sans changement |
| 6 | `aws eks update-kubeconfig` + `install-cluster-addons.sh` (`addons.log`) | **3,5 min** |
| 7 | `wait_app` : Jenkins (démarré par la couche session) a fait son premier build ; images réutilisées si présentes dans ECR | **2 min** de déploiement |
| 8 | `restore_once` | **4 min** |
| 9 | `smoke`, `show-endpoint.sh` | < 1 min |
| | **Total** | **≈ 24 min** |

**Pourquoi le parallélisme de l'étape 4** : démarrer RDS (6 min) et créer EKS (≈ 10 min pour le control plane)
sont indépendants. Les enchaîner ajouterait 6 min à chaque session.
**Pourquoi l'étape 5 attend RDS** : modifier une instance arrêtée échoue ; la couche database doit voir une
instance `available`.
**Subtilité** : `( tf_apply database ) || dbrc=$?` puis `wait "$ses"` **avant** de mourir. On ne laisse jamais
l'apply de session tourner seul après la sortie du script, car il garderait le verrou du state.

**Relance (idempotence)** : ✅ deux relances sur un environnement actif, ~90 s chacune, sans aucun changement.
Les plans Terraform sont vides, les add-ons inchangés (§8), `restored-from` est présent et le smoke test
passe.

### 3.5 Workflow `down` (4 étapes)

```mermaid
flowchart TB
  d1[1 terraform init + verrou orphelin session] --> d2{state de session vide ?}
  d2 -- oui --> d3
  d2 -- non --> p[jenkins_pause<br/>docker stop jenkins via SSM]
  p --> app{cluster + api-gateway présents ?}
  app -- oui --> c[cleanup.sh<br/>CLEANUP_CONFIRM=yes TERRAFORM_DESTROY=1<br/>RDS_ACTION=stop AWS_VERIFY=1 S3_BUCKET=backups]
  c -- échec avant phase C --> r[jenkins_resume<br/>die : l'application tourne à nouveau]
  c -- OK --> d3
  app -- non --> nd[supprimer Ingress + namespaces<br/>terraform destroy session]
  nd --> d3[3 rds-lifecycle.sh stop]
  d3 --> d4[4 final_checks : rien de facturable ?]
  d4 --> done([LAB-RESULT: OK])
```

- **`jenkins_pause` d'abord** (`docker stop -t 30 jenkins` via SSM Run Command) : le gel des déploiements est
  une annotation **du namespace `aulara`**, que l'étape C8 supprime. Après C8, un push laisserait Jenkins
  redéployer dans le cluster mourant, et recréer un Ingress, donc un ALB orphelin facturé. Le conteneur est
  redémarré (`jenkins_resume`) si le teardown abandonne avant la phase destructive (problème réel, §16).
- **Branche « pas d'application »** (`up` interrompu avant le déploiement) : rien à sauvegarder. On supprime
  quand même les Ingress et les namespaces **avant** `terraform destroy`, sinon l'ALB et les volumes EBS créés
  par les controllers bloquent la destruction du VPC ou restent facturés.
- **Mesuré** : ✅ ~20 min (arrêt de RDS Multi-AZ ≈ 8 min), 24 ressources détruites, `final_checks` vert.

### 3.6 `status` et `check`

- `status` : lecture rapide (cluster, nœuds Ready, n/9 Deployments, ALB, Jenkins, RDS).
- `check` : audit complet en lecture seule, exit 1 au premier `FAIL`.
  - Nœuds Ready, 9/9 Deployments, tous les pods prêts, aucun pod redémarré plus de 3 fois.
  - Lignes `ERROR` dans les logs des 30 dernières minutes (avertissement).
  - DEMO : Redis Sentinel (`num-slaves=2`, `num-other-sentinels=2`).
  - Aucun pod avec des agents OpenTelemetry injectés.
  - DLQ vide (avertissement sinon).
  - Prometheus : toutes les cibles `up`, aucune alerte qui se déclenche.
  - RDS : `available`, Multi-AZ conforme à l'environnement, chiffré, non public.
  - Alarmes CloudWatch.
  - Jenkins : dernier build ; un échec dû à un gel de déploiement n'est qu'un avertissement.
  - Smoke test.
  - ✅ Exécuté en DEMO : tout OK.

---

## 4. `lib.sh` — bibliothèque partagée

Sourcé par la plupart des scripts. Il définit le **vocabulaire commun** pour ne pas dupliquer des listes qui
divergeraient.

| Élément | Valeur / rôle |
|---|---|
| `NS` | `aulara` |
| `DBS` | les 6 bases PostgreSQL |
| `OUTBOX_DBS` | `organization_db`, `payment_db`, `subscription_db` |
| `JOB_LOCKS` | noms des verrous ShedLock des jobs planifiés |
| `FREEZE_OWNER` | `aulara-maintenance-freeze` (propriétaire des verrous pendant l'arrêt) |
| `APP_DEPLOYMENTS` | les 9 Deployments applicatifs |
| `DLQ_NAME` / `DLX_NAME` | `tutoring.events.dlq` / `tutoring.events.dlx` |
| `PG_POD`, `MONGO_POD`, `REDIS_POD`, `RABBIT_POD` | `postgres-0`, `mongodb-0`, `redis-0`, `rabbitmq-0` |
| `k` / `kk` | `kubectl -n aulara …` / `kubectl …` |
| `log` / `die` | horodatage UTC sur stderr / message FATAL + exit 1 |
| `has_pod`, `has_deploy` | existence d'une ressource |
| `py` | python3 ou python |
| `pg_sql` | SQL via un **pod jetable** `postgres:17-alpine` qui monte le ConfigMap et le Secret de l'app (`sslmode=require` sur EKS) : aucun mot de passe ne passe par CloudShell |
| outbox / jobs / RabbitMQ | `jobs_freeze` / `jobs_unfreeze`, comptage des `PENDING`, profondeur des queues, `rabbit_dlq_depth` |
| `with_rabbit_api` | port-forward de l'API de management ; `RABBIT_USER` / `RABBIT_PASS` passés **par l'environnement** |
| `deploy_freeze` / `deploy_unfreeze` | annotation `aulara.io/deploy-freeze` sur le namespace |

---

## 5. `bootstrap-buckets.sh`

**But** : créer, une seule fois, `aulara-tfstate-<compte>` et `aulara-backups-<compte>`.

**Pourquoi un script CLI et pas Terraform** : la ressource `aws_s3_bucket` du provider lit toujours la
configuration Object Lock, et la SCP du Learner Lab **refuse** `s3:GetBucketObjectLockConfiguration`.
Il y a aussi un problème d'œuf et de poule : le bucket de state ne peut pas être géré par le state qu'il
contient.

**Flux** : `head-bucket` → `create-bucket` si absent → `wait bucket-exists` → puis, via `try`,
**chaque durcissement** :
- blocage de l'accès public ;
- versioning ;
- SSE-S3 ;
- politique `DenyInsecureTransport` ;
- lifecycle ;
- tags.

`try` transforme un refus du lab en **WARNING** (le bucket reste utilisable) au lieu d'un échec. La création
du bucket, elle, est obligatoire.

**Lifecycle** :
- state : 10 versions non courantes gardées 30 jours (retour arrière après un mauvais apply) ;
- sauvegardes : `backups/` expire à 30 jours, `incidents/` à 90 jours, versions non courantes à 7 jours ;
- uploads multipart abandonnés supprimés après 1 jour.

**Idempotent** : ✅ relançable sans effet de bord ; il ré-applique les réglages.

---

## 6. `ssm-secrets-from-env.sh` — gestion des secrets

**But** : copier les secrets applicatifs d'un fichier env (défaut `.env.prod`) vers SSM en SecureString
`/aulara/<env>/AULARA_*`, les noms que lit `deploy-eks.sh` (`SECRETS_SSM_PATH`).

| Source (fichier env) | Paramètre SSM | Si absent |
|---|---|---|
| `POSTGRES_APP_PASSWORD` | `AULARA_POSTGRES_PASSWORD` | généré (48 caractères) |
| `RABBITMQ_PASSWORD` | `AULARA_RABBITMQ_PASSWORD` | généré |
| `JWT_SECRET` | `AULARA_JWT_SECRET` | généré |
| `AULARA_PLATFORM_ADMIN_EMAIL` / `_PASSWORD` | idem | **obligatoire** (erreur) |
| `EMAIL_API_KEY` | `AULARA_EMAIL_API_KEY` | ignoré (optionnel) |
| `AULARA_BOOTSTRAP_ADMIN_{EMAIL,PASSWORD,NAME}` | idem | tout ou rien |
| `REDIS_PASSWORD` / `AULARA_REDIS_PASSWORD` | `AULARA_REDIS_PASSWORD` | généré (DEMO seulement) |

**Précautions** :
- le fichier n'est **jamais sourcé** : il est parsé ligne par ligne (`grep` + nettoyage des guillemets et des
  `\r`), donc aucune exécution de code ;
- les valeurs qui ressemblent à un placeholder (`change-me`, `${…}`, `<…>`) sont refusées ;
- la valeur passe par un fichier temporaire en mode 600 et `--value file://…`, jamais en argument visible
  dans `ps` ;
- le paramètre existant est **conservé** sauf `OVERWRITE=1` ; `DRY_RUN=1` est disponible ;
- seuls des comptes sont affichés (`stored / kept / skipped / failed`), avec la longueur de la valeur, jamais
  la valeur.

**Pourquoi « garder l'existant » par défaut** : le mot de passe `aulara_app` est aussi stocké **dans RDS**
(par le Job `db-init`). Le régénérer à chaque session obligerait à le resynchroniser ; le Job le fait, mais un
JWT secret régénéré invaliderait aussi toutes les sessions utilisateur.

**Faiblesse** : la source est `.env.prod`, **suivi dans git** (W1 de l'architecture). 🔭 Saisir les secrets
directement dans SSM et retirer le fichier du dépôt.

---

## 7. `rds-lifecycle.sh` — cycle de vie RDS

| Commande | Effet | Garde |
|---|---|---|
| `status` | état, classe, Multi-AZ, endpoint, date de redémarrage automatique (tag `aulara:stopped-at` + 7 jours) ; si l'instance est absente, liste les snapshots | — |
| `start` | démarre si `stopped`, attend `available`, écrit l'endpoint | gère les états `stopping`, `starting`, `modifying`… |
| `stop` / `ensure-stopped` | arrête, pose le tag `aulara:stopped-at`, attend `stopped` | attend d'abord un état stable ; `absent` n'est pas une erreur |
| `snapshot [id]` | snapshot manuel, attend `available` | — |
| `delete-with-snapshot` | démarre si besoin, retire la protection, supprime avec snapshot final `aulara-db-final-<stamp>` | `RDS_DELETE_CONFIRM=yes` |
| `restore [snap]` | recrée `aulara-db` **avec le même identifiant** depuis le dernier `aulara-db-final-*` | refuse si l'instance existe ; demande `RDS_SUBNET_GROUP`, `RDS_SG_ID` |
| `endpoint` | écrit `POSTGRES_HOST/PORT` dans `.aws-session/rds.env` | — |
| `multi-az on\|off` | conversion en ligne (20 à 40 min) | refusé si `PRESENTATION_DAY=1` |
| `failover-test` | reboot avec failover forcé, mesure la durée et l'AZ avant/après | `FAILOVER_CONFIRM=yes`, Multi-AZ obligatoire, refusé le jour de la présentation |

**Mécanismes** :
- `wait_state` : jusqu'à 120 × 20 s ;
- `DRY_RUN=1` affiche les commandes AWS au lieu de les exécuter ;
- seul `aulara-db` est touché.

**Pourquoi « même identifiant » à la restauration** : l'endpoint DNS RDS dérive de l'identifiant. En le
gardant, la configuration de l'application (`POSTGRES_HOST`) et la couche Terraform database restent valides.
Le script rappelle de lancer `terraform plan` pour vérifier l'absence de dérive.

**Pourquoi le tag `aulara:stopped-at`** : AWS ne publie pas la date de redémarrage automatique (7 jours après
l'arrêt). Le tag permet à `status` de la calculer. Il a créé un diff Terraform permanent, corrigé par
`ignore_tags` (§16).

**Statut** :
- ✅ `start`, `stop`, `status` (à chaque `up`/`down`) ;
- 🟨 `restore`, `delete-with-snapshot`, `failover-test`, `multi-az` (non exécutés dans cette série ; Multi-AZ
  a été mis en place par Terraform).

---

## 8. `install-cluster-addons.sh` — add-ons du cluster

**Quand** : `lab.sh up`, étape 6, après la couche session et **avant** le déploiement applicatif (l'Ingress a
besoin du controller).

**Pourquoi Helm ici et pas un add-on EKS géré** : l'AWS Load Balancer Controller et kube-prometheus-stack ne
sont pas (ou pas entièrement) disponibles en add-on géré. Helm est leur canal officiel.

**Étapes** :

1. **ServiceAccount Jenkins** : `kube-system/jenkins-deployer`, `ClusterRoleBinding` vers `cluster-admin` et
   Secret `kubernetes.io/service-account-token`.
   - Attente du token (30 × 2 s), décodage dans un fichier en mode 600.
   - `ssm put-parameter /aulara/jenkins/kube-token --type SecureString --overwrite`, puis suppression du
     fichier.
   - Chaque nouveau cluster écrase le token précédent.
2. **Certificats serveur des kubelets** : `kubectl get --raw /api/v1/nodes/<n>/proxy/healthz` sur chaque
   nœud (40 × 15 s). Un échec donne un avertissement (pas d'arrêt) et pointe vers `kubectl get csr`.
3. **`helm_unstick`** pour chaque release :
   - `pending-install` → uninstall ;
   - `failed` sans aucune révision déployée → uninstall ;
   - `pending-upgrade` / `pending-rollback` → rollback.
4. **AWS Load Balancer Controller** :
   - **ignoré** si la release est déjà `deployed` avec les mêmes `clusterName region vpcId replicaCount
     keepTLSSecret` (et la même version de chart si `LBC_CHART_VERSION` est fixé) ;
   - sinon, `helm upgrade --install` avec `keepTLSSecret=true`, 1 ou 2 réplicas et des requests modestes.
5. **Sonde du webhook** : `kubectl create service … --dry-run=server` (passe par le webhook, ne crée rien),
   **3 succès consécutifs** à 10 s d'intervalle, 30 essais maximum.
6. **StorageClass gp3** appliquée **avant** Prometheus.
7. **kube-prometheus-stack** : jusqu'à 3 tentatives (`helm_unstick` avant chacune, 30 s entre deux),
   `--wait --timeout 10m`.
8. `kubectl apply -k deploy/k8s/monitoring` (ServiceMonitor, PrometheusRule, dashboard).
9. **Cluster Autoscaler** seulement si `CLUSTER_AUTOSCALER=1` (🟨).

**Pourquoi tant de précautions sur le webhook** : c'est la correction du problème réel le plus subtil de la
série (§16, « x509 sur le webhook ALB à la relance » ; [ARCHITECTURE_AND_INFRASTRUCTURE.md](ARCHITECTURE_AND_INFRASTRUCTURE.md) §19, problème 2). Un seul succès précoce ne prouvait rien, car l'API server prend en compte la nouvelle
configuration du webhook avec un léger retard.

**Faiblesses** :
- versions de charts non épinglées par défaut (`LBC_CHART_VERSION`, `KPS_CHART_VERSION` vides = dernière
  version) : un nouveau chart majeur peut casser une session. 🔭 Les épingler ;
- `cluster-admin` pour Jenkins.

---

## 9. `deploy-eks.sh` et `show-endpoint.sh` — déploiement

### 9.1 `deploy-eks.sh dev|demo`

**Appelé par** : Jenkins (premier déploiement d'un cluster vide, ou `FULL_DEPLOY`), avec
`IMAGE_TAG=<tag> TF_STATE_BUCKET=… SECRETS_SSM_PATH=/aulara/<env> HTTPS=auto`.

| Entrée | Source |
|---|---|
| `ecr_registry`, `app_domain`, `acm_certificate_arn` | output de la foundation |
| `db_host`, `master_username`, `master_password` | output de la database |
| `AULARA_*` | SSM (`get-parameters-by-path --with-decryption`), exportés via `eval` après filtrage du nom par la regex `^AULARA_[A-Z0-9_]+$` et un échappement `@sh` |
| `IMAGE_TAG` | obligatoire (Jenkins ne pousse jamais `latest`) |

**Lecture des outputs sans Terraform** : avec `TF_STATE_BUCKET`, `tfout` lit le state JSON directement dans S3
(`aws s3 cp … - | jq .outputs[k].value`). Jenkins n'a ainsi pas besoin de Terraform ni de droits
d'écriture sur le state. **Conséquence** : Jenkins (LabRole) peut lire le mot de passe maître RDS dans le
state, ce qui est cohérent avec son rôle mais à noter.

**Choix de l'overlay** : `eks-<env>` ; `eks-demo-mq` si `RABBITMQ_CLUSTER=1`.

**HTTPS** :
- `HTTPS=1` : défaut ;
- `HTTPS=0` : supprime les annotations TLS et passe le listener en HTTP 80 et le CORS en `http://` ;
- `HTTPS=auto` : interroge ACM, HTTPS seulement si le certificat est `ISSUED`.

**Rendu** :
1. `generated/secrets.env` (umask 077, supprimé par `trap EXIT`) ;
2. `kubectl kustomize` ;
3. `sed` des placeholders ;
4. **échec si un `__X__` subsiste**.

`RENDER_ONLY=1` affiche le manifest final sans cluster (utile en revue).

**Application** :
1. **garde de contexte** : le contexte kubectl courant doit contenir le nom du cluster de session ;
2. namespace (apply idempotent) ;
3. Secret `rds-master` (username et mot de passe maître, mot de passe de l'application) ;
4. `delete job db-init` puis apply du Job, `wait --for=condition=complete` (300 s) ; en cas d'échec, logs du
   Job puis `die` ;
5. `kubectl apply` du manifest ;
6. `rollout status` des 9 Deployments (600 s chacun) ;
7. `show-endpoint.sh`.

**Le Job `db-init`** (idempotent) :
- crée `aulara_app` (`NOSUPERUSER NOBYPASSRLS`) s'il n'existe pas et (re)fixe son mot de passe ;
- `GRANT aulara_app TO CURRENT_USER WITH SET TRUE, INHERIT FALSE` (exigence de PostgreSQL 16+ pour
  transférer la propriété d'un schéma) ;
- crée les 6 bases manquantes ;
- `ALTER SCHEMA public OWNER TO aulara_app` ;
- `PGSSLMODE=require`.

**Pourquoi un Job et non Terraform (provider postgresql)** : RDS est dans des sous-réseaux sans accès depuis
CloudShell. Un Job dans le cluster atteint RDS par le SG des nœuds, sans ouvrir de chemin réseau
supplémentaire.

### 9.2 `show-endpoint.sh`

Attend jusqu'à 5 min le hostname de l'Ingress, puis affiche le bloc à recopier chez Namecheap (Host `app`,
Value = DNS de l'ALB, TTL 1 min). Il compare ensuite avec le CNAME actuel : `nslookup`, ou Python
`gethostbyname_ex` dans CloudShell, qui n'a ni `dig` ni `nslookup`. **Lecture seule** : rien n'est modifié
chez Namecheap (pas d'API, pas de credentials registrar).

---

## 10. Scripts Jenkins

### 10.1 `jenkins-kubeconfig.sh`

- `aws eks wait cluster-active` puis `describe-cluster` pour l'endpoint et la CA.
- Boucle (`WAIT_SECONDS` = 1800) :
  1. lit `/aulara/jenkins/kube-token` ;
  2. écrit `~/.kube/config` (umask 077, xtrace coupé) ;
  3. **valide** avec `kubectl auth can-i '*' '*' --all-namespaces`.
- **Pourquoi valider** : au début d'une session, SSM contient encore le token du cluster **précédent**.
  Jenkins démarre avant que `install-cluster-addons.sh` n'ait écrit le nouveau ; il attend donc un token
  accepté par **ce** cluster.

### 10.2 `jenkins-reload-secrets.sh`

- Envoie via **SSM Run Command** (`AWS-RunShellScript`) un script qui :
  - réécrit `casc/aulara.yaml` et `init.groovy.d/build-on-start.groovy` (transportés en base64) ;
  - relit `/aulara/jenkins/github-token` **sur l'instance** ;
  - fait `docker restart jenkins` ;
  - attend `/login` jusqu'à 5 min.
- Les secrets vont de SSM à l'instance **directement** ; ils ne transitent jamais par le shell de l'opérateur.
- Cas d'usage : token GitHub remplacé, modification de JCasC sans recréer l'instance.

---

## 11. `cleanup.sh` — arrêt sûr de la session

**Le script le plus critique** : il détruit, mais **seulement** après une sauvegarde vérifiée.

```mermaid
flowchart TB
  subgraph A["Phase A — mise au repos (réversible)"]
    a1[A1 gel des déploiements<br/>annotation aulara.io/deploy-freeze] --> a2[A2 HPA min=max=actuel<br/>cluster-autoscaler à 0]
    a2 --> a3[A3 frontend + gateway à 0<br/>plus de trafic entrant]
    a3 --> a4[A4 verrous ShedLock tenus 6 h<br/>par aulara-maintenance-freeze]
    a4 --> a5[A5 drain : outbox PENDING = 0<br/>queues vides sauf DLQ<br/>DRAIN_TIMEOUT 600 s]
  end
  subgraph B["Phase B — sauvegarde (abandon si échec)"]
    b6[B6 backup.sh + verify-backup.sh<br/>upload S3 + marqueur .verified]
  end
  subgraph C["Phase C — destruction (seulement avec une sauvegarde vérifiée)"]
    c7[C7 supprimer les Ingress<br/>attendre la disparition des ALB] --> c8[C8 supprimer namespaces aulara + monitoring<br/>attendre la libération des PV/EBS]
    c8 --> c9[C9 terraform destroy session]
    c9 --> c10[C10 RDS_ACTION stop]
    c10 --> c11[C11 vérifier : rien de facturable]
  end
  a5 --> b6 --> c7
  b6 -.->|échec en A ou B| rb[trap EXIT rollback :<br/>répliques, HPA, autoscaler,<br/>verrous, gel levés]
```

| Variable | Effet |
|---|---|
| `CLEANUP_CONFIRM=yes` | Obligatoire. |
| `DRY_RUN=1` | Affiche le plan, ne change rien. |
| `QUIESCE_ONLY=1` | Phases A et B, puis remise en service : **répétition** de l'arrêt sans rien détruire. |
| `S3_BUCKET` | Copie de la sauvegarde vers S3. |
| `TERRAFORM_DESTROY=1`, `TF_SESSION_DIR`, `TF_VAR_FILE` | Étape C9. |
| `RDS_ACTION` | `stop` \| `snapshot-delete` \| `none` (défaut `none`). |
| `AWS_VERIFY=1` | Les vérifications C7 et C11 interrogent AWS. |
| `DRAIN_TIMEOUT` | 600 s par défaut. |

**Pourquoi cet ordre** :
- **A3 avant A5** : couper l'entrée avant de vider, sinon le drain ne converge jamais.
- **A4** : les jobs planifiés produisent des événements ; tenir leurs verrous ShedLock empêche tout réplica de
  les lancer, sans modifier le code.
- **B avant C** : aucune donnée in-cluster n'est détruite sans copie vérifiée.
- **C7 avant C9** : l'ALB appartient au controller. Si on détruit d'abord le cluster, plus personne ne
  supprime l'ALB ; ses ENI empêchent alors la suppression des sous-réseaux, et il reste facturé.
- **C8 avant C9** : les PVC dynamiques créent des volumes EBS hors Terraform ; supprimer le namespace les
  libère (`reclaimPolicy: Delete`).
- **C11 en direct** : l'API de tagging renvoyait des ressources déjà supprimées (§16).

**Rollback** : `trap rollback EXIT`. Tant que la phase C n'a pas commencé, toute sortie non nulle (ou
`QUIESCE_ONLY`) restaure les réplicas mémorisés, le HPA, l'autoscaler, les verrous ShedLock et le gel.
`lab.sh down` appelle ensuite `jenkins_resume`.

**Statut** :
- ✅ deux `down` réels (sauvegardes `20261204T190211Z` et `20261204T194821Z`) ;
- 🧪 phases A et B validées aussi sur kind (`docs/AWS_ARCHITECTURE.md` §15.2).

---

## 12. Sauvegarde

### 12.1 `backup.sh`

1. `verify-counts.sh > counts.txt` (photo avant sauvegarde).
2. PostgreSQL :
   - **sur kind**, `pg_dump -Fc` par base, en superuser ;
   - **sur EKS**, aucun pod `postgres-0` : écrit `postgres-on-rds.txt` et, si `RDS_SNAPSHOT=1`, lance un
     snapshot RDS manuel.
3. `mongodump --archive` dans le pod, puis `kubectl cp` vers l'extérieur (pas de binaire sur la sortie
   standard d'`exec`).
4. `redis-state.sh backup`.
5. `rabbit_dlq.py export` (via `with_rabbit_api`).
6. `SHA256SUMS` sur tous les fichiers (tri `LC_ALL=C`).
7. Upload S3 `--sse AES256`.
8. `verify-backup.sh`.
9. **Seulement ensuite**, `backups/<stamp>.verified`.

Il faut un `BACKUP_DIR` **relatif** : `kubectl cp` interprète mal les lettres de lecteur Windows. Le script
sort en code non nul à la moindre erreur ; `cleanup.sh` s'appuie sur ce comportement.

### 12.2 `verify-backup.sh`

| Contrôle | Méthode |
|---|---|
| Intégrité | `sha256sum -c` |
| Dumps PostgreSQL (kind) | `pg_restore -f /dev/null` (lecture **complète**, pas seulement la table des matières) |
| Archive Mongo | **Restauration réelle** dans `aulara_backup_verify`, comptage, `dropDatabase`, comparaison avec `counts.txt` |
| Redis | En-tête `# aulara redis revocation state`, lignes `clé<TAB>expiration<TAB>valeur` valides (`awk` seul : avec 0 clé, `grep -v` sortirait en 1 sous `pipefail`) |
| DLQ | JSON valide, `len(messages) >= depth_at_export` |
| Copie S3 | Ensemble « taille chemin » identique entre S3 et le local |
| Cohérence | Si un store tourne mais que son fichier manque, c'est un échec |

### 12.3 `verify-counts.sh`

Compte exact des lignes de toutes les tables utilisateur (`query_to_xml` générique, sans liste de tables à
maintenir), en superuser pour que le RLS ne masque rien. Sur EKS, seul Mongo est compté : PostgreSQL est sur
RDS, et le rôle applicatif ne verrait de toute façon pas les lignes protégées par RLS.

### 12.4 `redis-state.sh`

- Ne sauvegarde **que** les clés de sécurité `aulara:jwt:blacklist:*` et `aulara:user:deactivated:*`. Les
  compteurs de rate limiting sont volontairement éphémères.
- Expiration **absolue** (`PEXPIRETIME`), restaurée par `SET … PXAT … NX` : jamais d'écrasement, et les clés
  déjà expirées sont ignorées.
- En mode Sentinel, les écritures vont au **primaire courant**, demandé à la sentinelle locale.
- Le mot de passe Redis reste dans le pod (`REDISCLI_AUTH` depuis la variable d'environnement du conteneur).
  Le fichier ne contient que des identifiants (jti, userId), jamais de tokens, et il est en mode 600.

### 12.5 `rabbit_dlq.py`

- `export` : lecture de la DLQ en `ackmode=ack_requeue_true` (les messages **restent** dans la queue) vers
  JSON ; exit 1 si moins de messages que la profondeur.
- `republish` : chaque message est republié sur la DLX avec sa routing key d'origine et ses en-têtes
  (`x-death`, correlation id) : il revient dans la DLQ pour un rejeu par l'opérateur.

---

## 13. Restauration

### 13.1 `restore.sh`

```mermaid
sequenceDiagram
  participant L as lab.sh restore_once
  participant R as restore.sh
  participant K as Cluster
  participant S3
  L->>K: annotate aulara.io/deploy-freeze=restore <stamp>
  L->>R: RESTORE_CONFIRM=yes restore.sh s3://.../<stamp>
  R->>S3: aws s3 cp --recursive
  R->>R: verify-backup.sh (jamais de restauration d'une sauvegarde abîmée)
  R->>K: mémorise les réplicas, scale des 9 Deployments à 0, attend la suppression des pods
  Note over R: trap EXIT : remise à l'échelle dans TOUS les cas
  R->>K: mongorestore --drop
  R->>K: redis-state.sh restore (AVANT le retour de la gateway)
  R->>K: DLQ vide ? republish via la DLX
  R->>R: verify-counts.sh == counts.txt ? sinon exit 1
  R->>K: remise à l'échelle, rollout status
  L->>K: retire le gel, annotate restored-from=<stamp>
```

- **Pourquoi scaler à 0** : aucune connexion active pendant `--drop`, et **aucune requête servie avant que
  les révocations soient restaurées**. Sinon, un token révoqué serait accepté pendant quelques secondes.
- **Pourquoi ne pas republier si la DLQ n'est pas vide** : éviter les doublons lors d'une relance.
- **Garde** : une sauvegarde qui contient des dumps PostgreSQL alors qu'il n'y a pas de `postgres-0` (cas
  EKS) entraîne un `die`, avec un renvoi vers `rds-lifecycle.sh`.
- ✅ Exécuté à chaque `up` qui suivait un `down` : données Mongo retrouvées (4, puis 5 documents).

### 13.2 `reseed.sh`

Pour une première session sans sauvegarde : port-forward de la gateway et exécution de
`scripts/seed-demo.sh` **à travers l'API réelle** (validation, événements, read-models), plutôt qu'en SQL
brut.

---

## 14. `rabbitmq-queue-migration.sh`

Convertit un namespace **en cours d'exécution** d'un broker unique et d'un Redis unique vers le cluster
RabbitMQ (quorum) et Redis Sentinel, sans perte.

- **Pourquoi une procédure** :
  - RabbitMQ refuse de redéclarer une queue classique en quorum (`PRECONDITION_FAILED`) ;
  - le `serviceName` d'un StatefulSet est immuable.
- **Étapes** : gel, drain, export (DLQ et Redis), apps à 0, suppression des queues classiques **vides**
  (refus s'il reste un message), suppression des StatefulSets (les PVC sont gardés), apply de l'overlay
  cible, attente du cluster, republication, restauration, levée des gels.
- `MIGRATION_CONFIRM=yes`. 🧪 kind uniquement. Sur EKS, ce n'est **pas nécessaire** : chaque session part
  d'un cluster neuf, déjà dans le bon mode.

---

## 15. Tableau récapitulatif

| Script | Idempotent | Confirmation | Retries / attentes | Testé |
|---|---|---|---|---|
| `lab.sh up` | ✅ (reprise) | — | creds 12×5 s ; `wait_app` 3600 s ; smoke 30×10 s | ✅ |
| `lab.sh down` | ✅ | implicite (commande) | via `cleanup.sh` | ✅ |
| `bootstrap-buckets.sh` | ✅ | — | `wait bucket-exists` | ✅ |
| `ssm-secrets-from-env.sh` | ✅ (garde l'existant) | `OVERWRITE=1` pour remplacer | — | ✅ |
| `rds-lifecycle.sh` | ✅ (états transitoires) | `RDS_DELETE_CONFIRM`, `FAILOVER_CONFIRM` | 120×20 s | ✅ start/stop, 🟨 reste |
| `install-cluster-addons.sh` | ✅ (pas d'upgrade inutile) | — | token 30×2 s ; kubelets 40×15 s ; webhook 3 succès / 30 essais ; KPS 3 tentatives | ✅ |
| `deploy-eks.sh` | ✅ (apply, Job idempotent) | — | Job 300 s ; rollouts 600 s | ✅ (via Jenkins) |
| `jenkins-kubeconfig.sh` | ✅ | — | 1800 s, toutes les 30 s | ✅ |
| `jenkins-reload-secrets.sh` | ✅ | — | 72×5 s | 🟨 |
| `cleanup.sh` | ✅ (relançable) | `CLEANUP_CONFIRM=yes` | drain 600 s | ✅ |
| `backup.sh` / `verify-backup.sh` | nouveau stamp à chaque fois | — | — | ✅ |
| `restore.sh` | ✅ (`restored-from`, DLQ non dupliquée) | `RESTORE_CONFIRM=yes` | pods 180 s ; rollouts 300 s | ✅ |
| `rabbitmq-queue-migration.sh` | partiel | `MIGRATION_CONFIRM=yes` | — | 🧪 |

---

## 16. Problèmes réels et leçons

| Problème | Script | Correction | Leçon |
|---|---|---|---|
| CloudShell inactif tue `up` en pleine création | `lab.sh` | détachement `setsid`, rappel « Entrée » toutes les 10 min, reprise idempotente | Concevoir pour l'interruption, pas pour le cas nominal. |
| Verrou Terraform orphelin | `lab.sh` | `clear_stale_locks`, limité à `cloudshell-user@*` sans terraform actif | Ne supprimer un verrou que si l'on peut prouver qu'il est orphelin. |
| Code de sortie 141 | `lab.sh` | `sed -n 1p` au lieu de `head` ; `trap ERR` qui affiche la ligne | `pipefail` + lecteur qui ferme tôt = SIGPIPE. |
| Credentials absents après une reconnexion | `lab.sh` | 12 essais de 5 s | — |
| x509 sur le webhook ALB à la relance | `install-cluster-addons.sh` | `keepTLSSecret=true`, upgrade évité, sonde 3× | Une relance « inoffensive » peut faire tourner des certificats. |
| Release Helm bloquée `pending-*` | `install-cluster-addons.sh` | `helm_unstick` | — |
| « storage class gp3 does not exist » | `install-cluster-addons.sh` | StorageClass créée avant KPS | — |
| Push pendant un `down` | `lab.sh` / Jenkinsfile | `jenkins_pause` + annotation de gel | Arrêter les producteurs (humains compris) avant de sauvegarder. |
| Sauvegarde non vérifiée potentiellement restaurée | `backup.sh` / `lab.sh` | marqueur `.verified` après vérification | L'upload n'est pas une preuve. |
| mongosh plante pendant la sauvegarde | `backup.sh` (symptôme) | `monitorAllServices=false` ; `check` détecte l'injection OTel | — |
| « STILL PRESENT » faux positifs | `cleanup.sh` C11 | appels `describe` en direct | Les index de tags sont éventuellement cohérents. |
| Ancien token Kubernetes dans SSM au démarrage | `jenkins-kubeconfig.sh` | validation `auth can-i` | Un secret peut être présent et périmé. |

---

## 17. Faiblesses et améliorations

| Faiblesse | Impact | 🔭 Amélioration |
|---|---|---|
| Bash volumineux (≈ 2 300 lignes), pas de tests automatisés des scripts (pas de bats ni de shellcheck en CI) | Régressions détectées en session réelle | shellcheck dans le Jenkinsfile, tests bats sur `lib.sh` |
| Keep-alive CloudShell manuel | `up`/`down` tués si personne n'appuie sur Entrée | Exécuter `lab.sh` sur une petite EC2 « opérateur » via SSM, ou dans un CodeBuild |
| CNAME Namecheap manuel | Oubli = domaine inaccessible (l'IP de l'ALB reste accessible) | Route 53 + external-dns |
| Charts Helm non épinglés par défaut | Changement de comportement entre sessions | Fixer `LBC_CHART_VERSION` et `KPS_CHART_VERSION` |
| `.env.prod` comme source des secrets | Secret dans git | Saisie directe dans SSM |
| Perte des données in-cluster si le lab expire sans `down` | RPO = dernière sauvegarde | Sauvegarde périodique (CronJob) vers S3 pendant la session |
| `restore` RDS non testé | Surprise lors d'une longue pause | Répétition `delete-with-snapshot` / `restore` |

---

## 18. Questions probables du jury

**Q1. Pourquoi un script Bash plutôt qu'un outil comme Ansible ou un pipeline CI pour orchestrer la
session ?**
> L'environnement d'exécution est CloudShell : Bash, AWS CLI et (après installation) Terraform, kubectl et
> Helm y sont présents, sans dépendances supplémentaires. L'orchestration est surtout de l'enchaînement de
> CLI avec des attentes et des contrôles, et Bash le fait directement. Ansible ajouterait une couche
> d'abstraction sans valeur pour des appels CLI. Une CI ne peut pas faire le `up`, car Jenkins lui-même est
> créé par le `up`.
>
> *Relance : « Bash est fragile. »* → D'où `set -Eeuo pipefail`, `trap ERR`, l'idempotence systématique et
> `check` comme test d'acceptation. Les leçons SIGPIPE et `grep` sous `pipefail` sont documentées. Ajouter
> shellcheck est une amélioration identifiée.

**Q2. Qu'entendez-vous par « idempotent » pour `lab.sh up` ?**
> Relancer la commande sur n'importe quel état intermédiaire mène au même état final sans rien recréer. Les
> plans Terraform sont vides si tout existe, les add-ons ne sont pas mis à jour s'ils sont identiques, la
> restauration est marquée sur le namespace, RDS `start` gère tous les états transitoires, les secrets
> existants sont gardés. Mesuré : deux relances, ~90 s, zéro changement.

**Q3. Comment `tf_apply` vous protège-t-il ?**
> Il produit un plan, l'inspecte en JSON avec `jq`, et refuse toute action `delete` (suppression ou
> remplacement) sur le cluster et le node group, ou sur **n'importe quelle** ressource de la couche RDS. Il
> applique ensuite **ce fichier de plan**, et non un nouveau calcul.
>
> *Relance : « Et si je veux vraiment remplacer le cluster ? »* → Le faire à la main, consciemment, avec
> `terraform apply` dans le répertoire de la couche ; le message d'erreur donne la commande de revue.

**Q4. Que se passe-t-il si la sauvegarde échoue pendant `down` ?**
> `cleanup.sh` est encore en phase B : le `trap EXIT` remet l'application en service (réplicas, HPA,
> autoscaler, verrous, gel), `lab.sh` relance le poll Jenkins et se termine en erreur. **Rien n'a été
> supprimé.** L'opérateur corrige la cause et relance `down`.

**Q5. Pourquoi restaurer Redis avant de remettre la gateway en service ?**
> La gateway est la seule à vérifier les révocations. Si elle servait des requêtes avant la restauration, un
> token révoqué la veille serait accepté jusqu'à son expiration. `restore.sh` scale tout à 0, restaure les
> clés avec leur expiration absolue, puis remet à l'échelle.

**Q6. Comment les secrets transitent-ils, de bout en bout ?**
> 1. `.env.prod` (faiblesse : suivi dans git) → `ssm-secrets-from-env.sh` → SSM SecureString (fichier temporaire
>    en mode 600, `file://`).
> 2. Jenkins lit SSM par `get-parameters-by-path` → `eval` filtré → `generated/secrets.env` (umask 077) →
>    Secret Kubernetes → variables d'environnement des pods. Le fichier est supprimé par un trap.
> 3. Aucune valeur n'est jamais affichée.
>
> *Relance : « Et le Secret Kubernetes ? »* → Encodé en base64 dans etcd, chiffré au repos par EKS, mais sans
> envelope encryption par une clé KMS du client. Lisible par quiconque a `get secrets` dans le namespace,
> donc par Jenkins (cluster-admin).

**Q7. Pourquoi `clear_stale_locks` ne supprime-t-il pas n'importe quel verrou ?**
> Supprimer le verrou d'un apply **en cours** corromprait le state (deux écritures concurrentes). On ne le
> supprime que s'il appartient à `cloudshell-user@*`, l'utilisateur dont les sessions sont tuées par
> l'inactivité, **et** qu'aucun processus `terraform` ne tourne localement. Dans tous les autres cas, on
> s'arrête et on affiche la commande `force-unlock`.

**Q8. Votre `down` vérifie qu'il ne reste rien de facturable. Comment ?**
> Par des appels **en direct** :
> - `eks list-clusters` ;
> - `describe-nat-gateways` (states `pending` / `available`) ;
> - `elbv2 describe-load-balancers` (noms `aulara*` et `k8s-aulara*`) ;
> - `describe-instances` (tag `eks:cluster-name` et `aulara-jenkins*`) ;
> - volumes `available` créés par des PVC ;
> - état RDS.
>
> Au départ, nous utilisions l'API de tagging, qui renvoyait des ressources déjà supprimées : faux positifs
> corrigés.

**Q9 (piège). `lab.sh` tourne détaché : il survit donc à la fermeture de CloudShell ?**
> Non. `setsid` le protège de Ctrl-C et de la fermeture de l'onglet, mais **pas** de l'arrêt de la session
> CloudShell pour inactivité, qui tue tous les processus de l'environnement. C'est pourquoi l'idempotence
> est la vraie garantie, et le rappel « appuyez sur Entrée » une mitigation.

**Q10 (piège). Si deux opérateurs lancent `lab.sh up` en même temps ?**
> Dans le même CloudShell, le second voit `lab.pid` et se contente de suivre le premier. Depuis deux
> CloudShell différents, le verrou S3 (`use_lockfile`) empêche deux applies concurrents sur la même couche.
> `clear_stale_locks` refusera de supprimer un verrou dont le propriétaire est vivant, si `terraform` tourne
> dans ce CloudShell. Mais deux CloudShell du **même** utilisateur ont le même `Who`, d'où un risque résiduel
> si l'un croit le verrou de l'autre orphelin. La règle opérationnelle est un seul opérateur à la fois.
