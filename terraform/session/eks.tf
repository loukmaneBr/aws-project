resource "aws_eks_cluster" "main" {
  name     = local.f.cluster_name
  version  = var.eks_version
  role_arn = data.aws_iam_role.lab.arn # AWS Academy: no role creation

  vpc_config {
    # Control-plane ENIs always go to the private app subnets.
    subnet_ids              = local.f.app_subnet_ids
    endpoint_private_access = true # nodes and Jenkins talk to the API privately
    endpoint_public_access  = true
    public_access_cidrs     = var.endpoint_public_access_cidrs
  }

  access_config {
    authentication_mode                         = "API"
    bootstrap_cluster_creator_admin_permissions = true
  }

  # Never pay extended support ($0.60/h instead of $0.10/h) by accident.
  upgrade_policy { support_type = "STANDARD" }

  enabled_cluster_log_types = var.control_plane_log_types

  depends_on = [aws_route.app_default, aws_cloudwatch_log_group.eks]
}

# The cluster security group created by EKS only admits itself (control plane + nodes): Jenkins, in its own
# security group, needs HTTPS to the private API endpoint (kubectl in the Deploy stage), or it times out.
resource "aws_vpc_security_group_ingress_rule" "api_from_jenkins" {
  count                        = var.enable_jenkins ? 1 : 0
  security_group_id            = aws_eks_cluster.main.vpc_config[0].cluster_security_group_id
  referenced_security_group_id = local.f.jenkins_security_group_id
  ip_protocol                  = "tcp"
  from_port                    = 443
  to_port                      = 443
  description                  = "aulara-jenkins-to-eks-api"
}

resource "aws_cloudwatch_log_group" "eks" {
  name              = "/aws/eks/${local.f.cluster_name}/cluster"
  retention_in_days = var.log_retention_days
}

# The worker nodes run as LabRole (no role creation in the lab), and EKS allows ONE access entry per role:
# it must be EC2_LINUX, so that the kubelets authenticate as system:node:<name>. Otherwise (the former
# cluster-admin STANDARD entry for LabRole) EKS neither approves nor signs their serving certificates:
# kubectl logs/exec -> "tls: internal error", no Metrics API, no HPA. Jenkins, which also runs as LabRole,
# therefore talks to Kubernetes with its own ServiceAccount token (install-cluster-addons.sh -> SSM).
resource "aws_eks_access_entry" "nodes" {
  cluster_name  = aws_eks_cluster.main.name
  principal_arn = data.aws_iam_role.lab.arn
  type          = "EC2_LINUX"
}

# Sessions created before this change had LabRole as a STANDARD admin entry: replaced in place.
moved {
  from = aws_eks_access_entry.admins["LabRole"]
  to   = aws_eks_access_entry.nodes
}

data "aws_iam_role" "admins" { # never the lab role (it is the nodes' EC2_LINUX entry above)
  for_each = toset([for r in var.additional_admin_role_names : r if r != var.lab_role_name])
  name     = each.key
}

resource "aws_eks_access_entry" "admins" {
  for_each      = data.aws_iam_role.admins
  cluster_name  = aws_eks_cluster.main.name
  principal_arn = each.value.arn
}

resource "aws_eks_access_policy_association" "admins" {
  for_each      = data.aws_iam_role.admins
  cluster_name  = aws_eks_cluster.main.name
  principal_arn = each.value.arn
  policy_arn    = "arn:aws:eks::aws:cluster-access-policy/AmazonEKSClusterAdminPolicy"
  access_scope { type = "cluster" }
  depends_on = [aws_eks_access_entry.admins]
}

# ---------------------------------------------------------------- worker nodes
resource "aws_launch_template" "nodes" {
  name_prefix = "aulara-nodes-"

  metadata_options {
    http_tokens                 = "required" # IMDSv2 only
    http_put_response_hop_limit = 2          # pods (ALB controller, audit mirror) use the node role via IMDS
    http_endpoint               = "enabled"
  }

  block_device_mappings {
    device_name = "/dev/xvda"
    ebs {
      volume_size           = var.node_disk_gb
      volume_type           = "gp3"
      encrypted             = true
      delete_on_termination = true
    }
  }

  network_interfaces {
    associate_public_ip_address = local.public_nodes
    delete_on_termination       = true
    # The EKS cluster security group must be listed explicitly when a launch template sets security groups.
    security_groups = [aws_eks_cluster.main.vpc_config[0].cluster_security_group_id, local.f.nodes_security_group_id]
  }

  tag_specifications {
    resource_type = "instance"
    tags          = { Name = "aulara-node", Project = "aulara", Layer = "session" }
  }
  tag_specifications {
    resource_type = "volume"
    tags          = { Project = "aulara", Layer = "session" }
  }
}

resource "aws_eks_node_group" "main" {
  cluster_name    = aws_eks_cluster.main.name
  node_group_name = "aulara-${var.environment}"
  node_role_arn   = data.aws_iam_role.lab.arn
  subnet_ids      = local.node_subnets
  ami_type        = "AL2023_x86_64_STANDARD"
  capacity_type   = "ON_DEMAND"
  instance_types  = [var.node_instance_type]

  scaling_config {
    desired_size = var.node_count
    min_size     = var.node_count
    max_size     = max(var.node_count, var.node_max)
  }

  update_config { max_unavailable = 1 }

  launch_template {
    id      = aws_launch_template.nodes.id
    version = aws_launch_template.nodes.latest_version
  }

  labels = { "aulara/environment" = var.environment }

  tags = merge(
    { Name = "aulara-${var.environment}" },
    var.enable_cluster_autoscaler ? {
      "k8s.io/cluster-autoscaler/enabled"                 = "true"
      "k8s.io/cluster-autoscaler/${local.f.cluster_name}" = "owned"
    } : {}
  )

  # The Cluster Autoscaler or the remediation Lambda may change the desired size during a session.
  lifecycle { ignore_changes = [scaling_config[0].desired_size] }

  # Our EC2_LINUX entry must exist first, or EKS creates its own for the node role and ours conflicts.
  depends_on = [aws_route.app_default, aws_eks_access_entry.nodes, aws_eks_access_policy_association.admins]
}

# ---------------------------------------------------------------- managed add-ons (default versions for the cluster)
resource "aws_eks_addon" "vpc_cni" {
  cluster_name                = aws_eks_cluster.main.name
  addon_name                  = "vpc-cni"
  resolve_conflicts_on_create = "OVERWRITE"
  configuration_values        = var.vpc_cni_network_policy ? jsonencode({ enableNetworkPolicy = "true" }) : null
}

resource "aws_eks_addon" "kube_proxy" {
  cluster_name                = aws_eks_cluster.main.name
  addon_name                  = "kube-proxy"
  resolve_conflicts_on_create = "OVERWRITE"
}

resource "aws_eks_addon" "coredns" {
  cluster_name                = aws_eks_cluster.main.name
  addon_name                  = "coredns"
  resolve_conflicts_on_create = "OVERWRITE"
  depends_on                  = [aws_eks_node_group.main]
}

resource "aws_eks_addon" "ebs_csi" {
  cluster_name                = aws_eks_cluster.main.name
  addon_name                  = "aws-ebs-csi-driver" # uses the node role (LabRole) — no IRSA in the lab
  resolve_conflicts_on_create = "OVERWRITE"
  depends_on                  = [aws_eks_node_group.main]
}

resource "aws_eks_addon" "metrics_server" {
  cluster_name                = aws_eks_cluster.main.name
  addon_name                  = "metrics-server"
  resolve_conflicts_on_create = "OVERWRITE"
  depends_on                  = [aws_eks_node_group.main]
}

resource "aws_eks_addon" "cloudwatch" {
  count                       = var.enable_container_insights ? 1 : 0
  cluster_name                = aws_eks_cluster.main.name
  addon_name                  = "amazon-cloudwatch-observability"
  resolve_conflicts_on_create = "OVERWRITE"
  resolve_conflicts_on_update = "OVERWRITE"
  # Container Insights only. The add-on's Application Signals "auto-monitor" is on by default (v8) and injects
  # 4 OpenTelemetry agents into EVERY pod (Java agent via JAVA_TOOL_OPTIONS, even in mongodb/redis/nginx):
  # slower JVM starts, more memory, extra CloudWatch cost, and duplicate tracing next to Micrometer.
  configuration_values = jsonencode({
    manager = { applicationSignals = { autoMonitor = { monitorAllServices = false } } }
  })
  # The log groups exist before Fluent Bit starts and are deleted only after the add-on is gone: otherwise
  # Fluent Bit re-creates a log group during destroy and the next session's apply fails "already exists".
  depends_on = [aws_eks_node_group.main, aws_cloudwatch_log_group.container_insights]
}

resource "aws_cloudwatch_log_group" "container_insights" {
  for_each          = var.enable_container_insights ? toset(["application", "dataplane", "host", "performance"]) : toset([])
  name              = "/aws/containerinsights/${local.f.cluster_name}/${each.key}"
  retention_in_days = var.log_retention_days
}
