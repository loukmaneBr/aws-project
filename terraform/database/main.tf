# Database layer: RDS PostgreSQL 17 in the isolated DB subnets, managed independently of the session layer.
# Between sessions the instance is STOPPED (scripts/aws/rds-lifecycle.sh); for long gaps it is snapshotted
# and deleted, then re-created here from the snapshot with the same identifier (var.restore_snapshot_id).
#
#   terraform -chdir=terraform/database init -backend-config="bucket=aulara-tfstate-<account-id>"
#   terraform -chdir=terraform/database apply -var-file=../environments/dev.tfvars -var state_bucket=aulara-tfstate-<account-id>
terraform {
  required_version = ">= 1.11.0"
  required_providers {
    aws    = { source = "hashicorp/aws", version = "6.72.0" }
    random = { source = "hashicorp/random", version = "~> 3.9" }
  }
  backend "s3" {
    key          = "database/terraform.tfstate"
    region       = "us-east-1"
    encrypt      = true
    use_lockfile = true
  }
}

provider "aws" {
  region = var.region
  default_tags { tags = { Project = "aulara", Layer = "database", ManagedBy = "terraform" } }
  # Written by rds-lifecycle.sh stop (when AWS will auto-start the instance): not Terraform's to remove.
  ignore_tags { keys = ["aulara:stopped-at"] }
}

data "terraform_remote_state" "foundation" {
  backend = "s3"
  config  = { bucket = var.state_bucket, key = "foundation/terraform.tfstate", region = var.region }
}

locals {
  f = data.terraform_remote_state.foundation.outputs
}

resource "aws_db_subnet_group" "main" {
  name       = "aulara-db-subnets"
  subnet_ids = local.f.db_subnet_ids
}

resource "aws_db_parameter_group" "pg17" {
  name   = "aulara-postgres17"
  family = "postgres17"
  parameter {
    name         = "rds.force_ssl"
    value        = "1"              # every connection is TLS
    apply_method = "pending-reboot" # what RDS reports for it; "immediate" gave a diff on every plan
  }
  parameter {
    name  = "log_min_duration_statement"
    value = "1000"
  }
}

# Master credentials: used only by the one-off database init Job (creates the 6 databases and the
# NOSUPERUSER NOBYPASSRLS role aulara_app). The value lives in this layer's encrypted remote state.
resource "random_password" "master" {
  length           = 32
  special          = true
  override_special = "!#%*-_=+" # RDS forbids / @ " and space
}

resource "aws_db_instance" "main" {
  identifier     = var.db_identifier
  engine         = "postgres"
  engine_version = "17"
  instance_class = var.rds_instance_class
  multi_az       = false # Single-AZ in every environment

  availability_zone = var.db_availability_zone # us-east-1b, where the nodes and Jenkins run too

  allocated_storage     = var.rds_allocated_storage
  max_allocated_storage = 0 # storage autoscaling off (cost control)
  storage_type          = "gp3"
  storage_encrypted     = true

  username                    = "aulara_master"
  password                    = random_password.master.result
  manage_master_user_password = null

  db_subnet_group_name   = aws_db_subnet_group.main.name
  vpc_security_group_ids = [local.f.rds_security_group_id]
  parameter_group_name   = aws_db_parameter_group.pg17.name
  publicly_accessible    = false
  port                   = 5432

  backup_retention_period    = var.rds_backup_retention_days
  backup_window              = "03:00-03:30"
  maintenance_window         = "sun:04:00-sun:04:30"
  auto_minor_version_upgrade = true
  copy_tags_to_snapshot      = true
  deletion_protection        = var.rds_deletion_protection
  skip_final_snapshot        = false
  final_snapshot_identifier  = "${var.db_identifier}-final-terraform"
  apply_immediately          = true
  snapshot_identifier        = var.restore_snapshot_id == "" ? null : var.restore_snapshot_id

  performance_insights_enabled = false
  monitoring_interval          = 0

  lifecycle {
    # The instance is stopped/started and restored outside Terraform (rds-lifecycle.sh).
    ignore_changes = [snapshot_identifier]
  }
}
