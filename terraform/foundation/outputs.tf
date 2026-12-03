output "vpc_id" { value = aws_vpc.main.id }
output "vpc_cidr" { value = aws_vpc.main.cidr_block }
output "azs" { value = var.azs }
output "public_subnet_ids" { value = aws_subnet.public[*].id }
output "app_subnet_ids" { value = aws_subnet.app[*].id }
output "db_subnet_ids" { value = aws_subnet.db[*].id }
output "app_route_table_ids" { value = aws_route_table.app[*].id }
output "nodes_security_group_id" { value = aws_security_group.nodes.id }
output "rds_security_group_id" { value = aws_security_group.rds.id }
output "jenkins_security_group_id" { value = aws_security_group.jenkins.id }
output "cluster_name" { value = var.cluster_name }
output "lab_role_arn" { value = data.aws_iam_role.lab.arn }

output "ecr_registry" {
  value = "${data.aws_caller_identity.current.account_id}.dkr.ecr.${var.region}.amazonaws.com"
}
output "ecr_repositories" { value = { for k, r in aws_ecr_repository.app : k => r.repository_url } }
output "backups_bucket" { value = local.backups_bucket } # created by scripts/aws/bootstrap-buckets.sh
output "audit_table" { value = aws_dynamodb_table.audit.name }
output "incidents_table" { value = aws_dynamodb_table.incidents.name }
output "alerts_topic_arn" { value = aws_sns_topic.alerts.arn }

# ---------------------------------------------------------------- HTTPS / Namecheap
output "app_domain" {
  value       = local.app_fqdn
  description = "Public hostname of the application."
}

output "acm_certificate_arn" {
  value       = var.enable_https ? aws_acm_certificate.app[0].arn : ""
  description = "Used by the ALB Ingress (alb.ingress.kubernetes.io/certificate-arn)."
}

output "acm_certificate_status" {
  value = var.enable_https ? aws_acm_certificate.app[0].status : "disabled"
}

output "namecheap_certificate_validation_records" {
  value       = local.validation_records
  description = "Add each one at Namecheap > Domain List > Manage > Advanced DNS > Add New Record (CNAME). Keep them: ACM renews with them."
}

output "namecheap_instructions" {
  value = var.enable_https ? join("\n", concat(
    ["Namecheap > ${var.domain_name} > Advanced DNS > ADD NEW RECORD (type CNAME Record), once:"],
    [for r in local.validation_records : "  Host: ${r.namecheap_host}   Value: ${r.value}   TTL: Automatic   (validates ${r.for_name})"],
    ["Every session, after the deployment prints the ALB hostname:",
    "  Host: ${var.app_subdomain}   Value: <ALB DNS name>   TTL: 1 min   (CNAME, replaces the previous value)"]
  )) : "HTTPS disabled"
}
