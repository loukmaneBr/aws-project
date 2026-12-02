# Foundation (created once). Domain registered at Namecheap; DNS stays at Namecheap (no Route 53).
domain_name   = "aulara.study" # <-- your Namecheap domain
app_subdomain = "app"          # application URL: https://app.aulara.study
enable_https  = true
# extra_certificate_names       = ["grafana.aulara.study"]
# wait_for_certificate_validation = true   # second apply, after adding the CNAMEs at Namecheap
alert_email         = ""    # optional
remediation_enabled = false # true only when the Cluster Autoscaler is NOT used
