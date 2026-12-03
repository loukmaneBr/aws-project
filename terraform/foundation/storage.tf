# ECR, the backups bucket and the DynamoDB tables: kept between sessions (cents per month).

locals {
  images = ["api-gateway", "organization-service", "user-service", "course-service", "session-service",
  "subscription-service", "payment-service", "notification-service", "frontend"]
}

resource "aws_ecr_repository" "app" {
  for_each             = toset(local.images)
  name                 = "aulara-${each.key}"
  image_tag_mutability = "MUTABLE"
  image_scanning_configuration { scan_on_push = true }
  encryption_configuration { encryption_type = "AES256" }
}

resource "aws_ecr_lifecycle_policy" "app" {
  for_each   = aws_ecr_repository.app
  repository = each.value.name
  policy = jsonencode({
    rules = [
      {
        rulePriority = 1
        description  = "Untagged layers expire after 1 day"
        selection    = { tagStatus = "untagged", countType = "sinceImagePushed", countUnit = "days", countNumber = 1 }
        action       = { type = "expire" }
      },
      {
        rulePriority = 2
        description  = "Keep the most recent tagged images (git-commit tags pushed by Jenkins)"
        selection    = { tagStatus = "tagged", tagPatternList = ["*"], countType = "imageCountMoreThan", countNumber = var.ecr_keep_tagged_images }
        action       = { type = "expire" }
      }
    ]
  })
}

# ---- backups (MongoDB archives, Redis revocations, DLQ exports) and incident reports
# The bucket is created by scripts/aws/bootstrap-buckets.sh (AWS CLI), NOT here: Terraform's aws_s3_bucket
# always reads the Object Lock configuration, which the AWS Academy service control policy denies
# (s3:GetBucketObjectLockConfiguration). Versioning, encryption, TLS-only policy and lifecycle are set there.
locals {
  backups_bucket = "aulara-backups-${data.aws_caller_identity.current.account_id}"
}

# ---- DynamoDB (on-demand: ~$0 at this volume)
resource "aws_dynamodb_table" "audit" {
  name         = "aulara-audit" # organization-service audit mirror (pk ORG#<id>, sk <instant>#<uuid>)
  billing_mode = "PAY_PER_REQUEST"
  hash_key     = "pk"
  range_key    = "sk"
  attribute {
    name = "pk"
    type = "S"
  }
  attribute {
    name = "sk"
    type = "S"
  }
  point_in_time_recovery { enabled = false }
  server_side_encryption { enabled = true }
}

resource "aws_dynamodb_table" "incidents" {
  name         = "aulara-incidents" # written by the remediation Lambda
  billing_mode = "PAY_PER_REQUEST"
  hash_key     = "pk"
  range_key    = "sk"
  attribute {
    name = "pk"
    type = "S"
  }
  attribute {
    name = "sk"
    type = "S"
  }
  server_side_encryption { enabled = true }
}
