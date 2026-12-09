variable "region" {
  type    = string
  default = "us-east-1"
}

variable "state_bucket" {
  type        = string
  description = "Remote state bucket (bootstrap output), used to read the foundation outputs."
}

variable "db_identifier" {
  type    = string
  default = "aulara-db"
}

variable "db_availability_zone" {
  type        = string
  default     = "us-east-1b" # where aulara-db already runs: a different value would replace the instance
  description = "AZ of the Single-AZ RDS instance; the session layer's workload_az must match it."
}

variable "rds_instance_class" {
  type    = string
  default = "db.t4g.small" # ~200 connections: 9 pools x 10 + rolling surge fit (db.t4g.micro does not)
}

variable "rds_allocated_storage" {
  type    = number
  default = 20
}

variable "rds_backup_retention_days" {
  type    = number
  default = 1
}

variable "rds_deletion_protection" {
  type    = bool
  default = true
}

variable "restore_snapshot_id" {
  type        = string
  default     = ""
  description = "Re-create the instance from this snapshot (after a snapshot-and-delete gap)."
}

# Shared environment file keys (environments/*.tfvars) that this layer does not use.
variable "environment" {
  type    = string
  default = "dev"
}
variable "node_count" {
  type    = number
  default = 2
}
variable "node_max" {
  type    = number
  default = 2
}
variable "enable_jenkins" {
  type    = bool
  default = true
}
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
variable "control_plane_log_types" {
  type    = list(string)
  default = []
}
variable "network_mode" {
  type    = string
  default = "private-nat"
}
