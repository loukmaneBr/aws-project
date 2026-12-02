# Temporary outbound access for the private application subnets: ONE NAT Gateway (AZ a) + its Elastic IP +
# a default route in each private route table. All destroyed with the session (~$0.045/h + $0.005/h).
# Limitations (documented): single point of failure for egress, AZ-b traffic crosses AZs, AZ-a loss cuts
# egress for both AZs. ECR layers, backups and DynamoDB use the free gateway endpoints instead.

resource "aws_eip" "nat" {
  count  = local.public_nodes ? 0 : 1
  domain = "vpc"
  tags   = { Name = "aulara-nat-eip" }
}

resource "aws_nat_gateway" "main" {
  count         = local.public_nodes ? 0 : 1
  allocation_id = aws_eip.nat[0].id
  subnet_id     = local.f.public_subnet_ids[0]
  tags          = { Name = "aulara-nat" }
}

resource "aws_route" "app_default" {
  count                  = local.public_nodes ? 0 : 2
  route_table_id         = local.f.app_route_table_ids[count.index]
  destination_cidr_block = "0.0.0.0/0"
  nat_gateway_id         = aws_nat_gateway.main[0].id
}
