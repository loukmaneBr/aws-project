# Persistent network: everything here is free (VPC, subnets, route tables, IGW, gateway endpoints, SGs).
# The NAT Gateway, its Elastic IP and the 0.0.0.0/0 route of the private subnets belong to the SESSION layer.

resource "aws_vpc" "main" {
  cidr_block           = var.vpc_cidr
  enable_dns_support   = true
  enable_dns_hostnames = true
  tags                 = { Name = "aulara-vpc" }
}

resource "aws_internet_gateway" "main" {
  vpc_id = aws_vpc.main.id
  tags   = { Name = "aulara-igw" }
}

# ---- public subnets: ALB, NAT Gateway (session), Jenkins only in the public-nodes fallback
resource "aws_subnet" "public" {
  count                   = 2
  vpc_id                  = aws_vpc.main.id
  cidr_block              = var.public_subnet_cidrs[count.index]
  availability_zone       = var.azs[count.index]
  map_public_ip_on_launch = false # nothing gets a public IP unless asked for explicitly
  tags = {
    Name                                        = "aulara-public-${substr(var.azs[count.index], -1, 1)}"
    Tier                                        = "public"
    "kubernetes.io/role/elb"                    = "1" # ALB controller: internet-facing load balancers
    "kubernetes.io/cluster/${var.cluster_name}" = "shared"
  }
}

# ---- private application subnets: EKS nodes and every pod (VPC CNI), EKS control-plane ENIs, Jenkins
resource "aws_subnet" "app" {
  count             = 2
  vpc_id            = aws_vpc.main.id
  cidr_block        = var.app_subnet_cidrs[count.index]
  availability_zone = var.azs[count.index]
  tags = {
    Name                                        = "aulara-app-${substr(var.azs[count.index], -1, 1)}"
    Tier                                        = "app"
    "kubernetes.io/role/internal-elb"           = "1"
    "kubernetes.io/cluster/${var.cluster_name}" = "shared"
  }
}

# ---- isolated database subnets: RDS only, no route to the internet at all
resource "aws_subnet" "db" {
  count             = 2
  vpc_id            = aws_vpc.main.id
  cidr_block        = var.db_subnet_cidrs[count.index]
  availability_zone = var.azs[count.index]
  tags              = { Name = "aulara-db-${substr(var.azs[count.index], -1, 1)}", Tier = "db" }
}

resource "aws_route_table" "public" {
  vpc_id = aws_vpc.main.id
  tags   = { Name = "aulara-public-rt" }
}

resource "aws_route" "public_internet" {
  route_table_id         = aws_route_table.public.id
  destination_cidr_block = "0.0.0.0/0"
  gateway_id             = aws_internet_gateway.main.id
}

resource "aws_route_table_association" "public" {
  count          = 2
  subnet_id      = aws_subnet.public[count.index].id
  route_table_id = aws_route_table.public.id
}

# One private route table per AZ. NO inline routes: the session layer adds 0.0.0.0/0 -> NAT as separate
# aws_route resources, so a foundation apply never removes them (and a session destroy never touches these).
resource "aws_route_table" "app" {
  count  = 2
  vpc_id = aws_vpc.main.id
  tags   = { Name = "aulara-app-rt-${substr(var.azs[count.index], -1, 1)}" }
}

resource "aws_route_table_association" "app" {
  count          = 2
  subnet_id      = aws_subnet.app[count.index].id
  route_table_id = aws_route_table.app[count.index].id
}

resource "aws_route_table" "db" {
  vpc_id = aws_vpc.main.id
  tags   = { Name = "aulara-db-rt" } # local route only
}

resource "aws_route_table_association" "db" {
  count          = 2
  subnet_id      = aws_subnet.db[count.index].id
  route_table_id = aws_route_table.db.id
}

# Free gateway endpoints: ECR image layers (served from S3), backups and DynamoDB audit writes bypass the NAT.
resource "aws_vpc_endpoint" "s3" {
  vpc_id            = aws_vpc.main.id
  service_name      = "com.amazonaws.${var.region}.s3"
  vpc_endpoint_type = "Gateway"
  route_table_ids   = concat(aws_route_table.app[*].id, [aws_route_table.public.id])
  tags              = { Name = "aulara-s3-endpoint" }
}

resource "aws_vpc_endpoint" "dynamodb" {
  vpc_id            = aws_vpc.main.id
  service_name      = "com.amazonaws.${var.region}.dynamodb"
  vpc_endpoint_type = "Gateway"
  route_table_ids   = concat(aws_route_table.app[*].id, [aws_route_table.public.id])
  tags              = { Name = "aulara-dynamodb-endpoint" }
}
