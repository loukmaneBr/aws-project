# Jenkins controller — the only CI/CD path (build, test, scan, push to ECR, deploy to EKS) in DEV and DEMO.
# Session-scoped like the cluster: created by every `apply`, destroyed by every `destroy`.
#   - t3.medium in the private app subnet of var.workload_az (us-east-1b), NO inbound rule
#   - UI:     aws ssm start-session --target <id> --document-name AWS-StartPortForwardingSession \
#               --parameters '{"portNumber":["8080"],"localPortNumber":["8080"]}'   then http://localhost:8080
#   - Login:  user admin, password in SSM /aulara/jenkins/admin-password (generated at the first boot ever)
#   - GitHub: SCM polling (outbound only) with the token in SSM /aulara/jenkins/github-token (private repo)
#   - AWS:    LabInstanceProfile (no keys): ECR push, S3 state read, SSM secrets, EKS through the private
#             endpoint (LabRole access entry)
# Fully configured at boot from jenkins/casc/aulara.yaml (configuration as code): admin user, credentials and
# the `aulara` pipeline job. Its first poll starts a build that deploys the session (see the Jenkinsfile).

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
  subnet_id              = local.public_nodes ? local.f.public_subnet_ids[local.zi] : local.f.app_subnet_ids[local.zi]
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
    plugins        = file("${path.module}/../../jenkins/plugins.txt")
    casc           = file("${path.module}/../../jenkins/casc/aulara.yaml")
    build_on_start = file("${path.module}/../../jenkins/init.groovy.d/build-on-start.groovy")
    cluster_name   = local.f.cluster_name
    region         = var.region
    environment    = var.environment
    ecr_registry   = local.f.ecr_registry
    state_bucket   = var.state_bucket
    repo_url       = var.jenkins_repo_url
    repo_branch    = var.jenkins_repo_branch
  })

  tags       = { Name = "aulara-jenkins" }
  depends_on = [aws_route.app_default]

  # The AMI lookup is "most recent": when Amazon publishes a new AL2023 image during a session, a re-run of
  # `lab.sh up` must not replace the running Jenkins (seen in a real re-run). Every session creates a new
  # instance anyway, so it still gets the latest image at the next `up` after a `down`.
  lifecycle { ignore_changes = [ami] }
}
