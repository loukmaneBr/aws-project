# Aulara sur AWS — Architecture applicative et infrastructure

> **Public** : soutenance, révision et maintenance.
>
> **Périmètre** : tout ce qui tourne réellement dans le compte AWS Academy Learner Lab (us-east-1), tel que
> décrit par le code de ce dépôt (`terraform/`, `deploy/k8s/`, `scripts/aws/`, `jenkins/`, `Jenkinsfile`).
>
> **Documents liés** :
> - [SCRIPTS_GUIDE.md](SCRIPTS_GUIDE.md) — automatisation ;
> - [JENKINS_GUIDE.md](JENKINS_GUIDE.md) — CI/CD ;
> - [TERRAFORM_GUIDE.md](TERRAFORM_GUIDE.md) — Infrastructure as Code ;
> - schéma : [`docs/architecture/aulara-aws-infrastructure.svg`](../architecture/aulara-aws-infrastructure.svg).

**Légende des statuts utilisée dans tout le document**

| Symbole | Signification |
|---|---|
| ✅ **Implémenté et testé** | Exécuté de bout en bout dans le Learner Lab avec un résultat observé : `LAB-RESULT: OK`, `lab.sh check` vert. |
| 🟨 **Implémenté, non testé sur AWS** | Le code existe, mais il n'a été exécuté qu'en local (kind) ou pas du tout sur AWS. |
| 🔭 **Amélioration future** | Non implémenté ; identifié comme une piste. |

---

## Table des matières

1. [Vue d'ensemble](#1-vue-densemble)
2. [Contraintes qui ont façonné l'architecture](#2-contraintes-qui-ont-façonné-larchitecture)
3. [Environnements DEV et DEMO](#3-environnements-dev-et-demo)
4. [Réseau (VPC, sous-réseaux, NAT, endpoints)](#4-réseau)
5. [Security groups et isolation](#5-security-groups-et-isolation)
6. [Amazon EKS (control plane, nœuds, add-ons)](#6-amazon-eks)
7. [Exposition publique : ALB, ACM, DNS Namecheap](#7-exposition-publique--alb-acm-dns-namecheap)
8. [Microservices et architecture applicative](#8-microservices-et-architecture-applicative)
9. [Bases de données (RDS PostgreSQL, MongoDB)](#9-bases-de-données)
10. [Messagerie (RabbitMQ) et cache (Redis)](#10-messagerie-et-cache)
11. [Stockage persistant (ECR, S3, DynamoDB, SSM)](#11-stockage-persistant)
12. [Sécurité de bout en bout](#12-sécurité-de-bout-en-bout)
13. [Observabilité, alertes et remédiation](#13-observabilité-alertes-et-remédiation)
14. [Haute disponibilité et scalabilité](#14-haute-disponibilité-et-scalabilité)
15. [Sauvegarde et reprise après sinistre](#15-sauvegarde-et-reprise-après-sinistre)
16. [Flux de requêtes et de données](#16-flux-de-requêtes-et-de-données)
17. [Scénarios de panne](#17-scénarios-de-panne)
18. [Coûts](#18-coûts)
19. [Problèmes réels rencontrés pendant le déploiement](#19-problèmes-réels-rencontrés-pendant-le-déploiement)
20. [Faiblesses connues et risques non résolus](#20-faiblesses-connues-et-risques-non-résolus)
21. [Implémenté / testé / futur — synthèse](#21-implémenté--testé--futur--synthèse)
22. [Questions probables du jury et réponses modèles](#22-questions-probables-du-jury-et-réponses-modèles)

---

## 1. Vue d'ensemble

Aulara est une plateforme de gestion de tutorat multi-organisation (multi-tenant). Le dépôt déploie :

- **8 microservices Spring Boot (JDK 25)** : `api-gateway`, `organization-service`, `user-service`,
  `course-service`, `session-service`, `subscription-service`, `payment-service`, `notification-service` ;
- **1 frontend React** servi par nginx (`aulara-frontend`) ;
- **des data stores** : PostgreSQL 17 managé (Amazon RDS, 6 bases), MongoDB 7, Redis 7 et RabbitMQ 3 dans le
  cluster ;
- **une chaîne CI/CD Jenkins** (une instance EC2 privée) qui construit, teste, scanne, pousse vers ECR et
  déploie sur EKS ;
- **une observabilité** : Prometheus, Grafana et Alertmanager (kube-prometheus-stack), plus CloudWatch
  (Container Insights, alarmes et une Lambda de remédiation) en DEMO.

```mermaid
flowchart TB
  user([Navigateur]) -->|HTTPS app.aulara.study| dns[Namecheap DNS<br/>CNAME -> ALB]
  dns --> alb

  subgraph AWS["Compte AWS Academy — us-east-1"]
    subgraph VPC["VPC 10.0.0.0/16 (foundation, persistant)"]
      subgraph PUB["Sous-réseaux publics 10.0.1.0/24 · 10.0.2.0/24"]
        alb[ALB internet-facing<br/>créé par AWS LB Controller]
        nat[NAT Gateway AZ b<br/>session]
      end
      subgraph APP["Sous-réseaux app 10.0.11.0/24 · 10.0.12.0/24 (privés)"]
        subgraph EKS["EKS 'aulara' 1.37 — nœuds t3.large"]
          fe[frontend nginx]
          gw[api-gateway]
          svc[7 microservices]
          ds[(MongoDB · Redis · RabbitMQ<br/>StatefulSets + EBS gp3)]
          mon[Prometheus · Grafana]
        end
        jenkins[Jenkins EC2 t3.medium<br/>aucune règle entrante]
      end
      subgraph DB["Sous-réseaux db 10.0.21.0/24 · 10.0.22.0/24 (sans route Internet)"]
        rds[(RDS PostgreSQL 17<br/>db.t4g.small · TLS forcé)]
      end
      s3ep[Gateway endpoints<br/>S3 + DynamoDB]
    end
    ecr[(ECR — 9 dépôts)]
    s3[(S3 tfstate + backups)]
    ddb[(DynamoDB audit / incidents)]
    ssm[(SSM Parameter Store)]
    acm[ACM certificat]
    cw[CloudWatch + SNS + Lambda]
  end

  alb -->|/api| gw
  alb -->|/| fe
  gw --> svc
  svc --> ds
  svc -->|5432 TLS| rds
  APP -->|0.0.0.0/0| nat
  APP --> s3ep --> s3
  s3ep --> ddb
  jenkins -->|push| ecr
  jenkins -->|kubectl 443| EKS
  EKS -->|pull| ecr
  alb -.-> acm
  github([GitHub privé]) <-.->|pollSCM sortant| jenkins
```

**Idée directrice** : séparer ce qui est **persistant et gratuit** (ou presque) de ce qui est **facturé à
l'heure**. L'environnement facturé à l'heure (EKS, nœuds, NAT, ALB, Jenkins) est créé au début de chaque
session de lab et détruit à la fin. Les données qui doivent survivre sont soit dans RDS (arrêté entre les
sessions), soit sauvegardées dans S3 puis restaurées au démarrage suivant.

---

## 2. Contraintes qui ont façonné l'architecture

Presque toutes les décisions découlent de contraintes concrètes du **AWS Academy Learner Lab**. Le jury doit
comprendre que certaines « bonnes pratiques » standard ont été **impossibles**, et non oubliées.

| Contrainte observée | Conséquence architecturale |
|---|---|
| **Création de rôles IAM interdite** : seuls `LabRole` et `LabInstanceProfile` existent. | Le cluster EKS, les nœuds, la Lambda et Jenkins utilisent tous `LabRole`. Pas d'IRSA ni d'EKS Pod Identity : les pods qui appellent AWS (ALB controller, audit DynamoDB) passent par le rôle du nœud via IMDSv2 (hop limit 2). |
| **Une seule access entry EKS par rôle IAM** et `LabRole` doit être de type `EC2_LINUX` pour les nœuds. | Jenkins, qui tourne aussi en `LabRole`, ne peut pas être administrateur Kubernetes par IAM : il utilise le token d'un ServiceAccount stocké dans SSM (§6.4). |
| **Une SCP refuse `s3:GetBucketObjectLockConfiguration`.** | Le provider Terraform AWS lit toujours cette configuration lors de la gestion d'un `aws_s3_bucket` : les deux buckets S3 sont créés par le script CLI `scripts/aws/bootstrap-buckets.sh`. |
| **Session de ~4 h**, crédit total limité (~50 $). | Couche « session » éphémère, couche « foundation » persistante et gratuite, RDS arrêté entre les sessions. |
| **CloudShell** : une session inactive se ferme après ~20 min sans frappe clavier, tous les processus meurent et `/tmp` est vidé. | `lab.sh` se détache (`setsid nohup`), est idempotent, et supprime les verrous Terraform orphelins ; `terraform init` est relancé à chaque fois. |
| **Zone `use1-az3` non supportée par le control plane EKS.** | Les AZ du VPC sont fixées à `us-east-1a` / `us-east-1b` (`terraform/foundation/variables.tf`). |
| **EKS, l'ALB et le DB subnet group exigent des sous-réseaux dans deux AZ.** | **Une seule AZ de travail** : nœuds, Jenkins, NAT et RDS tournent tous dans `us-east-1b` (`workload_az` dans `terraform/session`, `db_availability_zone` dans `terraform/database`), l'AZ où `aulara-db` existait déjà (choisir 1a aurait remplacé l'instance). `us-east-1a` ne contient que les sous-réseaux exigés par AWS ; rien des nôtres n'y tourne. |
| **Pas de Route 53** : le domaine `aulara.study` est chez Namecheap. | Certificat ACM validé par des CNAME ajoutés à la main ; le CNAME `app` vers l'ALB doit être mis à jour à chaque session (le nom DNS de l'ALB change). |
| **Ressources du lab à ne jamais toucher** : `MainMonitoringFunction`, `ModLabRole`, `RoleCreationFunction`, `Redshift*`. | Toutes les vérifications et suppressions filtrent sur le tag `Project=aulara` ou sur des noms `aulara-*`. |

---

## 3. Environnements DEV et DEMO

Un **seul code** et deux fichiers de variables : `terraform/environments/dev.tfvars` et `demo.tfvars`. Ils
**partagent le même state de session** : un seul environnement peut tourner à la fois, et `lab.sh up` refuse
d'en démarrer un second (garde « a dev session is running »).

| Paramètre | DEV (entraînement) | DEMO (soutenance) | Pourquoi |
|---|---|---|---|
| Nœuds EKS t3.large | 2 (max 2) | 3 (max 4) | DEMO doit survivre à la perte d'un nœud (§14). |
| Réplicas frontend / gateway / user-service | 1 | 2 (+ PDB, spreading) | Chemin critique de la requête redondé en DEMO. |
| HPA gateway (min / max) | 1 / 5 | 2 / 5 | — |
| Redis | 1 instance | 1 instance protégée par mot de passe (component `redis-auth`) | Révocations JWT : fail-closed, donc Redis est critique. |
| RabbitMQ | 1 broker | 1 broker | Un cluster RabbitMQ coûterait de la RAM (§10). |
| RDS | Single-AZ | Single-AZ | Une seule instance, arrêtée entre les sessions. |
| Container Insights (add-on CloudWatch) | non | oui (`monitorAllServices=false`) | Coût d'ingestion ; utile pour la soutenance. |
| Alarmes CloudWatch → SNS → Lambda | non | oui | — |
| Logs du control plane EKS | aucun | `api`, `audit` | 0,50 $/Go ingéré. |
| Overlay Kustomize | `eks-dev` | `eks-demo` | — |
| Coût cible pour 4 h (commentaire tfvars) | ≤ 2,50 $ (≈ 2,10 $) | ≤ 5 $ (≈ 3,15 $) | — |

**Statut** :
- ✅ DEMO : `up` depuis zéro, `check`, `up` relancé deux fois (aucun changement), `down` deux fois.
- 🟨 DEV : jamais exécuté de bout en bout sur AWS dans cette série de tests.

**Alternative écartée** : deux comptes ou deux workspaces Terraform. Avec un seul compte de lab et un budget
limité, faire tourner DEV et DEMO en parallèle doublerait la facture sans bénéfice. Les workspaces
compliqueraient aussi les scripts (le nom du state dépendrait du workspace) sans résoudre la contrainte : un
seul cluster `aulara` peut exister, car le nom est fixe.

---

## 4. Réseau

### 4.1 Ce qui existe (`terraform/foundation/network.tf`, `terraform/session/network.tf`)

| Ressource | CIDR / détail | Couche | Rôle |
|---|---|---|---|
| `aws_vpc.main` | `10.0.0.0/16`, DNS activé | foundation | Réseau isolé du projet. |
| `aws_subnet.public[0..1]` | `10.0.1.0/24`, `10.0.2.0/24` | foundation | ALB et NAT Gateway ; tag `kubernetes.io/role/elb=1` pour l'ALB controller. |
| `aws_subnet.app[0..1]` | `10.0.11.0/24`, `10.0.12.0/24` | foundation | Nœuds EKS, pods (VPC CNI : un pod = une IP du VPC), ENI du control plane, Jenkins. |
| `aws_subnet.db[0..1]` | `10.0.21.0/24`, `10.0.22.0/24` | foundation | RDS uniquement ; **aucune route vers Internet**. |
| `aws_internet_gateway.main` | — | foundation | Sortie des sous-réseaux publics. |
| `aws_route_table.public/app/db` | routes en ressources séparées | foundation | La route `0.0.0.0/0` de `app` est ajoutée par la couche session. |
| `aws_vpc_endpoint.s3` et `.dynamodb` | type Gateway (gratuit) | foundation | ECR stocke ses couches dans S3 : les pulls d'images, les sauvegardes et l'audit DynamoDB ne passent pas par le NAT. |
| `aws_eip.nat` + `aws_nat_gateway.main` | 1 NAT dans l'AZ b (`workload_az`) | **session** | Sortie Internet des sous-réseaux privés (GitHub, Docker Hub, Maven, npm…). |
| `aws_route.app_default[0..1]` | `0.0.0.0/0 → NAT` | **session** | Détruite avec la session. |

### 4.2 Pourquoi un seul NAT Gateway

Comparatif tiré de `docs/AWS_ARCHITECTURE.md` §2.2 (prix us-east-1) :

| Option | Coût pour 4 h | Avantage | Inconvénient |
|---|---|---|---|
| **A. 1 NAT (AZ b, l'AZ de travail) — retenue** | ≈ 0,18 $ + données | Nœuds privés ; une seule ressource à créer et détruire ; aucun trafic inter-AZ | **SPOF de la sortie Internet**, dans la même AZ que tout le reste |
| B. 1 NAT par AZ | ≈ 0,36 $ | Sortie indépendante par AZ | Coût doublé, inutile quand tout tourne dans une seule AZ |
| C. Nœuds publics (`network_mode = "public-nodes"`) | ≈ 3 × 0,02 $ | Pas de NAT | Nœuds avec IP publique ; isolation plus faible (conservé comme **repli** si le lab refusait le NAT) |
| D. Interface endpoints uniquement | ≈ 0,48 $ + données | Aucune sortie Internet | Plus cher que le NAT, et GitHub, Docker Hub, npm restent injoignables |

**Conséquence assumée** : si le NAT tombe, plus aucune sortie Internet (une panne de l'AZ b, elle, arrête toute
l'application, puisque tout y tourne). Les pods déjà démarrés continuent
de servir (ALB → pods, pods → RDS, pods → S3/DynamoDB via les endpoints), mais **aucun nouveau pull d'image
n'est possible** : l'API ECR (authentification, manifests) et ECR Public passent par Internet ; seules les
couches, servies depuis S3, empruntent le gateway endpoint. Un pod replanifié sur un nœud qui n'a pas déjà
l'image en cache restera donc en `ImagePullBackOff`. Les data stores utilisent ECR Public
(`public.ecr.aws/docker/library/...`) pour éviter la limite de pull anonyme de Docker Hub derrière une IP NAT
unique. Les builds Jenkins (Maven, npm, GitHub) sont eux aussi bloqués.

### 4.3 Pourquoi trois niveaux de sous-réseaux

- **Public** : uniquement ce qui doit recevoir du trafic Internet (ALB) ou en émettre pour les autres (NAT).
- **App (privé)** : rien n'y est joignable depuis Internet ; la sortie passe par le NAT.
- **DB (isolé)** : pas même de sortie Internet. RDS n'a besoin de rien à l'extérieur ; un attaquant qui
  compromettrait l'instance ne pourrait pas exfiltrer de données vers Internet par ce chemin.

**Taille des /24** : 251 IP utilisables par sous-réseau app. Avec le VPC CNI, chaque pod consomme une IP du
VPC ; avec ~40 à 50 pods en DEMO, la marge est confortable (voir `docs/AWS_ARCHITECTURE.md` §8.4).

---

## 5. Security groups et isolation

Défini dans `terraform/foundation/security.tf`. Les règles sont des **ressources séparées**
(`aws_vpc_security_group_ingress_rule` / `egress_rule`) et jamais des blocs inline : on évite ainsi qu'un
`apply` supprime une règle ajoutée par une autre couche (la couche session ajoute `api_from_jenkins`).

| Security group | Entrant | Sortant | Attaché à |
|---|---|---|---|
| `aulara-nodes` | tout depuis lui-même (`nodes_self`) | tout | nœuds EKS (avec le SG de cluster créé par EKS) |
| `aulara-rds` | **TCP 5432 depuis `aulara-nodes` uniquement** | — | RDS |
| `aulara-jenkins` | **aucune règle** | tout | Jenkins EC2 |
| SG de cluster EKS (créé par AWS) | lui-même + **TCP 443 depuis `aulara-jenkins`** (`api_from_jenkins`, couche session) | tout | control plane et nœuds |

**Points à défendre** :
- RDS n'accepte que des connexions venant des nœuds, sur 5432, et `rds.force_ssl=1` impose TLS.
- Jenkins n'a **aucun port ouvert** : son UI est atteinte par **SSM Session Manager port forwarding**, et le
  conteneur écoute sur `127.0.0.1:8080`. Il n'y a ni SSH, ni bastion, ni IP publique.
- L'ALB reçoit 80/443 depuis Internet. Ses SG sont gérés par l'AWS Load Balancer Controller, qui ajoute les
  règles nécessaires vers les pods (mode IP target).

**Faiblesses** (voir aussi §20) :
- **Aucune NetworkPolicy Kubernetes** (`vpc_cni_network_policy = false`) : à l'intérieur du cluster, tout
  pod peut parler à tout pod (par exemple le frontend à RabbitMQ).
- Le SG des nœuds autorise **toute** sortie.

---

## 6. Amazon EKS

### 6.1 Control plane (`terraform/session/eks.tf`, `aws_eks_cluster.main`)

| Réglage | Valeur | Justification |
|---|---|---|
| Nom / version | `aulara` / `1.37` | Version confirmée en *standard support* dans le compte. |
| `upgrade_policy.support_type` | `STANDARD` | Ne jamais payer l'*extended support* (0,60 $/h au lieu de 0,10 $/h) par accident. |
| ENI du control plane | sous-réseaux **app** | — |
| Endpoint privé | activé | Nœuds et Jenkins parlent à l'API dans le VPC. |
| Endpoint public | activé, `public_access_cidrs = var.endpoint_public_access_cidrs` (par défaut `0.0.0.0/0`) | CloudShell n'est pas dans le VPC ; il lui faut l'endpoint public. Toujours authentifié par IAM et TLS. |
| `authentication_mode` | `API` | Access entries EKS (plus de ConfigMap `aws-auth`). |
| Logs control plane | DEV : aucun ; DEMO : `api`, `audit` | Groupe `/aws/eks/aulara/cluster`, rétention courte, géré par Terraform. |

**Pourquoi EKS plutôt que…**

| Alternative | Pourquoi pas |
|---|---|
| ECS Fargate | Pas de Kubernetes, alors que le projet exige Kustomize, HPA, PDB, StatefulSets et Prometheus Operator. Fargate demande aussi un rôle d'exécution de tâche (création de rôle interdite, mais `LabRole` pourrait servir). |
| k3s / kubeadm sur EC2 | Control plane à opérer soi-même (etcd, certificats, mises à jour) : plus de risque pour une démo et aucune valeur pédagogique ajoutée côté AWS. |
| Elastic Beanstalk / App Runner | Inadaptés à 9 conteneurs plus des data stores stateful. |
| EKS Auto Mode / Karpenter | Demandent des rôles IAM dédiés : impossible dans le lab. |

### 6.2 Nœuds (`aws_launch_template.nodes`, `aws_eks_node_group.main`)

- Node group géré `aulara-<env>`, AMI `AL2023_x86_64_STANDARD`, `ON_DEMAND`, **t3.large** (2 vCPU, 8 Gio).
- Launch template :
  - **IMDSv2 obligatoire** (`http_tokens = "required"`), **hop limit 2** pour que les pods puissent obtenir
    les identifiants du rôle du nœud (nécessaire sans IRSA) ;
  - disque gp3 de 20 Go **chiffré** ;
  - SG de cluster **et** `aulara-nodes` (EKS exige de lister explicitement le SG de cluster quand le launch
    template fixe des SG).
- `scaling_config` : `min = desired = node_count`, `max = max(node_count, node_max)` ;
  `update_config.max_unavailable = 1`.
- `lifecycle { ignore_changes = [scaling_config[0].desired_size] }` : le Cluster Autoscaler ou la Lambda de
  remédiation peuvent changer la taille pendant la session, et un `apply` ne doit pas la ramener en arrière.

**Pourquoi t3.large** : un microservice Spring Boot demande 512 Mi pour une limite de 900 Mi. Neuf
déploiements, plus les data stores et Prometheus, ne tiennent pas sur des t3.medium (4 Gio) sans éviction.
Le calcul des requests est détaillé dans `docs/AWS_ARCHITECTURE.md` §8.2. Les t3 sont en mode *unlimited* :
un dépassement de crédit CPU coûte 0,05 $ par vCPU-heure, ce qui est négligeable sur 4 h.

### 6.3 Add-ons gérés EKS

| Add-on | Rôle | Remarque |
|---|---|---|
| `vpc-cni` | IP du VPC pour chaque pod | NetworkPolicy désactivée (§20). |
| `kube-proxy`, `coredns` | Services et DNS internes | — |
| `aws-ebs-csi-driver` | Volumes EBS des StatefulSets (PVC) | StorageClass `gp3` créée par `deploy/k8s/components/eks/storageclass.yaml`. |
| `metrics-server` | Metrics API → HPA, `kubectl top` | Nécessite que les kubelets aient des certificats serveur (§19, problème « kubelet TLS »). |
| `amazon-cloudwatch-observability` | Container Insights | **DEMO uniquement**, `monitorAllServices=false` (§19, problème mongosh/OTel). |

### 6.4 Identité dans le cluster (point délicat)

```mermaid
flowchart LR
  subgraph IAM
    lab[LabRole]
  end
  lab -->|access entry EC2_LINUX| node[kubelets = system:node:*]
  lab -.->|même rôle, donc aussi 'nœud'| jk[Jenkins EC2]
  addons[install-cluster-addons.sh<br/>depuis CloudShell] -->|crée| sa[ServiceAccount<br/>kube-system/jenkins-deployer<br/>cluster-admin]
  sa -->|token| ssm[(SSM /aulara/jenkins/kube-token<br/>SecureString)]
  ssm --> jk
  jk -->|Bearer token| api[API EKS]
  cs[Identité CloudShell du lab] -->|bootstrap_cluster_creator_admin_permissions| api
```

- EKS n'autorise **qu'une access entry par principal IAM**. Pour que les kubelets s'authentifient comme
  `system:node:<nom>` (et obtiennent des certificats serveur signés), `LabRole` **doit** être de type
  `EC2_LINUX` (`aws_eks_access_entry.nodes`).
- Un bloc `moved { from = aws_eks_access_entry.admins["LabRole"] to = aws_eks_access_entry.nodes }` assure
  la migration des anciens states.
- L'utilisateur CloudShell est administrateur grâce à `bootstrap_cluster_creator_admin_permissions = true`.
- **Jenkins** utilise donc un **token de ServiceAccount** `jenkins-deployer` lié à `cluster-admin`. Ce token
  est créé à chaque nouveau cluster par `install-cluster-addons.sh` et écrit dans SSM (SecureString) ; Jenkins
  le lit avec `scripts/aws/jenkins-kubeconfig.sh`.
- **Faiblesse** : `cluster-admin` est excessif. Un Role limité au namespace `aulara` suffirait pour
  `set image` et `rollout`, mais `deploy-eks.sh` crée aussi le namespace et lit `kube-system`. 🔭 Futur :
  ClusterRole restreint.

---

## 7. Exposition publique : ALB, ACM, DNS Namecheap

### 7.1 ALB via l'AWS Load Balancer Controller

- Installé par Helm (`install-cluster-addons.sh`) dans `kube-system`, avec 1 réplica (DEV) ou 2 (DEMO), et
  surtout `keepTLSSecret=true` (§19).
- L'Ingress `deploy/k8s/components/eks/ingress.yaml` crée **un** ALB `aulara-alb` :
  - `scheme: internet-facing`, `target-type: ip` : l'ALB envoie directement aux IP des pods, sans saut
    NodePort ;
  - listeners 80 et 443, `ssl-redirect: "443"` (HTTP → 301 vers HTTPS) ;
  - politique TLS `ELBSecurityPolicy-TLS13-1-2-2021-06` (TLS 1.2 minimum, TLS 1.3 accepté) ;
  - `routing.http.drop_invalid_header_fields.enabled=true`, `idle_timeout` de 60 s et
    `deregistration_delay` de 30 s ;
  - routage : `/api` → `api-gateway:8080`, `/` → `frontend:80`.
- **Readiness gates** : le label de namespace `elbv2.k8s.aws/pod-readiness-gate-inject: enabled` fait qu'un
  nouveau pod n'est « Ready » que lorsque le target group le déclare sain. Combiné au `preStop sleep 20`, à
  `terminationGracePeriodSeconds: 45` et à `maxSurge 1 / maxUnavailable 0`, cela donne des rollouts sans
  erreur 5xx.

**Pourquoi un ALB plutôt que…**

| Alternative | Pourquoi pas |
|---|---|
| Service `LoadBalancer` (NLB/CLB) | Pas de routage par chemin, pas de terminaison TLS ACM en L7, un LB par Service. |
| nginx-ingress derrière un NLB | Un composant de plus à opérer ; le certificat devrait être dans le cluster (cert-manager) ou sur le NLB. |
| API Gateway + VPC Link | Plus complexe et plus cher pour un site web complet. |
| CloudFront | 🔭 Possible devant l'ALB (cache, WAF), mais inutile pour la démo. |

**Pourquoi l'ALB n'est pas dans Terraform** : il appartient au controller, qui le crée et le supprime à partir
de l'Ingress. Si Terraform le gérait aussi, il y aurait **deux propriétaires** pour une même ressource. La
conséquence est un ordre de destruction strict : supprimer l'Ingress et attendre que l'ALB disparaisse
**avant** `terraform destroy` (étape C7 de `cleanup.sh`). Sinon, l'ALB et ses ENI bloquent la suppression des
sous-réseaux et du VPC.

### 7.2 Certificat ACM et DNS

- `aws_acm_certificate.app` (`terraform/foundation/certificate.tf`) pour `app.aulara.study`, en RSA 2048,
  validation DNS, `create_before_destroy`. **Gratuit et persistant** : il survit aux sessions et se
  renouvelle tant que les CNAME de validation restent chez Namecheap.
- Les enregistrements à créer sont donnés par l'output `namecheap_certificate_validation_records`.
- **À chaque session**, le nom DNS de l'ALB change : `show-endpoint.sh` affiche le CNAME `app → <ALB>` à mettre
  à jour **manuellement** chez Namecheap (TTL 1 min).
- `deploy-eks.sh` avec `HTTPS=auto` (le mode utilisé par Jenkins) ne branche le listener 443 que si ACM
  répond `ISSUED`. Sinon, l'Ingress est rendu en HTTP seul, pour qu'un certificat en attente ne bloque pas le
  déploiement.

**Alternative** : Route 53 + `external-dns` automatiserait le CNAME. Écarté, car le domaine est chez
Namecheap : déléguer la zone coûterait 0,50 $/mois et changerait les NS du registrar. Avec le temps de
propagation, c'est un risque le jour de la soutenance. 🔭 Futur.

---

## 8. Microservices et architecture applicative

### 8.1 Découpage

| Service | Base | Responsabilité (résumé) |
|---|---|---|
| `api-gateway` | Redis (révocations, rate limiting) | Point d'entrée unique `/api`, validation JWT, révocation **fail-closed**, routage vers les services. |
| `organization-service` | `organization_db` (+ outbox), DynamoDB `aulara-audit` | Organisations (tenants), audit (miroir DynamoDB activé sur EKS). |
| `user-service` | `user_db`, Redis | Comptes, authentification, émission et révocation des JWT. |
| `course-service` | `course_db` | Cours et groupes. |
| `session-service` | `session_db` | Séances de tutorat. |
| `subscription-service` | `subscription_db` (+ outbox) | Abonnements et entitlements. |
| `payment-service` | `payment_db` (+ outbox) | Paiements et créances. |
| `notification-service` | MongoDB `notification_db` | Notifications et e-mails (consomme les événements). |
| `frontend` | — | React servi par nginx (`/healthz`). |

### 8.2 Choix structurants

- **Database per service** : six bases PostgreSQL logiques sur **une** instance RDS. L'isolation est logique,
  pas physique : c'est un compromis coût / isolation. Une instance par service multiplierait le coût par six.
- **Row-Level Security** : l'application se connecte avec le rôle `aulara_app` (`NOSUPERUSER NOBYPASSRLS`),
  créé par le Job `deploy/k8s/eks/db-init-job.yaml`. Une requête qui oublie le filtre tenant ne peut pas lire
  les données d'une autre organisation (`RLS_ENABLED=true`).
- **Transactional outbox** (bases `organization_db`, `payment_db`, `subscription_db`) : l'événement est écrit
  dans la même transaction que la donnée métier, puis publié sur RabbitMQ par un relais. Il n'y a pas de
  « double écriture » perdue si le broker est indisponible.
- **Consommateurs idempotents (inbox)** et **DLQ** `tutoring.events.dlq` (DLX `tutoring.events.dlx`) pour les
  messages en échec.
- **ShedLock** : les jobs planifiés ne s'exécutent que sur un réplica à la fois. `cleanup.sh` s'en sert aussi
  pour **geler** les jobs pendant l'arrêt (verrous tenus par `aulara-maintenance-freeze`).
- **Pas de Config Server ni d'Eureka sur Kubernetes** : la configuration est un ConfigMap
  (`configMapGenerator aulara-config`) monté dans `/config/`, et la découverte passe par le DNS des Services
  (`SPRING_CLOUD_CONFIG_ENABLED=false`, `EUREKA_CLIENT_ENABLED=false`, profil `k8s`). Les modules
  `config-server` et `discovery-server`, qui ne servaient qu'à docker-compose, ont été retirés du dépôt.

### 8.3 Kustomize : base, components, overlays

```mermaid
flowchart TB
  base[deploy/k8s/base<br/>namespace · datastores · backend · gateway · frontend · hpa · ConfigMaps]
  eks[component eks<br/>RDS au lieu de postgres · images ECR · Ingress ALB · gp3 · rollouts sans erreur]
  ha[component eks-demo-ha<br/>2 réplicas · PDB · spreading · tolérance 30 s]
  rs[component redis-auth<br/>Redis protégé par mot de passe]
  base --> dev[overlay eks-dev]
  eks --> dev
  base --> demo[overlay eks-demo]
  eks --> demo
  ha --> demo
  rs --> demo
```

- Le component `eks` **supprime** le StatefulSet et le Service `postgres`, ainsi que le ConfigMap
  `postgres-initdb` (`$patch: delete`), et injecte `POSTGRES_HOST=__POSTGRES_HOST__` : le **vrai nom DNS
  RDS**, sans alias ExternalName, pour que la vérification du nom d'hôte TLS fonctionne.
- Les placeholders `__ECR_REGISTRY__`, `__IMAGE_TAG__`, `__APP_DOMAIN__`, `__POSTGRES_HOST__` et
  `__ACM_CERT_ARN__` sont remplacés par `deploy-eks.sh` avec `sed`. Le script échoue s'il en reste un
  (« unfilled placeholders »).
- Le Secret `aulara-secrets` est généré à partir de `generated/secrets.env`, écrit au moment du déploiement
  (umask 077) et supprimé par un `trap EXIT`. Les valeurs de dev de `base/kustomization.yaml` sont
  **remplacées** (`behavior: replace`).

**Pourquoi Kustomize plutôt que Helm pour l'application** : la configuration est surtout une question de
variantes (dev, demo) à appliquer sur des manifests existants, et Kustomize est intégré à
`kubectl`. Helm est utilisé là où il apporte de la valeur : les charts tiers (ALB controller,
kube-prometheus-stack). En contrepartie, il n'y a ni historique de releases ni `helm rollback` pour
l'application ; le rollback passe par le tag d'image ([JENKINS_GUIDE.md](JENKINS_GUIDE.md)).

---

## 9. Bases de données

### 9.1 RDS PostgreSQL 17 (`terraform/database/main.tf`)

| Réglage | Valeur | Raison |
|---|---|---|
| Identifiant | `aulara-db` (`var.db_identifier`) | Restaurer depuis un snapshot avec le **même** identifiant garde le même nom DNS. |
| Classe | `db.t4g.small` (Graviton, 2 Gio) | Le moins cher qui supporte 6 bases et les pools Hikari de 6 services. |
| Stockage | gp3 20 Go, **chiffré**, autoscaling désactivé (`max_allocated_storage = 0`) | Maîtrise des coûts. |
| Réseau | sous-réseaux **db**, `publicly_accessible = false`, SG `aulara-rds` | — |
| AZ | `availability_zone = var.db_availability_zone` = **`us-east-1b`** | La même AZ que les nœuds, Jenkins et le NAT : aucun trafic inter-AZ. Changer cette valeur **remplacerait** l'instance. |
| Paramètres | `rds.force_ssl = 1` (`apply_method = "pending-reboot"`), `log_min_duration_statement = 1000` | TLS obligatoire ; requêtes lentes journalisées. |
| Mot de passe maître | `random_password.master` (32 caractères, spéciaux autorisés par RDS) | Stocké dans le **state chiffré** ; utilisé uniquement par le Job `db-init`. |
| Multi-AZ | `multi_az = false` dans les deux environnements | Une seule instance ; voir §14. |
| Sauvegardes | rétention `var.rds_backup_retention_days` (**1 jour**), fenêtre 03:00–03:30 UTC | Minimum pour garder le PITR ; voir faiblesses. |
| Protection | `deletion_protection`, `skip_final_snapshot = false`, `final_snapshot_identifier` | Pas de suppression accidentelle. |
| Monitoring | Performance Insights et Enhanced Monitoring désactivés | Coût. |
| `lifecycle` | `ignore_changes = [snapshot_identifier]` | Restauration hors Terraform (`rds-lifecycle.sh restore`). |
| Provider | `ignore_tags { keys = ["aulara:stopped-at"] }` | Tag écrit par `rds-lifecycle.sh stop` (§19). |

**Cycle de vie entre les sessions** : `lab.sh down` **arrête** l'instance (`rds-lifecycle.sh stop`). Seul le
stockage reste facturé (~0,08 $/jour en Single-AZ). AWS **redémarre automatiquement** une instance arrêtée
après 7 jours : `rds-lifecycle.sh ensure-stopped` la ré-arrête, et `status` affiche la date prévue de
redémarrage. Pour une pause de plus de 7 jours, il faut passer par `snapshot` / `delete-with-snapshot` puis
`restore`.

**Pourquoi RDS plutôt que PostgreSQL dans le cluster** : les données relationnelles sont le cœur métier.
Elles doivent survivre à la destruction du cluster **sans** sauvegarde et restauration à chaque session.
Arrêter RDS coûte presque rien, et RDS fournit en plus des sauvegardes automatiques et le chiffrement.

| Alternative | Pourquoi pas |
|---|---|
| PostgreSQL en StatefulSet + `pg_dump` à chaque session | Supporté par les scripts (mode kind/local), mais 6 dumps et restaurations à chaque session augmentent le risque et la durée. |
| Aurora PostgreSQL Serverless v2 | Minimum de 0,5 ACU facturé en continu ; pas de « stop » aussi simple ; plus cher pour ce volume. |
| `manage_master_user_password` (Secrets Manager) | 0,40 $/mois et rotation automatique, mais le secret doit alors être lu par Jenkins et le Job. Le `random_password` dans un state chiffré a été jugé suffisant ici (voir faiblesses). |

### 9.2 MongoDB (`notification_db`)

- StatefulSet `mongodb` à **1 réplica** (image `public.ecr.aws/docker/library/mongo:7`), PVC gp3,
  requests 256 Mi / 100 m.
- Il n'y a **pas de replica set**, même en DEMO : c'est un **SPOF** pour les notifications. Les autres
  services continuent de fonctionner sans lui (les événements restent dans RabbitMQ).
- Données détruites avec le cluster : elles sont **sauvegardées** (`mongodump`) par `cleanup.sh` et
  **restaurées** (`mongorestore --drop`) au `up` suivant.

**Pourquoi MongoDB pour les notifications** : documents hétérogènes (canaux, gabarits, payloads) et
historique en append-only, sans besoin transactionnel inter-entités. 🔭 DocumentDB serait l'équivalent managé,
mais il coûte au minimum une instance `db.t3.medium` en continu.

---

## 10. Messagerie et cache

### 10.1 RabbitMQ

- StatefulSet `rabbitmq` (`3-management-alpine`), exchange `tutoring.events`, DLX `tutoring.events.dlx` et
  DLQ `tutoring.events.dlq`.
- DEV et DEMO : **un seul broker**, avec des queues classiques durables.
- Pas de cluster RabbitMQ : la variante `eks-demo-mq` (3 membres, quorum queues), jamais déployée sur AWS,
  a été retirée du dépôt avec son script de migration. Le code applicatif garde l'interrupteur
  `AULARA_MESSAGING_QUEUE_TYPE` (`classic` par défaut). Une queue classique ne pouvant pas être redéclarée en
  quorum (`PRECONDITION_FAILED`), un futur cluster demanderait une migration des queues.
- Si le broker tombe, les outbox s'accumulent dans PostgreSQL (alerte `OutboxBacklogGrowing`) et sont publiées
  au retour du broker : **aucune perte**, seulement de la latence.

**Pourquoi RabbitMQ plutôt qu'Amazon SQS/SNS ou MSK** : le code applicatif utilise déjà AMQP (exchanges,
routing keys, DLX). Le porter vers SQS imposerait de réécrire la messagerie de 8 services. Amazon MQ for
RabbitMQ est une alternative managée (🔭), mais la plus petite instance (`mq.t3.micro`) ne fait pas de
cluster, et le broker serait facturé en continu, même hors session.

### 10.2 Redis

- **Usage critique** : stocker les révocations JWT (`aulara:jwt:blacklist:<jti>`,
  `aulara:user:deactivated:<userId>`). La gateway est **fail-closed** : si Redis est injoignable, les
  requêtes authentifiées sont refusées plutôt qu'acceptées sans contrôle.
- DEV et DEMO : **une instance unique** (StatefulSet `redis`, AOF sur PVC). En DEMO, le component `redis-auth`
  ajoute un mot de passe (`requirepass`, lu dans le Secret `aulara-secrets`) ; les applications le reçoivent
  par `SPRING_DATA_REDIS_PASSWORD`. `lab.sh check` vérifie qu'un client sans mot de passe est refusé
  (`NOAUTH`) et que le mot de passe du pod fonctionne (`PONG`).
- **Persistance entre les sessions** : `redis-state.sh` sauvegarde les clés de révocation avec leur expiration
  **absolue** (`PEXPIRETIME`) et les restaure avec `SET … PXAT … NX`. Un token révoqué reste révoqué
  exactement le temps restant, et un `down`/`up` ne « dé-révoque » rien.

**Pourquoi pas ElastiCache** : il serait facturé en continu (ou recréé à chaque session, comme dans le
cluster), et un Redis à 64 Mi dans le cluster suffit. 🔭 ElastiCache Serverless serait le choix en production.

---

## 11. Stockage persistant

| Ressource | Créée par | Contenu | Protection |
|---|---|---|---|
| `aulara-tfstate-<compte>` (S3) | `bootstrap-buckets.sh` | States `foundation/`, `database/`, `session/` + verrous `.tflock` | Versioning, SSE-S3, blocage de l'accès public, politique TLS-only, conservation de 10 versions non courantes pendant 30 j |
| `aulara-backups-<compte>` (S3) | `bootstrap-buckets.sh` | `backups/<stamp>/`, marqueurs `<stamp>.verified`, `incidents/` | Idem ; expiration `backups/` 30 j, `incidents/` 90 j |
| 9 dépôts ECR `aulara-<svc>` | Terraform foundation | Images applicatives (tag `src-<hash>`) | Scan on push, AES256, lifecycle : non tagguées supprimées après 1 jour, 5 images tagguées gardées |
| DynamoDB `aulara-audit` | Terraform foundation | Miroir d'audit (pk `ORG#<id>`, sk `<instant>#<uuid>`) | On-demand, SSE |
| DynamoDB `aulara-incidents` | Terraform foundation | Incidents enregistrés par la Lambda | On-demand, SSE |
| SSM `/aulara/<env>/AULARA_*` | `ssm-secrets-from-env.sh` | Secrets applicatifs (SecureString) | KMS (clé gérée AWS), tier standard gratuit |
| SSM `/aulara/jenkins/*` | user-data / `install-cluster-addons.sh` / manuel | `admin-password`, `github-token`, `kube-token` | SecureString |

**Pourquoi SSM Parameter Store plutôt que Secrets Manager** : gratuit (tier standard), au lieu de 0,40 $ par
secret et par mois. La rotation automatique n'est pas nécessaire dans ce contexte. 🔭 Avec External Secrets
Operator, les pods liraient directement SSM au lieu de passer par un Secret Kubernetes généré au déploiement.

---

## 12. Sécurité de bout en bout

```mermaid
flowchart LR
  A[Internet] -->|TLS 1.2+/1.3 ACM| B[ALB<br/>headers invalides rejetés]
  B -->|HTTP intra-VPC| C[api-gateway<br/>JWT + révocation Redis fail-closed<br/>rate limiting]
  C --> D[services<br/>RBAC capabilities · RLS tenant]
  D -->|TLS sslmode=require| E[(RDS<br/>force_ssl · chiffré · privé)]
  D --> F[(MongoDB / Redis AUTH en DEMO / RabbitMQ)]
```

| Couche | Mesure implémentée | Statut |
|---|---|---|
| Bord | HTTPS ACM, redirection 80→443, politique TLS 1.3/1.2, `drop_invalid_header_fields` | ✅ |
| Réseau | Nœuds et Jenkins privés, RDS isolé (pas de route Internet), SG au moindre privilège pour RDS et Jenkins | ✅ |
| Accès admin | Jenkins sans port entrant (SSM port forwarding), EKS via IAM | ✅ |
| Identité | IMDSv2 obligatoire (nœuds et Jenkins) | ✅ |
| Données au repos | RDS, EBS (nœuds, Jenkins, PVC gp3), S3 SSE-S3, DynamoDB SSE, ECR AES256 | ✅ |
| Données en transit | ALB TLS, RDS TLS forcé, politique S3 `aws:SecureTransport` | ✅ (le trafic intra-cluster est en clair) |
| Secrets | SSM SecureString, jamais affichés (`set +x`, fichiers en mode 600, `file://` pour `put-parameter`) | ✅ |
| Application | JWT, révocation fail-closed, RLS PostgreSQL, rôle `aulara_app` sans `BYPASSRLS`, `TRUSTED_PROXY_COUNT=1` pour la vraie IP client | ✅ |
| Supply chain | `trivy fs` (CRITICAL corrigeables, bloquant), `gitleaks` (bloquant), `trivy image` (non bloquant), scan ECR on push | ✅ |
| Traçabilité | Logs `api`/`audit` du control plane (DEMO), audit applicatif miroir DynamoDB | ✅ DEMO |

**Ce qui manque**, sans le masquer : voir §20. En particulier : pas de NetworkPolicy, `.env.prod`
suivi dans git (et `.env` dans l'historique), conteneurs applicatifs en root, endpoint EKS public ouvert à `0.0.0.0/0`, Jenkins
`cluster-admin`, pas de WAF.

---

## 13. Observabilité, alertes et remédiation

### 13.1 Prometheus / Grafana / Alertmanager (DEV et DEMO)

- Installé par `install-cluster-addons.sh` : chart `kube-prometheus-stack` avec
  `deploy/k8s/monitoring/eks-values.yaml` (rétention **24 h**, volume gp3 de 10 Gi), puis
  `kubectl apply -k deploy/k8s/monitoring` (ServiceMonitor, PrometheusRule, dashboard Grafana).
- Règles (`deploy/k8s/monitoring/prometheusrule.yaml`) :
  - disponibilité et erreurs : `ServiceDown`, `HighHttpErrorRate`, `DbPoolSaturated` ;
  - outbox : `OutboxOldestAgeHigh`, `OutboxBacklogGrowing`, `OutboxEventsParkedFailed` ;
  - jobs et messages : `NightlyJobMissed`, `JobFailing`, `DuplicateDeliveryStorm`.
- **Grafana reste privé** (décision explicite) : `kubectl -n monitoring port-forward
  svc/kube-prometheus-stack-grafana 3000:80`.
- ✅ `lab.sh check` interroge l'API Prometheus via le proxy de l'API server : toutes les cibles sont `up` et
  aucune alerte ne se déclenche (hors `Watchdog`).
- **Limite** : Alertmanager n'a aucun récepteur configuré vers l'extérieur. Les alertes Prometheus restent
  visibles dans l'UI, mais ne notifient personne. 🔭 Futur : relier Alertmanager à SNS.

### 13.2 CloudWatch (DEMO)

- Container Insights (add-on `amazon-cloudwatch-observability`, `monitorAllServices=false`).
- Alarmes (`terraform/session/monitoring.tf`) : CPU des nœuds > 75 %, CPU RDS > 80 %, connexions RDS > 150.
  Toutes envoient vers SNS `aulara-alerts`.

### 13.3 SNS → Lambda de remédiation (`terraform/foundation/alerting.tf`)

```mermaid
sequenceDiagram
  participant CW as Alarme CloudWatch
  participant SNS as SNS aulara-alerts
  participant L as Lambda aulara-remediation
  participant D as DynamoDB aulara-incidents
  participant S3 as S3 incidents/
  participant EKS as Node group
  CW->>SNS: état ALARM
  SNS->>L: invoke
  L->>D: enregistre l'incident
  L->>S3: rapport JSON
  alt REMEDIATION_ENABLED=true et cooldown de 30 min écoulé
    L->>EKS: desired_size +1 (borné par MAX_NODES)
  end
```

- Python 3.13, rôle `LabRole`, 128 Mo, timeout 30 s.
- **Remédiation désactivée par défaut** (`remediation_enabled = false`) : elle ne doit jamais entrer en
  concurrence avec le Cluster Autoscaler (lui aussi désactivé par défaut).
- 🟨 Le chemin « enregistrement » est déployé et câblé, mais aucun déclenchement réel d'alarme n'a été
  documenté pendant les tests de cette série.

---

## 14. Haute disponibilité et scalabilité

### 14.1 Ce qui est redondé en DEMO

| Composant | Mécanisme | Perte tolérée |
|---|---|---|
| Nœuds | 3 × t3.large, tous dans `us-east-1b`, `max_unavailable = 1` | 1 nœud (capacité calculée dans `docs/AWS_ARCHITECTURE.md` §8.3) |
| Pods stateless du chemin critique | 2 réplicas (frontend, gateway, user-service), PDB, `topologySpreadConstraints` **ScheduleAnyway** (zone puis hôte), tolérance `unreachable`/`not-ready` de **30 s** au lieu de 300 s | 1 pod / 1 nœud |
| Redis | 1 pod, AOF sur PVC, redémarré par le StatefulSet | aucune (requêtes authentifiées refusées pendant le redémarrage) |
| RDS | Single-AZ ; AWS redémarre l'instance, restauration possible depuis un snapshot | aucune (base indisponible pendant l'incident) |
| ALB | Sous-réseaux dans 2 AZ (exigence AWS), cibles dans l'AZ b | — (les cibles sont toutes dans l'AZ b) |
| Control plane EKS | Géré par AWS, multi-AZ | — |

**Ce qui reste un SPOF même en DEMO** :
- NAT Gateway (sortie Internet) ;
- MongoDB (1 pod) ;
- RabbitMQ (1 broker) ;
- les services à 1 réplica (organization, course, session, subscription, payment, notification) ;
- Jenkins (une instance) ;
- le CNAME manuel chez Namecheap.

**Pourquoi un spreading « soft » (ScheduleAnyway, preferred)** : une contrainte dure (`DoNotSchedule`) pourrait
empêcher la replanification après la perte d'un nœud, ce qui est pire que d'avoir deux réplicas sur le même
nœud. Avec tous les nœuds dans une seule AZ, la contrainte de zone est toujours satisfaite ; c'est
l'anti-affinité par hôte qui répartit les réplicas. Elle est conservée pour qu'une seconde AZ ne demande
aucun changement de manifeste.

### 14.2 Scalabilité

- **HPA** sur `api-gateway` : CPU 70 %, min 1 (DEV) ou 2 (DEMO), max 5. La request CPU de la gateway est
  fixée à 250m pour que les 70 % aient un sens.
- **Nœuds** : taille fixe par défaut. Cluster Autoscaler optionnel (`CLUSTER_AUTOSCALER=1` et
  `enable_cluster_autoscaler = true`, 🟨 non testé sur AWS) ou remédiation Lambda (+1 nœud, borné à
  `node_max`).
- **Limite réelle** : les autres services ne sont pas autoscalés, et RDS `db.t4g.small` (connexions,
  mémoire) devient le goulot avant les pods. 🔭 RDS Proxy, réplicas de lecture, HPA sur les services métier.

---

## 15. Sauvegarde et reprise après sinistre

### 15.1 Quoi, où, comment

| Donnée | Survit à `down` ? | Protection |
|---|---|---|
| PostgreSQL (6 bases) | **Oui** (RDS arrêté) | Sauvegardes automatiques RDS (1 jour), snapshot manuel possible (`RDS_SNAPSHOT=1` ou `rds-lifecycle.sh snapshot`), snapshot final à la suppression |
| MongoDB `notification_db` | Non (PVC supprimé) | `mongodump` vers S3, puis `mongorestore` au `up` |
| Révocations JWT Redis | Non | `redis-state.sh` (TSV avec expirations absolues) |
| DLQ RabbitMQ | Non | Export JSON via l'API de management (les messages restent dans la queue), republiés vers la DLX à la restauration |
| Images | Oui (ECR) | Lifecycle : 5 images tagguées |
| Infra | Oui (state S3 versionné) | 10 versions précédentes pendant 30 j |

Format d'une sauvegarde : `s3://aulara-backups-<compte>/backups/<stamp>/` contenant
`notification_db.archive`, `redis-revocations.tsv`, `rabbitmq-dlq.json`, `counts.txt`, `postgres-on-rds.txt`
et `SHA256SUMS`, plus un objet **`<stamp>.verified`** écrit **uniquement après** une vérification complète.

### 15.2 Vérification (pourquoi c'est sérieux)

`verify-backup.sh` :
- contrôle les sommes SHA-256 ;
- fait une **vraie restauration test** de l'archive Mongo dans une base temporaire `aulara_backup_verify` et
  compare le nombre de documents avec `counts.txt` ;
- valide le format TSV de Redis ;
- vérifie que le JSON de la DLQ contient au moins autant de messages que la queue en avait à l'export ;
- compare la copie S3 et la copie locale (tailles et noms).

`lab.sh up` ne restaure **que la dernière sauvegarde marquée `.verified`**.

### 15.3 RPO / RTO réalistes

| Scénario | RPO | RTO |
|---|---|---|
| Fin de session normale (`down` → `up`) | 0 (drain et sauvegarde après arrêt du trafic) | ≈ 24 min (`up` complet mesuré) |
| Perte d'un pod ou d'un nœud (DEMO) | 0 | secondes à ~1 min |
| Panne de l'instance RDS (Single-AZ) | 0 (stockage EBS conservé) | quelques minutes (redémarrage) à 10–20 min (restore snapshot) |
| Corruption logique PostgreSQL | jusqu'à la dernière sauvegarde automatique (PITR sur 1 jour) | 10 à 20 min (restore snapshot) |
| Perte de la session sans `down` (lab expiré brutalement) | Mongo, Redis et DLQ **depuis la dernière sauvegarde** ; PostgreSQL : 0 | `up` + restauration |
| Perte de la région us-east-1 | **Non couvert** (pas de copie inter-région) | — |

**Point honnête** : si le lab expire sans `lab.sh down`, les données in-cluster (notifications, révocations,
DLQ) écrites depuis la dernière sauvegarde sont perdues. Le compte à rebours de la session est donc un
risque opérationnel réel.

---

## 16. Flux de requêtes et de données

### 16.1 Requête authentifiée (nord-sud)

```mermaid
sequenceDiagram
  autonumber
  participant B as Navigateur
  participant N as DNS Namecheap
  participant A as ALB (443)
  participant G as api-gateway
  participant R as Redis
  participant U as user-service
  participant P as RDS user_db
  B->>N: app.aulara.study ?
  N-->>B: CNAME -> aulara-alb-xxx.elb.amazonaws.com
  B->>A: HTTPS GET /api/users/me + JWT
  A->>G: HTTP (IP target du pod)
  G->>G: vérifie signature + expiration JWT
  G->>R: jti révoqué ? utilisateur désactivé ?
  alt Redis injoignable
    G-->>B: 503 (fail-closed)
  else non révoqué
    G->>U: HTTP via DNS du Service
    U->>P: SELECT (TLS, rôle aulara_app, RLS tenant)
    P-->>U: lignes du tenant uniquement
    U-->>G: 200
    G-->>A: 200
    A-->>B: 200
  end
```

### 16.2 Événement asynchrone (outbox)

```mermaid
sequenceDiagram
  participant S as payment-service
  participant DB as RDS payment_db
  participant X as RabbitMQ tutoring.events
  participant Q as queue consommateur
  participant C as notification-service
  participant DLQ as tutoring.events.dlq
  S->>DB: BEGIN · INSERT paiement · INSERT outbox_events(PENDING) · COMMIT
  loop relais outbox (ShedLock)
    S->>DB: lit PENDING
    S->>X: publish (confirms)
    S->>DB: PENDING -> SENT
  end
  X->>Q: routing key
  Q->>C: livraison
  alt traitement OK (inbox idempotente)
    C-->>Q: ack
  else échecs répétés
    Q->>DLQ: dead-letter via la DLX
  end
```

### 16.3 Flux de déploiement

Voir [JENKINS_GUIDE.md](JENKINS_GUIDE.md) §3 : GitHub → poll Jenkins → Maven/npm → Trivy/gitleaks → docker
build → ECR → `kubectl` (token SSM) → EKS (images tirées d'ECR via le gateway endpoint S3).

---

## 17. Scénarios de panne

| Panne | Effet observé ou attendu | Détection | Récupération |
|---|---|---|---|
| Un pod applicatif crashe | Le Deployment le recrée ; en DEMO, l'autre réplica (pour les 3 services doublés) sert pendant ce temps | `ServiceDown`, `lab.sh check` (restarts > 3) | Automatique |
| Un nœud disparaît (DEMO) | Pods évincés après 30 s, replanifiés sur les 2 nœuds restants ; le node group remplace l'instance | `kubectl get nodes`, Container Insights | Automatique (quelques minutes) |
| Perte de l'AZ b | **Toute l'application est arrêtée** : nœuds, Jenkins, NAT et RDS sont dans l'AZ b (compromis de coût assumé) | Alarmes, ALB unhealthy targets | Manuelle : recréer la session dans une autre AZ (`workload_az`) et restaurer RDS depuis un snapshot dans cette AZ (`RDS_AZ`) |
| Perte de l'AZ a | Aucun impact sur nos workloads (seulement des sous-réseaux) ; l'ALB n'utilise plus que son nœud de l'AZ b | — | Automatique (AWS) |
| RDS tombe (Single-AZ) | Toute l'application en erreur sur les écritures et lectures | idem | Redémarrage par AWS, ou restauration |
| Redis tombe | **Toutes les requêtes authentifiées sont refusées** (fail-closed) jusqu'au redémarrage du pod | `ServiceDown` | StatefulSet (AOF sur PVC) |
| RabbitMQ tombe | Pas de perte : les outbox s'accumulent ; les notifications sont retardées | `OutboxBacklogGrowing` | Redémarrage du pod ; relais automatique |
| MongoDB tombe | Notifications en erreur ; le reste fonctionne | `ServiceDown` | StatefulSet |
| Webhook de l'ALB controller cassé | Création de Services refusée (x509) → déploiement bloqué | Erreurs `kubectl apply` | Corrigé à la racine (§19) |
| Jenkins tombe | Plus de déploiement ; **l'application continue de tourner** | `lab.sh status` / `lab.sh jenkins` | `jenkins-reload-secrets.sh`, ou `terraform apply` de la session (recrée l'instance) |
| CloudShell se ferme pendant `up` | `lab.sh` est détaché (`setsid`), mais CloudShell tue **tous** les processus de la session au timeout | `lab.sh logs` | Relancer `lab.sh up <env>` : idempotent, supprime le verrou Terraform orphelin |
| Lab expiré sans `down` | Ressources arrêtées par AWS Academy ; données in-cluster depuis la dernière sauvegarde perdues | — | `lab.sh up` à la session suivante (restaure la dernière sauvegarde vérifiée) |

---

## 18. Coûts

Prix de liste us-east-1 (`docs/AWS_ARCHITECTURE.md` §16) :
- EKS : 0,10 $/h ;
- t3.large : 0,0832 $/h ;
- t3.medium : 0,0416 $/h ;
- NAT : 0,045 $/h + 0,045 $/Go ;
- ALB : ~0,0225 $/h + LCU ;
- RDS db.t4g.small : 0,032 $/h (Single-AZ) ;
- IPv4 publique : 0,005 $/h.

| Élément | DEV / 4 h | DEMO / 4 h |
|---|---|---|
| Control plane EKS | 0,40 $ | 0,40 $ |
| Nœuds | 2 × 0,33 $ | 3 × 0,33 $ |
| Jenkins t3.medium | 0,17 $ | 0,17 $ |
| NAT + EIP | ≈ 0,20 $ | ≈ 0,20 $ |
| ALB | ≈ 0,12 $ | ≈ 0,12 $ |
| RDS | 0,13 $ | 0,26 $ |
| CloudWatch (logs, Container Insights) | ~0 | quelques centimes |
| **Total estimé** | **≈ 2,10 $** | **≈ 3,15 $** |

**Coût au repos** (rien ne tourne, RDS arrêté) : ≈ 0,09 $/jour, essentiellement le stockage RDS, ECR et S3.

**Garde-fous** :
- `lab.sh down` vérifie par des appels **en direct** (EKS, NAT, ELB, EC2, RDS) qu'il ne reste rien de
  facturable à l'heure ;
- `upgrade_policy STANDARD` ;
- autoscaling du stockage RDS désactivé ;
- lifecycle ECR et S3 ;
- endpoints gateway gratuits plutôt que des interface endpoints.

---

## 19. Problèmes réels rencontrés pendant le déploiement

Ces problèmes ont été **observés dans le Learner Lab**, puis corrigés et commités. Chacun est une source de
questions probables du jury.

| # | Symptôme | Cause racine | Correction | Leçon |
|---|---|---|---|---|
| 1 | `kubectl logs/exec` → `tls: internal error` ; pas de Metrics API, donc pas de HPA | `LabRole` était une access entry `STANDARD` (admin) : les kubelets ne s'authentifiaient pas comme `system:node`, et EKS ne signait pas leurs certificats serveur | Access entry `EC2_LINUX` + bloc `moved` ; Jenkins passe par un token de ServiceAccount | Une contrainte IAM peut casser un mécanisme Kubernetes en apparence sans rapport. |
| 2 | Lors d'une relance : `x509: certificate signed by unknown authority` sur le webhook `mservice.elbv2.k8s.aws` ; plus aucun Service ne peut être créé | Le chart ALB controller 3.x a `keepTLSSecret=false` par défaut : chaque `helm upgrade` émet une nouvelle CA, alors que les pods servent encore l'ancien certificat pendant 1 à 2 min | `keepTLSSecret=true` ; pas d'upgrade si la release est déjà déployée avec les mêmes valeurs ; sonde `--dry-run=server` exigeant **3 succès consécutifs** ; 3 tentatives pour kube-prometheus-stack | « Idempotent » veut dire « ne rien changer », pas seulement « ne pas échouer ». |
| 3 | Jenkins **remplacé** lors d'une relance de `up` | `data.aws_ami.al2023` en `most_recent` : AWS avait publié une nouvelle AMI pendant la session | `lifecycle { ignore_changes = [ami] }` | Les data sources « dernière version » rendent un plan non déterministe. |
| 4 | La couche database planifiait toujours « 1 to change » | Tag `aulara:stopped-at` écrit hors Terraform par `rds-lifecycle.sh stop` | `ignore_tags` au niveau du provider | Chaque ressource doit avoir un seul propriétaire, jusqu'aux tags. |
| 5 | `rds.force_ssl` en diff à chaque plan | RDS rapporte `pending-reboot` pour ce paramètre statique | `apply_method = "pending-reboot"` | — |
| 6 | La sauvegarde Mongo échoue (mongosh plante) | L'add-on CloudWatch injectait des agents OpenTelemetry (`NODE_OPTIONS`) dans **tous** les pods | `monitorAllServices=false` + rollout restart ; `lab.sh check` détecte les pods instrumentés | Un add-on « observabilité » peut modifier le runtime des pods. |
| 7 | « STILL PRESENT » après une destruction propre | L'API de tagging (Resource Groups Tagging) garde des ressources supprimées pendant un moment | Vérifications par des `describe-*` en direct (EKS, NAT, ELB, EC2, volumes) | Ne jamais vérifier une suppression par un index éventuellement cohérent. |
| 8 | Prometheus ne démarre pas : « storage class gp3 does not exist » | La StorageClass n'était créée que par le déploiement applicatif (Jenkins, plus tard) | `install-cluster-addons.sh` applique d'abord `storageclass.yaml` | Dépendances d'ordre entre add-ons et application. |
| 9 | L'apply de la session suivante échoue « already exists » sur un groupe de logs | Fluent Bit (Container Insights) recréait un groupe pendant le destroy, hors du state | Groupes de logs gérés par Terraform ; l'add-on `depends_on` les groupes (créés avant, détruits après) | Tout ce qui est facturé ou nommé de façon fixe doit avoir un propriétaire IaC. |
| 10 | Création de bucket S3 refusée dans Terraform | La SCP refuse `GetBucketObjectLockConfiguration` | `bootstrap-buckets.sh` (CLI) | Contourner un outil plutôt que de demander des droits impossibles. |
| 11 | Push Git pendant un `down` → Jenkins redéploie dans un namespace en cours de drain | Course entre le gel et le poll SCM | Annotation `aulara.io/deploy-freeze` vérifiée par le Jenkinsfile + `jenkins_pause` (SSM) avant `cleanup.sh` | Arrêter les producteurs avant de sauvegarder. |
| 12 | Une sauvegarde non vérifiée aurait pu être restaurée | Upload S3 avant la vérification | Marqueur `.verified` écrit seulement après `verify-backup.sh` | — |
| 13 | `up` tué en plein `apply` (CloudShell inactif) → « Error acquiring the state lock » | Verrou S3 `.tflock` orphelin | `lab.sh` détaché, `clear_stale_locks` (uniquement si le propriétaire est `cloudshell-user@*` et qu'aucun terraform ne tourne), rappel « appuyez sur Entrée » toutes les 10 min | — |
| 14 | `EKS cluster already exists` après un apply tué | Le cluster a été créé côté AWS, mais pas enregistré dans le state | `terraform import` (documenté dans le runbook) | — |
| 15 | Helm « another operation is in progress » | Release restée `pending-*` après un kill | `helm_unstick` (uninstall d'une première installation interrompue, rollback d'une upgrade interrompue) | — |
| 16 | Sortie 141 inexpliquée | `head` ferme le pipe → SIGPIPE sous `pipefail` | `sed -n 1p` + `trap ERR` qui affiche la ligne | — |
| 17 | Build de l'image Jenkins en échec au boot | Le NAT tout neuf perd des connexions les premières minutes | Retries apt et curl, boucle de 5 builds, attente du miroir Debian | — |
| 18 | « no credentials » juste après une reconnexion CloudShell | Identifiants pas encore injectés | `prereqs` : 12 essais de 5 s | — |

---

## 20. Faiblesses connues et risques non résolus

Présentées sans détour. Les correctifs n'ont **pas** été appliqués, par choix de périmètre (l'utilisateur a
explicitement exclu les changements de sécurité de cette itération) ou faute de droits dans le lab.

| # | Faiblesse | Risque | Pourquoi c'est ainsi | Correction proposée 🔭 |
|---|---|---|---|---|
| W1 | **`.env.prod` suivi dans git (et `.env` dans l'historique)** | Fuite de secrets si le dépôt devient public ou est cloné ailleurs | Héritage du projet ; changement de sécurité refusé pour cette itération | Retirer du suivi, réécrire l'historique, faire tourner **tous** les secrets |
| W2 | **Pas de NetworkPolicy** | Mouvement latéral libre dans le cluster | Agent supplémentaire, risque de casser la démo | `vpc_cni_network_policy = true` + politiques default-deny par namespace |
| W3 | **Conteneurs applicatifs en root** (`Dockerfile` racine sans `USER`) | Impact accru en cas d'exécution de code à distance | Non traité | `USER 10001`, `readOnlyRootFilesystem`, `runAsNonRoot` |
| W4 | **Endpoint EKS public `0.0.0.0/0`** | Surface d'attaque (toujours authentifiée par IAM) | CloudShell n'a pas d'IP fixe | Restreindre aux plages CloudShell, ou endpoint privé + accès via SSM |
| W5 | **Jenkins = `cluster-admin`** (token longue durée dans SSM) | Jenkins compromis = cluster compromis | Simplicité ; un nouveau cluster à chaque session | ClusterRole limité, token à durée courte (`kubectl create token`) |
| W6 | **Scan d'image Trivy non bloquant** | Images avec CVE HIGH/CRITICAL déployées | Images de base JRE avec des CVE non corrigeables | Bloquer sur CRITICAL corrigeable, avec une liste d'exceptions |
| W7 | **Plugins Jenkins non épinglés**, outils installés par `curl \| sh` au boot | Supply chain, builds non reproductibles | Rapidité de mise en place | Versions épinglées, image Jenkins pré-construite dans ECR |
| W8 | **Rétention des sauvegardes RDS d'un jour** | PITR très court | Coût et contexte de lab | 7 jours minimum + copie des snapshots |
| W9 | **Un seul NAT** | SPOF de la sortie Internet | Coût | Un NAT par AZ |
| W10 | **MongoDB et RabbitMQ à une instance** (même en DEMO) | SPOF | RAM disponible sur 3 × t3.large | Replica set Mongo, cluster RabbitMQ (quorum queues) |
| W11 | **CNAME Namecheap manuel à chaque session** | Démo inaccessible par le nom de domaine si l'étape est oubliée | Pas de Route 53 | Route 53 + external-dns |
| W12 | **Keep-alive CloudShell manuel** | `up`/`down` tués si personne n'appuie sur Entrée | Limitation de CloudShell | Exécuter depuis une instance EC2 « opérateur » via SSM |
| W13 | **Alertmanager sans récepteur** | Les alertes Prometheus ne notifient personne | Hors périmètre | Récepteur SNS ou e-mail |
| W14 | **Trafic intra-cluster en clair** (gateway ↔ services, services ↔ Redis/RabbitMQ/Mongo) | Écoute en cas de compromission d'un pod | — | Service mesh (mTLS) ou TLS par service |
| W15 | **Mot de passe maître RDS dans le state Terraform** | Quiconque lit le state lit le mot de passe | State chiffré, bucket privé | `manage_master_user_password` (Secrets Manager) |
| W16 | Commentaires obsolètes : en-tête du `Jenkinsfile` et `jenkins/README.md` parlent de tags « git commit » | Confusion à la lecture | Le tag est désormais `src-<hash>` | Mettre à jour les commentaires |
| W17 | Préfixe de sauvegarde non vérifié `20261204T173808Z` resté dans S3 | Aucun (jamais restauré, car sans `.verified`) | Antérieur au marqueur | Supprimer à la main |
| W18 | DEV non testé de bout en bout sur AWS | Surprise possible | Temps de lab limité | Une répétition `up dev` / `down` |

---

## 21. Implémenté / testé / futur — synthèse

| Domaine | ✅ Implémenté et testé sur AWS | 🟨 Implémenté, non testé sur AWS | 🔭 Futur |
|---|---|---|---|
| Infra | VPC, NAT, EKS 1.37, 3 nœuds DEMO, RDS Single-AZ chiffré privé, ECR, S3, DynamoDB, ACM | Mode `public-nodes`, Cluster Autoscaler, DEV complet | Route 53, NAT par AZ, endpoint EKS privé |
| Application | 9 Deployments disponibles, ALB HTTPS, smoke test (200 / 401) | — | Cluster RabbitMQ, HPA sur les services métier |
| Données | RDS persistant entre sessions, sauvegarde vérifiée + restauration Mongo, Redis et DLQ (données retrouvées après `down`/`up`) | `rds-lifecycle.sh restore`, `delete-with-snapshot` | Copie inter-région |
| CI/CD | Jenkins JCasC, build #1 SUCCESS, réutilisation des images ECR, déploiement automatique | `ROLLBACK_TAG` sur AWS | Webhooks via un relais, image Jenkins figée |
| Observabilité | Prometheus (cibles up, aucune alerte), Grafana privé, Container Insights | Déclenchement réel de la Lambda | Alertmanager → SNS |
| Sécurité | TLS partout aux bords, chiffrement au repos, IMDSv2, secrets SSM | — | NetworkPolicy, non-root, retrait de `.env.prod` du dépôt et de l'historique |

Résultats chiffrés mesurés :
- `up demo` depuis zéro : **24 min** (apply session 13,5 min, démarrage RDS 6 min, add-ons 3,5 min,
  déploiement Jenkins 2 min, restauration 4 min) ;
- relance de `up` sur un environnement actif : ~90 s, sans changement ;
- `down` : ~20 min (24 ressources détruites ; arrêt de RDS compris) ;
- sauvegardes vérifiées `20261204T190211Z` (`notification_db` : 4 documents) et `20261204T194821Z` (5).

---

## 22. Questions probables du jury et réponses modèles

### Niveau 1 — fondamentaux

**Q1. Pourquoi Kubernetes (EKS) plutôt que de simples EC2 ou ECS ?**
> Neuf composants applicatifs et quatre data stores, avec des besoins de rollouts sans interruption, d'HPA, de
> PDB, de StatefulSets et de Prometheus Operator. EKS fournit un control plane managé et multi-AZ ; Kustomize
> a permis de valider les mêmes manifests en local (kind) avant AWS. ECS imposerait de réécrire les manifests et de
> perdre l'écosystème Kubernetes (Operator, Helm charts). Des EC2 nues imposeraient de réinventer
> l'orchestration.
>
> *Relance : « EKS coûte 0,10 $/h rien que pour le control plane, n'est-ce pas cher ? »* → 0,40 $ par
> session de 4 h. C'est le prix d'un control plane HA sans opération, et il est détruit entre les sessions.

**Q2. Que reste-t-il facturé quand le lab est arrêté ?**
> Le stockage RDS (instance arrêtée), ECR, S3 et rien d'autre à l'heure : ≈ 0,09 $/jour. `lab.sh down` le
> vérifie par des appels `describe` en direct.
>
> *Relance : « Et si AWS redémarre RDS après 7 jours ? »* → `rds-lifecycle.sh ensure-stopped`. `status`
> affiche la date de redémarrage automatique (tag `aulara:stopped-at`). Au-delà de 7 jours :
> `delete-with-snapshot`, puis `restore` avec le même identifiant, donc le même DNS.

**Q3. Comment un utilisateur atteint-il l'application ?**
> DNS Namecheap (CNAME `app` vers l'ALB), ALB HTTPS (certificat ACM, TLS 1.2/1.3), puis `/api` vers les pods
> de la gateway ou `/` vers les pods frontend, en IP targets. La gateway valide le JWT, vérifie la révocation
> dans Redis, puis appelle le service par le DNS du Service Kubernetes.

**Q4. Pourquoi des sous-réseaux privés pour les nœuds ?**
> Aucune exposition directe : le seul point d'entrée est l'ALB. Les nœuds sortent par le NAT. Défense en
> profondeur : même un SG mal configuré n'exposerait pas un nœud sans IP publique.

### Niveau 2 — décisions et compromis

**Q5. Pourquoi RDS mais MongoDB, Redis et RabbitMQ dans le cluster ?**
> PostgreSQL contient les données métier critiques. RDS les garde entre les sessions pour presque rien
> (instance arrêtée) et apporte des sauvegardes automatiques. Les trois autres stores ont des données plus
> petites et reconstructibles ou sauvegardables : ElastiCache, Amazon MQ ou DocumentDB seraient facturés en
> continu, ou recréés à chaque session sans gain. Leur état est sauvegardé et restauré de façon vérifiée.
>
> *Relance : « Donc MongoDB est un SPOF ? »* → Oui, assumé et documenté (W10). Les notifications sont
> asynchrones : leur perte temporaire n'arrête pas le cœur métier.

**Q6. Pourquoi un seul NAT Gateway ?**
> Coût et simplicité, sur une ressource éphémère de démo. Il est dans l'AZ b, avec tout le reste : un NAT par
> AZ ne protégerait rien, puisque nos workloads n'utilisent qu'une AZ. Le trafic critique en régime établi (ALB → pods → RDS, S3 et DynamoDB via les
> gateway endpoints) n'utilise pas le NAT ; ce sont les nouveaux pulls d'images (API ECR, ECR Public) et les
> builds qui sont affectés.

**Q7. Comment Jenkins s'authentifie-t-il sur EKS sans rôle IAM dédié ?**
> `LabRole` est déjà l'access entry `EC2_LINUX` des nœuds, et EKS n'accepte qu'une entrée par rôle. Jenkins
> utilise donc le token d'un ServiceAccount `jenkins-deployer`, créé à chaque nouveau cluster et stocké en
> SecureString dans SSM. `jenkins-kubeconfig.sh` le lit et vérifie qu'il est valide pour **ce** cluster
> (`kubectl auth can-i`).
>
> *Relance : « Pourquoi cluster-admin ? »* → Par simplicité ; c'est une faiblesse reconnue (W5). Un
> ClusterRole limité et un token à durée courte seraient la correction.

**Q8. Qu'est-ce qui garantit l'absence d'interruption pendant un déploiement ?**
> `maxSurge 1 / maxUnavailable 0`, les readiness gates de l'ALB (un pod n'est Ready que lorsque le target group
> le déclare sain), un `preStop sleep 20` (le temps que l'ALB désenregistre la cible), une grace period de
> 45 s, `SERVER_SHUTDOWN=graceful` et un `deregistration_delay` de 30 s. Jenkins met à jour un Deployment à la
> fois, pour qu'il n'y ait jamais plus d'un pod en surplus (capacité).

**Q9. Que se passe-t-il si Redis tombe ?**
> La gateway est fail-closed : les requêtes authentifiées sont refusées plutôt que de laisser passer un token
> révoqué. L'indisponibilité dure jusqu'au redémarrage du pod par le StatefulSet (AOF sur PVC). C'est un choix de sécurité plutôt que de disponibilité, assumé.

### Niveau 3 — approfondissement

**Q10. Comment évitez-vous de perdre des événements lors de l'arrêt de la session ?**
> `cleanup.sh`, phase A :
> 1. gel des déploiements ;
> 2. HPA figé et autoscaler à 0 ;
> 3. gateway et frontend à 0 (plus de trafic entrant) ;
> 4. verrous ShedLock tenus 6 h (plus de jobs) ;
> 5. drain : attendre qu'il n'y ait plus aucune ligne outbox `PENDING` et que toutes les queues soient vides
>    sauf la DLQ.
>
> Ensuite seulement vient la sauvegarde (Mongo, Redis, export de la DLQ), avec vérification. La DLQ est
> republiée à la restauration. Si une étape échoue avant la phase destructive, un `trap EXIT` remet tout en
> service.

**Q11. Comment prouvez-vous qu'une sauvegarde est restaurable ?**
> `verify-backup.sh` fait une **restauration réelle** de l'archive Mongo dans une base temporaire et compare
> le nombre de documents avec `counts.txt`. Il vérifie aussi les sommes SHA-256, la copie S3 et le contenu de
> la DLQ. Seule une sauvegarde vérifiée reçoit le marqueur `.verified`, et `up` ne restaure que celles-là.
> Testé : 4 puis 5 documents retrouvés après deux cycles `down`/`up`.

**Q12. Le RLS PostgreSQL : que protège-t-il exactement ?**
> L'application se connecte avec `aulara_app`, qui n'est ni superuser ni `BYPASSRLS`. Les politiques RLS
> filtrent par tenant : un bug applicatif qui oublie un `WHERE organization_id = ?` ne peut pas lire les
> données d'un autre tenant. Le mot de passe maître RDS ne sert qu'au Job `db-init`. Limite : si un attaquant
> obtient le mot de passe maître, le RLS ne protège plus rien.

**Q13. Le state Terraform contient le mot de passe RDS. Est-ce acceptable ?**
> Le bucket est privé, chiffré (SSE-S3), TLS-only et versionné, et l'accès est réservé au compte du lab. C'est
> acceptable pour ce contexte, mais pas idéal (W15). La bonne pratique serait
> `manage_master_user_password = true` (Secrets Manager, avec rotation), au prix de 0,40 $/mois et d'un
> secret de plus à lire pour Jenkins.

**Q14. Pourquoi tout faire tourner dans une seule AZ ? Que se passe-t-il si elle disparaît ?**
> Les nœuds, Jenkins, le NAT et RDS sont tous dans `us-east-1b` (`workload_az`, `db_availability_zone`).
> C'est l'AZ où `aulara-db` existait déjà : choisir 1a aurait remplacé l'instance. Avantages : aucun trafic
> inter-AZ (facturé 0,01 $/Go dans chaque sens), un seul NAT suffit, et les volumes EBS (zonaux) peuvent se
> rattacher à n'importe quel nœud survivant. `us-east-1a` ne contient que les sous-réseaux qu'AWS exige pour
> le control plane EKS, l'ALB et le DB subnet group. La perte de `us-east-1a` n'a donc aucun impact sur nos
> workloads. La perte de `us-east-1b` arrête toute l'application : c'est un compromis de coût assumé pour
> une démo de 4 h. La reprise consiste à recréer la session dans une autre AZ (`workload_az`) et à restaurer
> RDS depuis un snapshot dans cette AZ (`RDS_AZ` de `rds-lifecycle.sh`).
>
> *Relance : « Et la perte d'un nœud ? »* → Les deux autres nœuds, dans la même AZ, reprennent les pods ;
> les volumes EBS s'y rattachent, et le node group remplace l'instance.

### Niveau 4 — questions pièges

**Q15. Vos sous-réseaux « db » n'ont pas de route Internet. Comment RDS reçoit-il ses mises à jour ?**
> RDS est un service managé : les patchs et la réplication passent par le plan de gestion d'AWS, pas par les
> routes de notre VPC. Nos sous-réseaux ne portent que les ENI de l'instance.

**Q16. L'endpoint EKS public est ouvert à `0.0.0.0/0`. N'est-ce pas une faille ?**
> L'endpoint exige une authentification IAM (ou un token de ServiceAccount) et TLS : il n'y a pas d'accès
> anonyme. La surface reste exposée aux scans et à une éventuelle CVE de l'API server. CloudShell n'a pas de
> plage IP stable, d'où ce choix. Correction : restreindre `endpoint_public_access_cidrs`, ou n'utiliser que
> l'endpoint privé depuis une instance opérateur via SSM (W4).

**Q17. Pourquoi ne pas utiliser Secrets Manager + External Secrets Operator ?**
> L'opérateur demande des droits AWS ; sans IRSA, il utiliserait le rôle du nœud, c'est-à-dire que tous les
> pods auraient accès à tous les secrets : pas mieux. Secrets Manager coûte par secret. SSM SecureString lu au
> moment du déploiement par Jenkins, puis converti en Secret Kubernetes, est le compromis retenu. Limite : les
> Secrets Kubernetes ne sont pas chiffrés par une clé KMS du client (pas d'*envelope encryption*
> configurée).

**Q18. Si vous deviez passer en production demain, quelles sont vos trois priorités ?**
> 1. Hygiène des secrets : sortir `.env.prod` de git (et `.env` de l'historique) et faire tourner tous les secrets ; IRSA ou Pod Identity
>    (impossible dans le lab).
> 2. Isolation : NetworkPolicy default-deny, conteneurs non-root, endpoint EKS restreint, Jenkins au moindre
>    privilège.
> 3. Résilience des données : rétention RDS ≥ 7 jours avec copie inter-région, Mongo en replica set (ou
>    DocumentDB), RabbitMQ en quorum queues, un NAT par AZ.
