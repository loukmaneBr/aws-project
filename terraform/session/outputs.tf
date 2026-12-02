output "cluster_name" { value = aws_eks_cluster.main.name }
output "cluster_endpoint" { value = aws_eks_cluster.main.endpoint }
output "kubeconfig_command" {
  value = "aws eks update-kubeconfig --name ${aws_eks_cluster.main.name} --region ${var.region}"
}
output "node_group" { value = aws_eks_node_group.main.node_group_name }
output "nat_public_ip" { value = local.public_nodes ? "" : aws_eip.nat[0].public_ip }
output "network_mode" { value = var.network_mode }
output "vpc_id" { value = local.f.vpc_id }
output "jenkins_instance_id" { value = var.enable_jenkins ? aws_instance.jenkins[0].id : "" }
output "jenkins_ui_command" {
  value = var.enable_jenkins ? "aws ssm start-session --target ${aws_instance.jenkins[0].id} --document-name AWS-StartPortForwardingSession --parameters '{\"portNumber\":[\"8080\"],\"localPortNumber\":[\"8080\"]}'" : "Jenkins disabled (enable_jenkins = false)"
}
output "jenkins_admin_password_command" {
  value = "aws ssm get-parameter --name /aulara/jenkins/admin-password --with-decryption --query Parameter.Value --output text   # user: admin"
}
