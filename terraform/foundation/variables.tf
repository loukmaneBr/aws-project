variable "region" {
  type    = string
  default = "us-east-1"
}

variable "lab_role_name" {
  type        = string
  default     = "LabRole"
  description = "Existing AWS Academy role used by Lambda (no IAM role creation in the Learner Lab)."
}

# ---------------------------------------------------------------- network
variable "vpc_cidr" {
  type    = string
  default = "10.0.0.0/16"
}

variable "azs" {
  type        = list(string)
  default     = ["us-east-1a", "us-east-1b"]
  description = "Two AZs. Check zone IDs first: the EKS control plane does not support use1-az3."
  validation {
    condition     = length(var.azs) == 2
    error_message = "Exactly two Availability Zones."
  }
}

variable "public_subnet_cidrs" {
  type    = list(string)
  default = ["10.0.1.0/24", "10.0.2.0/24"]
}

variable "app_subnet_cidrs" {
  type    = list(string)
  default = ["10.0.11.0/24", "10.0.12.0/24"]
}

variable "db_subnet_cidrs" {
  type    = list(string)
  default = ["10.0.21.0/24", "10.0.22.0/24"]
}

variable "cluster_name" {
  type    = string
  default = "aulara"
}

# ---------------------------------------------------------------- domain / HTTPS (Namecheap DNS, no Route 53)
variable "domain_name" {
  type        = string
  description = "Registered domain managed at Namecheap, e.g. aulara.study"
}

variable "app_subdomain" {
  type        = string
  default     = "app"
  description = "The application is served at <app_subdomain>.<domain_name>. Must not be empty: the apex cannot be a CNAME."
  validation {
    condition     = length(var.app_subdomain) > 0
    error_message = "Use a subdomain (e.g. app): an apex record cannot point at the ALB with a CNAME."
  }
}

variable "extra_certificate_names" {
  type        = list(string)
  default     = []
  description = "Additional hostnames on the certificate (e.g. [\"grafana.aulara.study\"]). Each adds one validation CNAME."
}

variable "enable_https" {
  type        = bool
  default     = true
  description = "Create the ACM certificate (validated by CNAME records you add at Namecheap)."
}

variable "wait_for_certificate_validation" {
  type        = bool
  default     = false
  description = "true = apply blocks until ACM sees the Namecheap CNAMEs (set it on a second apply, after adding them)."
}

# ---------------------------------------------------------------- data / lifecycle
variable "ecr_keep_tagged_images" {
  type    = number
  default = 5
}

variable "backup_retention_days" {
  type    = number
  default = 30
}

variable "incident_retention_days" {
  type    = number
  default = 90
}

variable "alert_email" {
  type        = string
  default     = ""
  description = "Optional e-mail subscribed to aulara-alerts (confirm the subscription once; it persists)."
}

variable "remediation_enabled" {
  type        = bool
  default     = false
  description = "Lambda also scales the node group out by one (bounded) on a node-CPU alarm. Keep false when the Cluster Autoscaler runs."
}

variable "remediation_max_nodes" {
  type    = number
  default = 4
}
