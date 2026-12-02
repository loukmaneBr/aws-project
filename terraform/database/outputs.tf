output "db_identifier" { value = aws_db_instance.main.identifier }
output "db_host" { value = aws_db_instance.main.address }
output "db_port" { value = aws_db_instance.main.port }
output "db_subnet_group" { value = aws_db_subnet_group.main.name }
output "db_security_group_id" { value = local.f.rds_security_group_id }
output "master_username" { value = aws_db_instance.main.username }
output "master_password" {
  value     = random_password.master.result
  sensitive = true
}
