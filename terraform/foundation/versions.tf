terraform {
  required_version = ">= 1.11.0"
  required_providers {
    aws     = { source = "hashicorp/aws", version = "6.72.0" }
    archive = { source = "hashicorp/archive", version = "~> 2.8" }
  }
  # Partial configuration: the bucket name comes from the bootstrap output.
  #   terraform init -backend-config="bucket=aulara-tfstate-<account-id>"
  backend "s3" {
    key          = "foundation/terraform.tfstate"
    region       = "us-east-1"
    encrypt      = true
    use_lockfile = true # S3 native locking — no DynamoDB lock table
  }
}

provider "aws" {
  region = var.region
  default_tags { tags = { Project = "aulara", Layer = "foundation", ManagedBy = "terraform" } }
}

data "aws_caller_identity" "current" {}

# AWS Academy: IAM roles cannot be created — everything uses the lab's existing role.
data "aws_iam_role" "lab" {
  name = var.lab_role_name
}
