# Session layer: created at the start of every Learner Lab session, destroyed at the end.
# EKS cluster + node group + add-ons, NAT Gateway + EIP + private default routes, Jenkins (the CI/CD),
# CloudWatch alarms. The ALB is created by the AWS Load Balancer Controller from the Ingress (deploy step)
# and removed by scripts/aws/cleanup.sh before `terraform destroy` — it is session-scoped but not owned
# by Terraform (no competing ownership).
terraform {
  required_version = ">= 1.11.0"
  required_providers {
    aws = { source = "hashicorp/aws", version = "6.72.0" }
  }
  backend "s3" {
    key          = "session/terraform.tfstate"
    region       = "us-east-1"
    encrypt      = true
    use_lockfile = true
  }
}

provider "aws" {
  region = var.region
  default_tags { tags = { Project = "aulara", Layer = "session", Environment = var.environment, ManagedBy = "terraform" } }
}

data "terraform_remote_state" "foundation" {
  backend = "s3"
  config  = { bucket = var.state_bucket, key = "foundation/terraform.tfstate", region = var.region }
}

data "terraform_remote_state" "database" {
  backend = "s3"
  config  = { bucket = var.state_bucket, key = "database/terraform.tfstate", region = var.region }
}

data "aws_iam_role" "lab" {
  name = var.lab_role_name
}

data "aws_iam_instance_profile" "lab" {
  name = var.lab_instance_profile_name
}

locals {
  f            = data.terraform_remote_state.foundation.outputs
  db           = data.terraform_remote_state.database.outputs
  public_nodes = var.network_mode == "public-nodes"
  # Single-AZ workloads: nodes, Jenkins and the NAT Gateway all run in var.workload_az (index() fails the plan
  # if it is not one of the foundation AZs).
  zi = index(local.f.azs, var.workload_az)
  # Nodes live in the private app subnet behind the NAT; the documented fallback puts them in the public
  # subnet with public IPs (no NAT) when the lab refuses NAT Gateways.
  node_subnets = [local.public_nodes ? local.f.public_subnet_ids[local.zi] : local.f.app_subnet_ids[local.zi]]
}
