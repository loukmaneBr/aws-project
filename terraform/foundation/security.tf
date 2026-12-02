# Persistent security groups referenced by other layers. Rules are separate resources (no inline rules), so
# the ALB controller and EKS can add their own rules to these groups without Terraform removing them.

resource "aws_security_group" "nodes" {
  name        = "aulara-nodes"
  description = "EKS worker nodes and pods (VPC CNI uses the node security group)"
  vpc_id      = aws_vpc.main.id
  # No kubernetes.io/cluster/<name> tag: the EKS cluster security group (also on the nodes) carries it, and the
  # AWS Load Balancer Controller requires exactly ONE tagged group per ENI to add its target rules.
  tags = { Name = "aulara-nodes" }
}

resource "aws_vpc_security_group_ingress_rule" "nodes_self" {
  security_group_id            = aws_security_group.nodes.id
  referenced_security_group_id = aws_security_group.nodes.id
  ip_protocol                  = "-1"
  description                  = "node-to-node and pod-to-pod"
}

resource "aws_vpc_security_group_egress_rule" "nodes_all" {
  security_group_id = aws_security_group.nodes.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
  description       = "ECR, AWS APIs, Resend, image registries (through the NAT)"
}

resource "aws_security_group" "rds" {
  name        = "aulara-rds"
  description = "PostgreSQL, reachable only from the EKS nodes"
  vpc_id      = aws_vpc.main.id
  tags        = { Name = "aulara-rds" }
}

resource "aws_vpc_security_group_ingress_rule" "rds_from_nodes" {
  security_group_id            = aws_security_group.rds.id
  referenced_security_group_id = aws_security_group.nodes.id
  from_port                    = 5432
  to_port                      = 5432
  ip_protocol                  = "tcp"
  description                  = "PostgreSQL from the EKS nodes only"
}

resource "aws_security_group" "jenkins" {
  name        = "aulara-jenkins"
  description = "Jenkins: NO inbound rule (admin through SSM port forwarding, GitHub through SCM polling)"
  vpc_id      = aws_vpc.main.id
  tags        = { Name = "aulara-jenkins" }
}

resource "aws_vpc_security_group_egress_rule" "jenkins_all" {
  security_group_id = aws_security_group.jenkins.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
  description       = "GitHub, ECR, EKS API, package repositories"
}
