# Optional Jenkins controller (enable_jenkins): t3.medium in private app subnet A, NO inbound rule.
#   - UI:     aws ssm start-session --target <id> --document-name AWS-StartPortForwardingSession \
#               --parameters '{"portNumber":["8080"],"localPortNumber":["8080"]}'   then http://localhost:8080
#   - GitHub: SCM polling (outbound only) — no public webhook endpoint
#   - AWS:    LabInstanceProfile (no keys); EKS access through the private endpoint (LabRole access entry)
# The image is built on the instance from the repository's jenkins/Dockerfile + plugins.txt, WITHOUT the
# local-only unsecured init script: the setup wizard stays on (initial password: see terraform/README.md).

data "aws_ami" "al2023" {
  count       = var.enable_jenkins ? 1 : 0
  most_recent = true
  owners      = ["amazon"]
  filter {
    name   = "name"
    values = ["al2023-ami-2023.*-x86_64"]
  }
}

resource "aws_instance" "jenkins" {
  count                  = var.enable_jenkins ? 1 : 0
  ami                    = data.aws_ami.al2023[0].id
  instance_type          = var.jenkins_instance_type
  subnet_id              = local.public_nodes ? local.f.public_subnet_ids[0] : local.f.app_subnet_ids[0]
  vpc_security_group_ids = [local.f.jenkins_security_group_id]
  iam_instance_profile   = data.aws_iam_instance_profile.lab.name

  associate_public_ip_address = local.public_nodes

  metadata_options {
    http_tokens                 = "required"
    http_put_response_hop_limit = 2 # the Jenkins container uses the instance role
  }

  root_block_device {
    volume_size           = 40
    volume_type           = "gp3"
    encrypted             = true
    delete_on_termination = true
  }

  user_data_replace_on_change = true
  user_data = templatefile("${path.module}/jenkins-user-data.sh.tftpl", {
    plugins      = file("${path.module}/../../jenkins/plugins.txt")
    cluster_name = local.f.cluster_name
    region       = var.region
  })

  tags       = { Name = "aulara-jenkins" }
  depends_on = [aws_route.app_default]
}
