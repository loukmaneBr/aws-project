# Temporary outbound access for the private application subnets: ONE NAT Gateway in var.workload_az (the AZ of
# the nodes, Jenkins and RDS) + its Elastic IP + a default route in each private route table. All destroyed with
# the session (~$0.045/h + $0.005/h). Single point of failure for egress, like the rest of the single-AZ
# workloads. ECR layers, backups and DynamoDB use the free gateway endpoints instead.

resource "aws_eip" "nat" {
  count  = local.public_nodes ? 0 : 1
  domain = "vpc"
  tags   = { Name = "aulara-nat-eip" }
}

resource "aws_nat_gateway" "main" {
  count         = local.public_nodes ? 0 : 1
  allocation_id = aws_eip.nat[0].id
  subnet_id     = local.f.public_subnet_ids[local.zi]
  tags          = { Name = "aulara-nat" }
}

resource "aws_route" "app_default" {
  count                  = local.public_nodes ? 0 : 2
  route_table_id         = local.f.app_route_table_ids[count.index]
  destination_cidr_block = "0.0.0.0/0"
  nat_gateway_id         = aws_nat_gateway.main[0].id
}
