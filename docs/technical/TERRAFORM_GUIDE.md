# Guide Terraform — Infrastructure as Code d'Aulara

> **Public** : soutenance, maintenance de l'infrastructure.
>
> **Périmètre** : `terraform/` (couches `foundation`, `database`, `session`), `terraform/environments/*.tfvars`,
> le bootstrap CLI `scripts/aws/bootstrap-buckets.sh`, et la façon dont `scripts/aws/lab.sh` pilote
> Terraform.
>
> **Documents liés** :
> - [ARCHITECTURE_AND_INFRASTRUCTURE.md](ARCHITECTURE_AND_INFRASTRUCTURE.md)
> - [SCRIPTS_GUIDE.md](SCRIPTS_GUIDE.md)
> - [JENKINS_GUIDE.md](JENKINS_GUIDE.md)
> - mode d'emploi pas à pas : [`terraform/README.md`](../../terraform/README.md)

**Légende** :
- ✅ testé dans le Learner Lab ;
- 🟨 non testé sur AWS ;
- 🔭 futur.

---

## Table des matières

1. [Pourquoi Terraform](#1-pourquoi-terraform)
2. [Organisation en couches](#2-organisation-en-couches)
3. [Remote state, verrouillage et chiffrement](#3-remote-state-verrouillage-et-chiffrement)
4. [Couche bootstrap (CLI)](#4-couche-bootstrap-cli)
5. [Couche foundation](#5-couche-foundation)
6. [Couche database](#6-couche-database)
7. [Couche session](#7-couche-session)
8. [Variables et fichiers d'environnement (DEV / DEMO)](#8-variables-et-fichiers-denvironnement)
9. [Outputs et passage de données entre couches](#9-outputs-et-passage-de-données-entre-couches)
10. [Dépendances et ordre d'exécution](#10-dépendances-et-ordre-dexécution)
11. [Règles `lifecycle`, remplacements et idempotence](#11-règles-lifecycle-remplacements-et-idempotence)
12. [Contraintes IAM du Learner Lab](#12-contraintes-iam-du-learner-lab)
13. [Optimisation des coûts dans le code](#13-optimisation-des-coûts-dans-le-code)
14. [Opérations Terraform réelles (exemples)](#14-opérations-terraform-réelles)
15. [Problèmes réels rencontrés](#15-problèmes-réels-rencontrés)
16. [Faiblesses et améliorations](#16-faiblesses-et-améliorations)
17. [Questions probables du jury](#17-questions-probables-du-jury)

---

## 1. Pourquoi Terraform

| Option | Avantages | Inconvénients pour ce projet | Verdict |
|---|---|---|---|
| **Terraform** (HashiCorp, provider `aws` 6.72.0) | `plan` lisible avant toute action ; state explicite ; `terraform_remote_state` entre couches ; providers `random` et `archive` ; immense écosystème ; même outil pour toute l'infra | State à protéger (il contient des secrets) ; certaines ressources (S3 sous la SCP) inutilisables | **Retenu** |
| AWS CloudFormation | Natif, state géré par AWS, rollback automatique d'une stack | Lenteur et messages d'erreur peu explicites ; les stacks échouées en `ROLLBACK_FAILED` sont pénibles dans un lab qui expire ; un changeset est moins lisible qu'un `plan` ; **les stacks utilisent souvent un rôle de service** et les macros ou custom resources demandent des Lambdas avec leur rôle | Écarté |
| AWS CDK | Code TypeScript ou Python, abstractions | Repose sur CloudFormation (mêmes limites) ; `cdk bootstrap` **crée des rôles IAM**, ce qui est **interdit** dans le lab | Écarté |
| Pulumi | Vrais langages, state géré | Backend SaaS ou auto-hébergé à prévoir ; moins répandu en enseignement | Écarté |
| eksctl | Très simple pour EKS | Couvre EKS seulement, génère du CloudFormation, **crée des rôles IAM** par défaut | Écarté |
| Console / CLI manuels | Rapide une fois | Non reproductible, non revu, impossible à recréer à l'identique à chaque session de 4 h | Écarté (sauf le bootstrap S3, imposé par la SCP) |

**Argument décisif** : l'environnement est **créé et détruit à chaque session**. Seul un outil déclaratif,
idempotent, avec un plan vérifiable et un state partagé, permet de le faire en 13 minutes, sans erreur
humaine et à l'identique.

**Versions** : `required_version = ">= 1.11.0"` (nécessaire pour `use_lockfile`) ; provider `aws` **épinglé
exactement** à `6.72.0` ; `random ~> 3.9` ; `archive ~> 2.8`. Épingler exactement le provider AWS évite qu'un
nouveau provider change les plans entre deux sessions.

---

## 2. Organisation en couches

```mermaid
flowchart TB
  boot["bootstrap (AWS CLI)<br/>scripts/aws/bootstrap-buckets.sh<br/>aulara-tfstate-&lt;compte&gt; · aulara-backups-&lt;compte&gt;"]
  f["foundation/  — une fois, conservée<br/>VPC · 6 subnets · IGW · route tables · endpoints S3/DynamoDB<br/>SG nodes/rds/jenkins · 9 ECR · DynamoDB · SNS · Lambda · ACM"]
  d["database/  — créée une fois, arrêtée entre sessions<br/>RDS PostgreSQL 17 aulara-db · subnet group · parameter group · random_password"]
  s["session/  — apply puis destroy à chaque session<br/>NAT + EIP + routes · EKS + node group + add-ons · Jenkins · alarmes"]
  boot --> f
  f -->|remote_state foundation| d
  f -->|remote_state foundation| s
  d -->|remote_state database| s
```

| Couche | Répertoire | Cycle de vie | Coût au repos | Clé de state |
|---|---|---|---|---|
| bootstrap | `scripts/aws/bootstrap-buckets.sh` | une fois | ~0 | — (hors Terraform) |
| foundation | `terraform/foundation/` | une fois, rarement modifiée | ~0,30–0,50 $/mois (ECR) | `foundation/terraform.tfstate` |
| database | `terraform/database/` | créée une fois ; **arrêtée** entre les sessions par `rds-lifecycle.sh` | ~2,30 $/mois arrêtée (Single-AZ, 20 Go) | `database/terraform.tfstate` |
| session | `terraform/session/` | `apply` au début, `destroy` à la fin de chaque session | 0 $ après destroy | `session/terraform.tfstate` |

### Pourquoi découper ainsi

1. **Rayon d'action (blast radius)** : un `terraform destroy` de la session **ne peut pas** toucher RDS ni le
   VPC, car ces ressources ne sont pas dans son state. C'est la protection la plus forte possible.
2. **Cycles de vie différents** : le VPC vit des mois, RDS est arrêté et démarré, EKS vit 4 heures. Un seul
   state forcerait des `-target`, fragiles, pour ne détruire qu'une partie.
3. **Vitesse** : le plan de session ne rafraîchit que ~30 ressources.
4. **Un seul propriétaire par ressource** : chaque ressource appartient à exactement une couche (ou à un
   controller Kubernetes, comme l'ALB et les volumes des PVC, ou à un script, comme les buckets S3).

**Alternatives** : Terragrunt (DRY entre couches, dépendances automatiques), utile avec beaucoup
d'environnements mais superflu ici. Les **workspaces** ne conviennent pas : ils séparent des copies d'un même
code, pas des couches de cycles de vie différents.

**Pourquoi pas de modules** : chaque couche est un *root module* simple, sans module enfant. Avec un seul
déploiement de chaque élément, un module ajouterait de l'indirection sans réutilisation. Les modules
communautaires (`terraform-aws-modules/eks`) **créent des rôles IAM** par défaut, ce qui est interdit. 🔭 Si
un second projet réutilisait cette infra, un module `network` et un module `eks` deviendraient pertinents.

---

## 3. Remote state, verrouillage et chiffrement

Chaque couche déclare un backend S3 **partiel** :

```hcl
backend "s3" {
  key          = "session/terraform.tfstate"   # foundation/ · database/ · session/
  region       = "us-east-1"
  encrypt      = true
  use_lockfile = true   # verrouillage natif S3 — pas de table DynamoDB
}
```

Le nom du bucket dépend du compte ; il est fourni à l'initialisation :

```bash
terraform -chdir=terraform/session init -backend-config="bucket=aulara-tfstate-<compte>"
```

| Sujet | Mise en œuvre | Pourquoi |
|---|---|---|
| **Stockage partagé** | S3 `aulara-tfstate-<compte>` | CloudShell est éphémère, et Jenkins lit les outputs : le state ne peut pas être local. |
| **Verrouillage** | `use_lockfile = true` : objet `<clé>.tflock` créé par écriture conditionnelle S3 | Disponible depuis Terraform 1.10/1.11 ; évite une table DynamoDB de plus. Deux `apply` concurrents sur la même couche sont impossibles. |
| **Chiffrement** | `encrypt = true` + SSE-S3 par défaut sur le bucket | Le state contient le mot de passe maître RDS. |
| **Transport** | Politique du bucket `DenyInsecureTransport` | — |
| **Historique** | Versioning ; 10 versions non courantes gardées 30 jours | Retour arrière après un state corrompu. |
| **Accès public** | Bloqué (4 réglages) | — |
| **Verrous orphelins** | `lab.sh` → `clear_stale_locks` | Voir §15. |

**Le state est sensible** : il contient `random_password.master.result` (sortie `master_password`, marquée
`sensitive = true`, ce qui la masque à l'affichage mais **pas** dans le fichier). Quiconque peut lire le bucket
peut lire ce mot de passe, c'est-à-dire LabRole (CloudShell, Jenkins, nœuds). Voir §16.

---

## 4. Couche bootstrap (CLI)

`scripts/aws/bootstrap-buckets.sh` crée les deux buckets **avant** toute couche Terraform.

**Pourquoi pas Terraform** :
- **œuf et poule** : le bucket de state ne peut pas être décrit dans le state qu'il contient (on peut
  contourner avec un state local puis une migration, mais c'est une étape fragile) ;
- **la SCP du lab** : `aws_s3_bucket` lit toujours la configuration Object Lock, et AWS Academy refuse
  `s3:GetBucketObjectLockConfiguration`. Même le bucket de sauvegarde (persistant, logiquement dans la
  foundation) ne peut donc pas être géré par Terraform. La foundation n'en connaît que le nom :
  `local.backups_bucket = "aulara-backups-${account_id}"`.

Détails : [SCRIPTS_GUIDE.md](SCRIPTS_GUIDE.md) §5.

---

## 5. Couche foundation

**Fichiers** : `versions.tf`, `variables.tf`, `network.tf`, `security.tf`, `storage.tf`, `certificate.tf`,
`alerting.tf`, `outputs.tf`, `lambda/remediation.py`. Variables : `terraform/environments/foundation.tfvars`.

**Provider** : `default_tags { Project = "aulara", Layer = "foundation", ManagedBy = "terraform" }`. Toutes
les ressources sont taguées, ce qui permet les filtres de nettoyage et de coût.

### 5.1 Data sources

| Data source | Usage |
|---|---|
| `aws_caller_identity.current` | Numéro de compte → noms des buckets, URL du registry ECR. |
| `aws_iam_role.lab` (`var.lab_role_name = "LabRole"`) | Rôle de la Lambda ; output `lab_role_arn`. **On lit le rôle, on ne le crée jamais.** |
| `archive_file.remediation` | Zippe `lambda/remediation.py` ; `source_code_hash` redéploie la Lambda quand le code change. |

### 5.2 Ressources

| Fichier | Ressource | Points clés |
|---|---|---|
| `network.tf` | `aws_vpc.main` | `10.0.0.0/16`, DNS hostnames et support activés (requis par EKS et les endpoints). |
| | `aws_internet_gateway.main` | — |
| | `aws_subnet.public[0..1]` | `count = 2` sur `var.azs` ; `map_public_ip_on_launch = false` (aucune IP publique sans demande explicite) ; tags `kubernetes.io/role/elb = 1` (découverte par l'ALB controller) et `kubernetes.io/cluster/aulara = shared`. |
| | `aws_subnet.app[0..1]` | Privés ; tag `kubernetes.io/role/internal-elb = 1`. |
| | `aws_subnet.db[0..1]` | Isolés. |
| | `aws_route_table.public/app[0..1]/db` + `aws_route_table_association.*` | **Aucune route inline** ; la route par défaut des tables `app` vient de la couche session. |
| | `aws_route.public_internet` | `0.0.0.0/0 → IGW`. |
| | `aws_vpc_endpoint.s3`, `aws_vpc_endpoint.dynamodb` | Type Gateway (gratuit), associés aux tables `app` et `public` (pas `db` : RDS n'en a pas besoin). |
| `security.tf` | `aws_security_group.nodes/rds/jenkins` | Sans règles inline. |
| | `aws_vpc_security_group_ingress_rule.nodes_self`, `.rds_from_nodes` (5432) | Règles en ressources séparées. |
| | `aws_vpc_security_group_egress_rule.nodes_all`, `.jenkins_all` | — |
| `storage.tf` | `aws_ecr_repository.app` (`for_each` sur 9 images) | `scan_on_push`, AES256, tags `MUTABLE`. |
| | `aws_ecr_lifecycle_policy.app` | Non tagguées : 1 jour ; tagguées : garder `var.ecr_keep_tagged_images` (5). |
| | `aws_dynamodb_table.audit`, `.incidents` | `PAY_PER_REQUEST`, clés `pk`/`sk`, SSE ; pas de PITR pour l'audit (coût). |
| `certificate.tf` | `aws_acm_certificate.app` (`count = enable_https`) | `app.aulara.study`, DNS, RSA 2048, `create_before_destroy`. |
| | `aws_acm_certificate_validation.app` | Seulement si `wait_for_certificate_validation = true` (timeout 60 min) : sinon l'`apply` ne bloque pas en attendant les CNAME Namecheap. |
| `alerting.tf` | `aws_sns_topic.alerts`, `aws_sns_topic_subscription.email` (`count` si `alert_email` est renseigné) | — |
| | `aws_cloudwatch_log_group.remediation` (7 jours) | Créé **avant** la Lambda (`depends_on`), sinon la Lambda le crée sans rétention. |
| | `aws_lambda_function.remediation` | Python 3.13, `LabRole`, variables `INCIDENTS_TABLE`, `REPORT_BUCKET`, `CLUSTER_NAME`, `REMEDIATION_ENABLED`, `MAX_NODES`, `COOLDOWN_MINUTES = 30`. |
| | `aws_lambda_permission.sns`, `aws_sns_topic_subscription.remediation` | SNS → Lambda. |

**Pourquoi ces ressources sont dans la foundation** : elles sont **gratuites ou presque au repos**. Les
recréer à chaque session ferait perdre :
- les images ECR (et donc la réutilisation par tag) ;
- le certificat validé (il faudrait refaire la validation DNS) ;
- l'abonnement e-mail SNS (à reconfirmer) ;
- l'historique d'audit DynamoDB.

**Pourquoi les SG sont dans la foundation** : le SG `aulara-rds` est référencé par RDS (couche database).
S'il était dans la session, sa destruction échouerait (RDS l'utilise) ou casserait RDS.

### 5.3 Outputs

`vpc_id`, `vpc_cidr`, `azs`, `public_subnet_ids`, `app_subnet_ids`, `db_subnet_ids`, `app_route_table_ids`,
`nodes_security_group_id`, `rds_security_group_id`, `jenkins_security_group_id`, `cluster_name`,
`lab_role_arn`, `ecr_registry`, `ecr_repositories`, `backups_bucket`, `audit_table`, `incidents_table`,
`alerts_topic_arn`, `app_domain`, `acm_certificate_arn`, `acm_certificate_status`,
`namecheap_certificate_validation_records`, `namecheap_instructions`.

---

## 6. Couche database

**Fichiers** : `main.tf` (terraform, provider, remote state et ressources), `variables.tf`, `outputs.tf`.

### 6.1 Particularités du provider

```hcl
provider "aws" {
  region = var.region
  default_tags { tags = { Project = "aulara", Layer = "database", ManagedBy = "terraform" } }
  # Written by rds-lifecycle.sh stop (when AWS will auto-start the instance): not Terraform's to remove.
  ignore_tags { keys = ["aulara:stopped-at"] }
}
```

### 6.2 Ressources

| Ressource | Points clés |
|---|---|
| `data.terraform_remote_state.foundation` | `db_subnet_ids`, `rds_security_group_id`. |
| `aws_db_subnet_group.main` (`aulara-db-subnets`) | Sous-réseaux **db** des deux AZ (RDS exige au moins deux AZ dans le groupe, même en Single-AZ). L'instance elle-même est placée dans `us-east-1b` (`availability_zone = var.db_availability_zone`), l'AZ des nœuds et de Jenkins. |
| `aws_db_parameter_group.pg17` (`aulara-postgres17`, famille `postgres17`) | `rds.force_ssl = 1` avec `apply_method = "pending-reboot"` ; `log_min_duration_statement = 1000`. |
| `random_password.master` | 32 caractères, `override_special = "!#%*-_="` + (RDS interdit `/`, `@`, `"` et l'espace). Généré **une fois**, puis stable dans le state. |
| `aws_db_instance.main` | Voir le tableau détaillé dans [ARCHITECTURE_AND_INFRASTRUCTURE.md](ARCHITECTURE_AND_INFRASTRUCTURE.md) §9.1 ; `apply_immediately = true`, `deletion_protection`, `skip_final_snapshot = false`, `final_snapshot_identifier = "aulara-db-final-terraform"`, `snapshot_identifier` conditionnel, `lifecycle { ignore_changes = [snapshot_identifier] }`. |

**`restore_snapshot_id`** : vide par défaut. Renseigné, il recrée l'instance depuis un snapshot. Après la
création, `ignore_changes` évite qu'un changement de cette variable **remplace** l'instance.

**Variables « inutilisées »** : `variables.tf` déclare aussi `environment`, `node_count`, `node_max`,
`enable_jenkins`, `enable_container_insights`, `enable_alarms`, `enable_cluster_autoscaler`,
`control_plane_log_types` et `network_mode`. Les fichiers `environments/<env>.tfvars` sont **partagés** entre
database et session, et Terraform avertit (et échouera à terme) pour une valeur fournie à une variable non
déclarée.

### 6.3 Outputs

`db_identifier`, `db_host`, `db_port`, `db_subnet_group`, `db_security_group_id`, `master_username`,
`master_password` (**sensitive**). `deploy-eks.sh` lit `db_host`, `master_username` et `master_password` (dans
le state S3, pour Jenkins).

### 6.4 Ce que Terraform ne gère pas ici (volontairement)

- **Démarrage et arrêt** : `rds-lifecycle.sh` (API RDS), parce que l'état « arrêté » n'est pas un attribut
  Terraform de `aws_db_instance`.
- **Les 6 bases et le rôle `aulara_app`** : le Job Kubernetes `db-init`, car RDS est injoignable depuis
  CloudShell et le provider `postgresql` aurait besoin d'un accès réseau direct.
- **Snapshot et suppression pour les longues pauses** : `rds-lifecycle.sh`.

---

## 7. Couche session

**Fichiers** : `versions.tf` (backend, providers, remote states, data IAM, locals), `variables.tf`,
`network.tf`, `eks.tf`, `jenkins.tf`, `jenkins-user-data.sh.tftpl`, `monitoring.tf`, `outputs.tf`.

**Provider** :
`default_tags { Project = "aulara", Layer = "session", Environment = var.environment, ManagedBy = "terraform" }`.

### 7.1 Data sources et locals

```hcl
data "terraform_remote_state" "foundation" { … key = "foundation/terraform.tfstate" }
data "terraform_remote_state" "database"   { … key = "database/terraform.tfstate" }
data "aws_iam_role" "lab"                 { name = var.lab_role_name }              # LabRole
data "aws_iam_instance_profile" "lab"     { name = var.lab_instance_profile_name }  # LabInstanceProfile
locals {
  f            = data.terraform_remote_state.foundation.outputs
  db           = data.terraform_remote_state.database.outputs
  public_nodes = var.network_mode == "public-nodes"
  # Une seule AZ de travail : nœuds, Jenkins et NAT dans var.workload_az (us-east-1b, l'AZ de RDS)
  zi           = index(local.f.azs, var.workload_az)
  node_subnets = [local.public_nodes ? local.f.public_subnet_ids[local.zi] : local.f.app_subnet_ids[local.zi]]
}
```

Autres data sources : `aws_ami.al2023` (Jenkins), `aws_iam_role.admins` (`for_each` sur
`additional_admin_role_names`, en **excluant** LabRole).

### 7.2 Ressources

| Fichier | Ressource | Points clés |
|---|---|---|
| `network.tf` | `aws_eip.nat`, `aws_nat_gateway.main` (`count = public_nodes ? 0 : 1`) | Un seul NAT, dans `public[local.zi]` (l'AZ `workload_az`, us-east-1b). |
| | `aws_route.app_default` (`count = public_nodes ? 0 : 2`) | `0.0.0.0/0 → NAT` dans les deux tables `app` de la foundation : **une couche ajoute une route à une table d'une autre couche**, ce que les routes séparées (non inline) permettent. |
| `eks.tf` | `aws_cloudwatch_log_group.eks` | `/aws/eks/aulara/cluster`, rétention `log_retention_days` (1) ; créé **avant** le cluster (`depends_on`) pour que Terraform le possède et le détruise. |
| | `aws_eks_cluster.main` | `role_arn = LabRole` ; `vpc_config` (subnets app, endpoints privé et public, `public_access_cidrs`) ; `access_config { authentication_mode = "API", bootstrap_cluster_creator_admin_permissions = true }` ; `upgrade_policy { support_type = "STANDARD" }` ; `depends_on = [aws_route.app_default, aws_cloudwatch_log_group.eks]`. |
| | `aws_vpc_security_group_ingress_rule.api_from_jenkins` | 443 de `aulara-jenkins` vers le SG **créé par EKS** (`vpc_config[0].cluster_security_group_id`). |
| | `aws_eks_access_entry.nodes` | LabRole, type `EC2_LINUX`. |
| | `moved { from = aws_eks_access_entry.admins["LabRole"]  to = aws_eks_access_entry.nodes }` | Migration d'adresse **sans destruction** pour les anciens states. |
| | `aws_eks_access_entry.admins`, `aws_eks_access_policy_association.admins` | Rôles admin supplémentaires (aucun par défaut), `AmazonEKSClusterAdminPolicy`. |
| | `aws_launch_template.nodes` | IMDSv2 (hop 2), gp3 chiffré 20 Go, SG de cluster + `aulara-nodes`, tags d'instance et de volume. |
| | `aws_eks_node_group.main` | `aulara-<env>`, AL2023, ON_DEMAND, t3.large ; `scaling_config` ; `update_config.max_unavailable = 1` ; `launch_template.version = latest_version` ; tags Cluster Autoscaler conditionnels ; `lifecycle { ignore_changes = [scaling_config[0].desired_size] }` ; `depends_on` sur la route NAT, l'access entry des nœuds et les associations admin. |
| | `aws_eks_addon.vpc_cni`, `.kube_proxy`, `.coredns`, `.ebs_csi`, `.metrics_server` | Versions par défaut du cluster. |
| | `aws_eks_addon.cloudwatch` (`count = enable_container_insights`) | `amazon-cloudwatch-observability`, configuration `monitorAllServices = false`. |
| | `aws_cloudwatch_log_group.container_insights` | Groupes possédés par Terraform (sinon les agents les recréent pendant le destroy). |
| `jenkins.tf` | `aws_instance.jenkins` (`count = enable_jenkins`) | Voir [JENKINS_GUIDE.md](JENKINS_GUIDE.md) §2 ; `user_data_replace_on_change = true` ; `lifecycle { ignore_changes = [ami] }` ; `depends_on = [aws_route.app_default]`. |
| `monitoring.tf` | `aws_cloudwatch_metric_alarm.node_cpu` (`aulara-node-cpu-high`, > 75 %, 3 × 60 s) | `count = enable_alarms` ; action SNS. Le nom contient « node-cpu », ce qui permet à la Lambda de reconnaître un candidat au scale-out. |
| | `.rds_cpu` (`aulara-rds-cpu-high`, > 80 %, 5 × 60 s), `.rds_connections` (`aulara-rds-connections-high`, > 150) | Utilise `db_identifier` de la couche database. |

### 7.3 Outputs

`cluster_name`, `cluster_endpoint`, `kubeconfig_command`, `node_group` (que `lab.sh` utilise pour détecter
l'environnement actif), `nat_public_ip`, `network_mode`, `vpc_id`, `jenkins_instance_id`,
`jenkins_ui_command` (port forwarding SSM), `jenkins_admin_password_command`.

### 7.4 Ce que Terraform ne gère pas dans la session (et pourquoi)

| Ressource | Propriétaire | Conséquence |
|---|---|---|
| ALB + target groups + leurs SG | AWS Load Balancer Controller (Ingress) | Supprimer l'Ingress **avant** `terraform destroy` (`cleanup.sh` C7) |
| Volumes EBS des PVC | EBS CSI driver | Supprimer les namespaces (C8) ; `final_checks` signale les volumes orphelins |
| ENI des pods | VPC CNI | Libérées avec les nœuds |
| Releases Helm, manifests applicatifs | `install-cluster-addons.sh`, Jenkins | Disparaissent avec le cluster |

---

## 8. Variables et fichiers d'environnement

### 8.1 `terraform/environments/foundation.tfvars`

```hcl
domain_name         = "aulara.study"
app_subdomain       = "app"
enable_https        = true
alert_email         = ""
remediation_enabled = false
```

### 8.2 `dev.tfvars` vs `demo.tfvars` (partagés entre database et session)

| Variable | dev | demo | Couche qui l'utilise |
|---|---|---|---|
| `environment` | `dev` | `demo` | session (nom du node group, tags, Jenkins `AULARA_ENV`) |
| `node_count` / `node_max` | 2 / 2 | 3 / 4 | session |
| `enable_jenkins` | true | true | session |
| `enable_container_insights` | false | true | session |
| `enable_alarms` | false | true | session |
| `enable_cluster_autoscaler` | false | false | session |
| `control_plane_log_types` | `[]` | `["api","audit"]` | session |
| `network_mode` | `private-nat` | `private-nat` | session (repli `public-nodes`) |
| `workload_az` (défaut) | `us-east-1b` | `us-east-1b` | session : AZ unique des nœuds, de Jenkins et du NAT |
| `db_availability_zone` (défaut) | `us-east-1b` | `us-east-1b` | database : doit être égale à `workload_az` |
| `rds_instance_class` | `db.t4g.small` | `db.t4g.small` | database |

**Validation** : `network_mode` a un bloc `validation` (`private-nat` | `public-nodes`).

**Variables de session à valeur par défaut notable** :
- `eks_version = "1.37"` ;
- `endpoint_public_access_cidrs = ["0.0.0.0/0"]` ;
- `node_instance_type = "t3.large"` ;
- `node_disk_gb = 20` ;
- `vpc_cni_network_policy = false` ;
- `jenkins_instance_type = "t3.medium"` ;
- `jenkins_repo_url`, `jenkins_repo_branch = "main"` ;
- `log_retention_days = 1`.

**Variables de database** : `db_identifier = "aulara-db"`, `rds_allocated_storage = 20`,
`rds_backup_retention_days = 1`, `rds_deletion_protection = true`, `restore_snapshot_id = ""`.

**`state_bucket`** : exigée par database et session (pour lire les remote states). `lab.sh` l'exporte en
`TF_VAR_state_bucket` et la passe aussi en `-var`.

---

## 9. Outputs et passage de données entre couches

```mermaid
flowchart LR
  subgraph foundation
    fo1[db_subnet_ids · rds_security_group_id]
    fo2[app_subnet_ids · public_subnet_ids · app_route_table_ids<br/>nodes/jenkins SG · cluster_name · ecr_registry]
    fo3[ecr_registry · app_domain · acm_certificate_arn · backups_bucket]
  end
  subgraph database
    do1[db_identifier]
    do2[db_host · master_username · master_password]
  end
  fo1 --> database
  fo2 --> session
  do1 --> session[session : alarmes RDS]
  fo3 --> deploy[deploy-eks.sh / Jenkins<br/>lecture JSON du state dans S3]
  do2 --> deploy
  so[session : vpc_id · cluster_name] --> addons[install-cluster-addons.sh]
  so2[session : node_group] --> lab[lab.sh running_env]
  so3[session : jenkins_instance_id] --> reload[jenkins-reload-secrets.sh]
```

**`terraform_remote_state`** : simple et sans service supplémentaire. Il implique cependant que la couche
lectrice a accès à **tout** le state de la couche lue, secrets compris.
**Alternative** : publier les valeurs dans SSM (`aws_ssm_parameter`) et les lire par data source. Le
couplage serait plus faible et l'accès plus granulaire. 🔭

**Lecture des outputs sans Terraform (Jenkins)** :

```bash
aws s3 cp --only-show-errors "s3://$TF_STATE_BUCKET/$layer/terraform.tfstate" - | jq -er --arg k "$name" '.outputs[$k].value'
```

---

## 10. Dépendances et ordre d'exécution

### 10.1 Ordre global

| # | Action | Quand | Par qui |
|---|---|---|---|
| 0 | `bootstrap-buckets.sh` | une fois | opérateur |
| 1 | `terraform apply` foundation + ajout des CNAME ACM chez Namecheap | une fois | opérateur (runbook D) |
| 2 | `terraform apply` database (création de RDS) | une fois | opérateur (runbook D.4), puis `lab.sh` à chaque session (réconciliation) |
| 3 | `rds-lifecycle.sh start` ‖ `terraform apply` session | chaque session | `lab.sh up` étape 4 |
| 4 | `terraform apply` database (après le démarrage de RDS) | chaque session | `lab.sh up` étape 5 |
| 5 | add-ons, application, données | chaque session | `lab.sh`, Jenkins |
| 6 | suppression des Ingress et namespaces → `terraform destroy` session → arrêt de RDS | fin de session | `lab.sh down` → `cleanup.sh` |

### 10.2 Graphe de dépendances interne à la session

```mermaid
flowchart TB
  eip[aws_eip.nat] --> nat[aws_nat_gateway.main]
  nat --> rt[aws_route.app_default x2]
  lg[aws_cloudwatch_log_group.eks] --> eks[aws_eks_cluster.main]
  rt --> eks
  eks --> ae[aws_eks_access_entry.nodes]
  eks --> lt[aws_launch_template.nodes]
  eks --> sgr[api_from_jenkins]
  ae --> ng[aws_eks_node_group.main]
  lt --> ng
  rt --> ng
  eks --> addons[aws_eks_addon.* x5-6]
  ng -.->|coredns, ebs-csi ont besoin de nœuds| addons
  rt --> jk[aws_instance.jenkins]
  ami[data.aws_ami.al2023] --> jk
  eks --> alarms[alarmes CloudWatch]
```

**Dépendances explicites (`depends_on`) et leur raison** :

| `depends_on` | Raison |
|---|---|
| cluster → `aws_route.app_default` | Les nœuds et le bootstrap ont besoin de la sortie Internet dès leur création. |
| cluster → `aws_cloudwatch_log_group.eks` | Sinon EKS crée le groupe lui-même (sans rétention, hors Terraform), et `destroy` le laisse. |
| node group → `aws_eks_access_entry.nodes` | Sinon EKS crée automatiquement **sa propre** entrée pour le rôle des nœuds, et la nôtre entre en conflit (« already exists »). |
| Jenkins → `aws_route.app_default` | Le user-data télécharge des paquets dès le boot. |
| Lambda → groupe de logs | Rétention de 7 jours appliquée dès le départ. |

**Destruction** : Terraform inverse le graphe (instances et node group, puis cluster, puis routes, puis NAT,
puis EIP). Ce qui est **hors graphe** (ALB, volumes) doit avoir disparu **avant** ; c'est le rôle de
`cleanup.sh` C7 et C8.

---

## 11. Règles `lifecycle`, remplacements et idempotence

| Ressource | Règle | Problème évité |
|---|---|---|
| `aws_instance.jenkins` | `ignore_changes = [ami]` | Remplacement de Jenkins en pleine session quand AWS publie une nouvelle AMI (vécu, §15). |
| `aws_instance.jenkins` | `user_data_replace_on_change = true` | Sans cela, un nouveau user-data ne s'appliquerait pas (cloud-init ne s'exécute qu'au premier boot) : dérive silencieuse. |
| `aws_eks_node_group.main` | `ignore_changes = [scaling_config[0].desired_size]` | Un `apply` annulerait le scale-out fait par l'autoscaler ou la Lambda. |
| `aws_db_instance.main` | `ignore_changes = [snapshot_identifier]` | Un changement de `restore_snapshot_id` **remplacerait** la base (perte de données). |
| provider (database) | `ignore_tags { keys = ["aulara:stopped-at"] }` | Diff permanent dû à un tag écrit par un script (vécu, §15). |
| `aws_db_parameter_group.pg17` | `apply_method = "pending-reboot"` pour `rds.force_ssl` | Diff à chaque plan : RDS rapporte cette valeur pour un paramètre statique. |
| `aws_acm_certificate.app` | `create_before_destroy` | Un certificat utilisé par un listener d'ALB ne peut pas être supprimé avant d'être remplacé. |
| `aws_eks_access_entry` | bloc `moved` | Changement d'adresse sans destroy/create. |

**Attributs qui forcent un remplacement**, à connaître pour la soutenance :
- `aws_eks_cluster.name`, `vpc_config.subnet_ids` → **nouveau cluster** ;
- `aws_eks_node_group.node_group_name`, `instance_types`, `subnet_ids`, `ami_type` → nouveau node group ;
- `aws_db_instance.identifier`, `engine`, `storage_encrypted`, `snapshot_identifier` (ignoré ici) → **nouvelle
  base** ;
- `aws_subnet.cidr_block`, `aws_vpc.cidr_block` → recréation du réseau (et de tout ce qui en dépend) ;
- `aws_instance.jenkins` : `ami` (ignoré), `user_data` (voulu), `subnet_id`.

**Garde-fou automatique** : `lab.sh` (`tf_apply`) refuse un plan qui contient `delete` sur
`aws_eks_cluster.*` ou `aws_eks_node_group.*` (session) ou sur **n'importe quelle** ressource (database), puis
applique **le fichier de plan** contrôlé. Exemple : changer `environment` de dev à demo alors qu'une session
DEV tourne renommerait le node group `aulara-dev` en `aulara-demo` (remplacement). C'est refusé deux fois :
par la garde « autre environnement actif » et par `tf_apply`.

**Idempotence mesurée** : ✅ deux relances de `lab.sh up` sur une session active → `session: up to date`,
`database: up to date` (exit code 0 de `plan -detailed-exitcode`), ~90 s au total.

---

## 12. Contraintes IAM du Learner Lab

| Besoin habituel | Ce qui est fait ici | Pourquoi |
|---|---|---|
| Rôle de service EKS dédié | `role_arn = data.aws_iam_role.lab.arn` | Création de rôle interdite. |
| Rôle de nœuds dédié | `node_role_arn = LabRole` | idem |
| IRSA / EKS Pod Identity pour l'ALB controller, EBS CSI, CloudWatch | **Rôle du nœud via IMDSv2, hop limit 2** | idem ; conséquence : **tous les pods** peuvent obtenir les droits de LabRole (larges). |
| Rôle d'exécution Lambda | LabRole | idem |
| Profil d'instance Jenkins | `LabInstanceProfile` | idem |
| Rôle OIDC GitHub Actions | Pas de CI hors VPC ; Jenkins dans le VPC | idem |
| Admin EKS pour CloudShell | `bootstrap_cluster_creator_admin_permissions = true` | L'identité IAM qui crée le cluster (celle de la session CloudShell du lab) devient admin. |
| Admin EKS pour Jenkins | Token de ServiceAccount (LabRole est `EC2_LINUX`) | Une seule access entry par rôle. |
| Bucket S3 Terraform | Script CLI | SCP sur Object Lock. |

**Implication de sécurité majeure, à dire au jury** : sans IRSA, le principe du moindre privilège **par pod**
est impossible. Un pod compromis peut appeler IMDS et agir avec les droits de LabRole. La mitigation
partielle serait de limiter le hop limit à 1 pour les pods qui n'en ont pas besoin, mais c'est impossible
par pod : le réglage est par nœud. En production : IRSA ou Pod Identity, hop limit 1.

---

## 13. Optimisation des coûts dans le code

| Décision dans le code | Économie |
|---|---|
| Couche session détruite à chaque fin de session | EKS, nœuds, NAT, Jenkins, ALB : 0 $ hors session. |
| RDS arrêté (script) ; `max_allocated_storage = 0` ; Performance Insights et Enhanced Monitoring désactivés | Stockage seul au repos ; pas de croissance surprise. |
| `upgrade_policy STANDARD` | Évite 0,60 $/h d'extended support. |
| Un seul NAT ; gateway endpoints S3/DynamoDB | ~0,18 $ par session au lieu de 0,36 $ ou plus ; pas de traitement NAT pour les couches ECR. |
| Fonctions DEMO derrière des booléens (`enable_container_insights`, `enable_alarms`, `control_plane_log_types`) | DEV ≈ 2,10 $ contre DEMO ≈ 3,15 $ par session. |
| `log_retention_days = 1`, Lambda 7 jours | Ingestion et stockage des logs minimaux. |
| ECR lifecycle (5 images tagguées), DynamoDB on-demand | Centimes par mois. |
| `count`/`for_each` conditionnels (Jenkins, NAT, alarmes, ACM) | Rien de payé pour une fonctionnalité désactivée. |
| ACM plutôt qu'un certificat payant | 0 $. |
| Spot pour les nœuds | **Non utilisé** : risque d'interruption pendant la soutenance. 🔭 Pour DEV. |

---

## 14. Opérations Terraform réelles

**Initialisation (chaque session, CloudShell)** :

```bash
B=aulara-tfstate-$(aws sts get-caller-identity --query Account --output text)
for l in foundation database session; do
  terraform -chdir=terraform/$l init -input=false -backend-config="bucket=$B"
done
```

**Plan contrôlé puis apply du plan (ce que fait `lab.sh`)** :

```bash
terraform -chdir=terraform/session plan -input=false -detailed-exitcode \
  -var-file=../environments/demo.tfvars -var "state_bucket=$B" -out=/tmp/aulara-session.plan
# exit 0 → rien à faire ; exit 2 → changements ; autre → erreur
terraform -chdir=terraform/session show -json /tmp/aulara-session.plan \
  | jq -r '.resource_changes[] | select(.change.actions|index("delete")) | .address'
terraform -chdir=terraform/session apply /tmp/aulara-session.plan
```

**Destruction de la session (fait par `cleanup.sh` C9, après C7 et C8)** :

```bash
terraform -chdir=terraform/session destroy -auto-approve -var-file=../environments/demo.tfvars -var "state_bucket=$B"
```

**Récupérer un cluster créé mais absent du state** (apply tué au mauvais moment) :

```bash
terraform -chdir=terraform/session import -var-file=../environments/demo.tfvars -var "state_bucket=$B" \
  aws_eks_cluster.main aulara
```

**Verrou orphelin** (si `lab.sh` refuse de le supprimer automatiquement) :

```bash
aws s3 cp s3://$B/session/terraform.tfstate.tflock - | jq .   # qui ? quand ? quelle opération ?
terraform -chdir=terraform/session force-unlock <ID>
```

**Inspection** :

```bash
terraform -chdir=terraform/session state list
terraform -chdir=terraform/foundation output namecheap_certificate_validation_records
terraform -chdir=terraform/database output -raw db_host
```

**Mesures réelles** : apply session depuis zéro **13,5 min** (dont ~10 min pour le control plane EKS) ;
destroy de la session dans un `down` de ~20 min (24 ressources détruites).

---

## 15. Problèmes réels rencontrés

| Problème | Cause racine | Correction Terraform | Leçon |
|---|---|---|---|
| Création de buckets S3 refusée | SCP : `s3:GetBucketObjectLockConfiguration` interdit, lu systématiquement par `aws_s3_bucket` | Buckets créés par script CLI ; la foundation ne connaît que le nom | Identifier ce que lit un provider, pas seulement ce qu'il écrit. |
| `rds.force_ssl` en diff à chaque plan | Valeur rapportée `pending-reboot` | `apply_method = "pending-reboot"` | Aligner le code sur ce que l'API renvoie. |
| Database : « 1 to change » permanent | Tag `aulara:stopped-at` écrit par `rds-lifecycle.sh` | `ignore_tags` (provider) | Un seul propriétaire par attribut, tags compris. |
| Jenkins remplacé lors d'une relance | `most_recent` AMI | `ignore_changes = [ami]` | Rendre les data sources « dernière version » inoffensives. |
| `kubectl logs/exec` → TLS internal error | LabRole en access entry `STANDARD` | `EC2_LINUX` + `moved` | Le type d'access entry détermine l'identité Kubernetes. |
| Conflit d'access entry à la création du node group | EKS crée sa propre entrée pour le rôle des nœuds si la nôtre n'existe pas encore | `depends_on = [aws_eks_access_entry.nodes]` sur le node group | Ordonner explicitement ce que le graphe ne voit pas. |
| L'apply de la session suivante échoue « already exists » sur un groupe de logs | Fluent Bit (Container Insights) ou EKS recréent un groupe pendant le destroy, hors state | Groupes `/aws/eks/aulara/cluster` et `/aws/containerinsights/aulara/{application,dataplane,host,performance}` possédés par Terraform ; l'add-on `depends_on` les groupes (créés avant, détruits après) | Posséder tout ce qui est facturé ou nommé de façon fixe. |
| `EKS cluster already exists` | Apply interrompu (CloudShell) après la création côté AWS | `terraform import` | Un apply interrompu laisse le state en retard sur la réalité. |
| `Error acquiring the state lock` | Verrou `.tflock` d'un CloudShell tué | `clear_stale_locks` (contrôlé) ou `force-unlock` | Le verrou protège ; il ne faut le lever qu'avec une preuve. |
| `kubectl` de Jenkins en timeout | SG de cluster EKS fermé à Jenkins | `api_from_jenkins` | — |
| Destroy de la session bloqué par l'ALB (scénario prévu et évité) | ALB hors state, ENI dans les sous-réseaux publics | Ordre C7 → C8 → C9 dans `cleanup.sh` | — |

---

## 16. Faiblesses et améliorations

| # | Faiblesse | Risque | 🔭 Amélioration |
|---|---|---|---|
| T1 | Mot de passe maître RDS dans le state | Lecture du state = accès admin à la base | `manage_master_user_password = true` (Secrets Manager) |
| T2 | `endpoint_public_access_cidrs = ["0.0.0.0/0"]` | API EKS exposée (authentifiée) | Plages restreintes ou endpoint privé seul |
| T3 | `vpc_cni_network_policy = false` | Pas de NetworkPolicy | L'activer + politiques default-deny |
| T4 | Pas de `terraform fmt -check`, `validate`, tflint ni checkov en CI | Erreurs ou mauvaises pratiques détectées tard | Étape « IaC » dans le Jenkinsfile |
| T5 | Pas de module ; valeurs répétées (`us-east-1` dans les backends) | Duplication | Modules internes, Terragrunt si plus d'environnements |
| T6 | `rds_backup_retention_days = 1` | PITR très court | ≥ 7 jours |
| T7 | Un seul NAT, une seule AZ de travail (us-east-1b) | SPOF sortie ; la perte de l'AZ b arrête l'application | `workload_az` en liste et un NAT par AZ |
| T8 | ECR `MUTABLE` | Écrasement de tag | `IMMUTABLE` |
| T9 | DynamoDB audit sans PITR | Pas de restauration à un instant donné | `point_in_time_recovery { enabled = true }` |
| T10 | `terraform_remote_state` expose tout le state lu | Couplage fort, accès large | Paramètres SSM par output |
| T11 | Versions des add-ons EKS non épinglées (« par défaut pour le cluster ») | Changement entre sessions | `addon_version` explicites |
| T12 | Pas de détection de dérive automatique | Changements manuels non vus | `plan` planifié et alerte |
| T13 | DEV jamais appliqué de bout en bout dans la série de tests | Surprise possible | Répétition |

---

## 17. Questions probables du jury

**Q1. Pourquoi Terraform plutôt que CloudFormation, puisque vous êtes sur AWS ?**
> - **Plan** lisible et contrôlable automatiquement (nous refusons les suppressions par une requête `jq` sur
>   `plan -json`).
> - **Remote state** partagé entre couches.
> - Providers `random` et `archive`.
> - Un apply interrompu se reprend simplement, alors que CloudFormation peut laisser une stack en
>   `ROLLBACK_FAILED` dans un lab qui expire.
> - CDK et eksctl créent des rôles IAM, ce qui est impossible dans le lab.
>
> *Relance : « CloudFormation gère le state pour vous. »* → C'est vrai, et c'est le principal avantage. En
> contrepartie, nous protégeons le bucket de state (versioning, chiffrement, TLS-only, verrou natif).

**Q2. Pourquoi trois states au lieu d'un ?**
> Trois cycles de vie : le réseau (des mois), la base (créée une fois, arrêtée entre les sessions), le
> compute (4 heures). Un `destroy` de la session ne peut physiquement pas toucher RDS ni le VPC, car ils ne
> sont pas dans son state. Avec un seul state, il faudrait des `-target`, que HashiCorp déconseille pour
> l'usage courant.

**Q3. Comment fonctionne le verrouillage sans DynamoDB ?**
> Depuis Terraform 1.10/1.11, `use_lockfile = true` crée un objet `<clé>.tflock` dans S3 par **écriture
> conditionnelle** (`If-None-Match`). Si l'objet existe, la seconde exécution échoue avec « Error acquiring
> the state lock ». Il n'y a plus de table DynamoDB à créer et à payer.
>
> *Relance : « Et si le processus meurt ? »* → Le verrou reste. `lab.sh` le supprime seulement s'il appartient
> à `cloudshell-user@*` **et** qu'aucun terraform ne tourne. Sinon, `force-unlock` manuel avec l'ID affiché.

**Q4. Comment les couches s'échangent-elles des informations ?**
> Par `data "terraform_remote_state"` : la database lit les sous-réseaux et le SG de la foundation ; la session
> lit la foundation (réseau, SG, ECR) et la database (identifiant pour les alarmes). Jenkins lit les outputs
> directement dans le JSON du state sur S3, sans installer Terraform.

**Q5. Montrez une règle `lifecycle` et justifiez-la.**
> `aws_instance.jenkins` : `ignore_changes = [ami]`. La data source `most_recent` a renvoyé une nouvelle AMI
> pendant une session, et la relance de `lab.sh up` aurait remplacé Jenkins en plein travail. Comme chaque
> session crée une instance neuve, on garde quand même une AMI à jour à la session suivante.
>
> Autre exemple : `ignore_changes = [scaling_config[0].desired_size]` sur le node group, pour ne pas annuler
> un scale-out de l'autoscaler.

**Q6. Qu'est-ce qui garantit l'idempotence ?**
> Terraform est déclaratif : `plan -detailed-exitcode` renvoie 0 si la réalité correspond au code. Nous avons
> éliminé les sources de diff permanent (tag RDS, `apply_method`, AMI). Mesuré : deux relances sans aucun
> changement.

**Q7. Pourquoi RDS est-il en Single-AZ dans les deux environnements ?**
> `multi_az = false` est fixé dans `terraform/database/main.tf` : une seule instance, deux fois moins chère
> qu'en Multi-AZ et plus rapide à démarrer et à arrêter. Le passage de Multi-AZ à Single-AZ est un
> `modify-db-instance` en ligne (pas de remplacement) que `tf_apply` accepte, car ce n'est pas un `delete`.

**Q8. Comment évitez-vous de détruire la base par erreur ?**
> Quatre barrières :
> 1. un state séparé (le destroy de la session ne la voit pas) ;
> 2. `deletion_protection = true` ;
> 3. `skip_final_snapshot = false` avec un `final_snapshot_identifier` ;
> 4. `lab.sh` refuse **toute** suppression ou remplacement planifié dans la couche database.

**Q9 (piège). Le mot de passe est `sensitive`. Il est donc protégé ?**
> Non : `sensitive` le masque **à l'affichage** (plan, output), mais il est en clair dans le state JSON.
> La protection réelle, c'est l'accès au bucket (privé, chiffré, TLS) ; c'est la faiblesse T1.

**Q10 (piège). Pourquoi la route NAT est-elle dans la session alors que la table de routage est dans la
foundation ?**
> Le NAT est facturé à l'heure, donc il vit dans la session, et sa route aussi : on ne peut pas router vers un
> NAT qui n'existe pas. Les tables sont persistantes (gratuites) et sans route inline. Si la table avait des
> routes inline, chaque `apply` de la foundation **supprimerait** la route ajoutée par la session. C'est
> pourquoi toutes les routes et règles de SG sont des ressources séparées.

**Q11 (piège). L'ALB n'est pas dans Terraform. Comment le détruisez-vous ?**
> Il appartient à l'AWS Load Balancer Controller. `cleanup.sh` supprime l'Ingress, attend que le controller
> ait supprimé l'ALB et ses target groups (vérification AWS), supprime les namespaces (volumes EBS), **puis
> seulement** lance `terraform destroy`. Dans l'ordre inverse, le cluster disparaîtrait avant le controller et
> l'ALB resterait facturé, en bloquant la suppression du VPC. `final_checks` vérifie qu'aucun ALB `aulara*` ne
> subsiste.

**Q12. Si vous deviez industrialiser ce Terraform ?**
> - CI IaC : `fmt`, `validate`, tflint, checkov, `plan` commenté sur les PR.
> - Modules internes.
> - IRSA et Pod Identity, des rôles par composant.
> - Secrets Manager pour RDS.
> - Versions d'add-ons épinglées.
> - Détection de dérive planifiée.
> - Un NAT par AZ.
> - Comptes séparés par environnement (AWS Organizations).
