# Persistent ACM certificate for <app_subdomain>.<domain_name>, validated through CNAME records that YOU add
# at Namecheap (no Route 53, no Namecheap API). ACM certificates are free; the certificate is kept between
# sessions and renewed automatically as long as the validation CNAMEs stay in place at Namecheap.
#
# Flow:
#   1. terraform apply                 -> output `namecheap_certificate_validation_records`
#   2. add those CNAME records at Namecheap (Advanced DNS)
#   3. optional: terraform apply -var wait_for_certificate_validation=true   (waits until ACM says ISSUED)
# The ALB (session layer, created by the AWS Load Balancer Controller) uses the certificate ARN.

locals {
  app_fqdn = "${var.app_subdomain}.${var.domain_name}"
}

resource "aws_acm_certificate" "app" {
  count                     = var.enable_https ? 1 : 0
  domain_name               = local.app_fqdn
  subject_alternative_names = var.extra_certificate_names
  validation_method         = "DNS"
  key_algorithm             = "RSA_2048"

  options { certificate_transparency_logging_preference = "ENABLED" }

  lifecycle { create_before_destroy = true }
  tags = { Name = "aulara-${var.app_subdomain}" }
}

resource "aws_acm_certificate_validation" "app" {
  count                   = var.enable_https && var.wait_for_certificate_validation ? 1 : 0
  certificate_arn         = aws_acm_certificate.app[0].arn
  validation_record_fqdns = [for o in aws_acm_certificate.app[0].domain_validation_options : o.resource_record_name]
  timeouts { create = "60m" }
}

locals {
  # Namecheap's "Host" field is relative to the domain and has no trailing dot:
  #   _3f1c….app.aulara.study.  ->  _3f1c….app
  validation_records = var.enable_https ? [
    for o in aws_acm_certificate.app[0].domain_validation_options : {
      for_name       = o.domain_name
      type           = o.resource_record_type
      namecheap_host = trimsuffix(trimsuffix(o.resource_record_name, "."), ".${var.domain_name}")
      value          = trimsuffix(o.resource_record_value, ".")
    }
  ] : []
}
