variable "region" {
  type    = string
  default = "us-east-1"
}

variable "state_bucket" {
  type        = string
  description = "Remote state bucket (bootstrap output)."
}

variable "environment" {
  type = string
  validation {
    condition     = contains(["dev", "demo"], var.environment)
    error_message = "environment is dev or demo."
  }
}

variable "lab_role_name" {
  type    = string
  default = "LabRole"
}

variable "lab_instance_profile_name" {
  type    = string
  default = "LabInstanceProfile"
}

variable "network_mode" {
  type        = string
  default     = "private-nat"
  description = "private-nat (nodes private, one temporary NAT Gateway) | public-nodes (fallback: no NAT, nodes with public IPs, no inbound rule)."
  validation {
    condition     = contains(["private-nat", "public-nodes"], var.network_mode)
    error_message = "network_mode is private-nat or public-nodes."
  }
}

variable "workload_az" {
  type        = string
  default     = "us-east-1b"
  description = "The single AZ that runs the EKS nodes, Jenkins and the NAT Gateway. Keep it equal to the RDS instance's AZ (us-east-1b), so no traffic crosses AZs. The second AZ only holds the subnets AWS requires (EKS control plane, ALB, DB subnet group)."
}

# ---------------------------------------------------------------- EKS
variable "eks_version" {
  type    = string
  default = "1.37" # confirmed in standard support in the lab account
}

variable "endpoint_public_access_cidrs" {
  type        = list(string)
  default     = ["0.0.0.0/0"]
  description = "Who may reach the public EKS API endpoint (still IAM-authenticated). CloudShell IPs change, hence the default."
}

variable "additional_admin_role_names" {
  type        = list(string)
  default     = []
  description = "IAM roles granted cluster-admin besides the creator. Never the lab role: it is the nodes' EC2_LINUX entry (ignored if listed); Jenkins uses a ServiceAccount token."
}

variable "control_plane_log_types" {
  type    = list(string)
  default = []
}

variable "node_instance_type" {
  type    = string
  default = "t3.large"
}

variable "node_count" {
  type = number
}

variable "node_max" {
  type        = number
  description = "Upper bound for the Cluster Autoscaler / remediation Lambda."
}

variable "node_disk_gb" {
  type    = number
  default = 20
}

variable "vpc_cni_network_policy" {
  type        = bool
  default     = false
  description = "Enable Kubernetes NetworkPolicy enforcement in the VPC CNI (adds a node agent)."
}

# ---------------------------------------------------------------- Jenkins (the CI/CD of both environments)
variable "enable_jenkins" {
  type        = bool
  default     = true
  description = "Jenkins is the only path to ECR and EKS; false only to debug a session without CI/CD."
}

variable "jenkins_instance_type" {
  type    = string
  default = "t3.medium"
}

variable "jenkins_repo_url" {
  type        = string
  default     = "https://github.com/loukmaneBr/aws-project.git"
  description = "Repository polled by the Jenkins job (private: token in SSM /aulara/jenkins/github-token)."
}

variable "jenkins_repo_branch" {
  type    = string
  default = "main"
}

# ---------------------------------------------------------------- optional components
variable "enable_container_insights" {
  type    = bool
  default = false
}

variable "enable_alarms" {
  type    = bool
  default = false
}

variable "enable_cluster_autoscaler" {
  type    = bool
  default = false
}

variable "log_retention_days" {
  type    = number
  default = 1
}

# Shared environment file keys used only by the database layer.
variable "rds_instance_class" {
  type    = string
  default = ""
}
