# DEMO / final presentation — target <= $5 per 4-hour session (estimate ~ $3.15)
environment               = "demo"
node_count                = 3
node_max                  = 4    # Cluster Autoscaler or remediation Lambda bound
enable_jenkins            = true # Jenkins builds, pushes and deploys in every session (the only CI/CD path)
enable_container_insights = true
enable_alarms             = true
enable_cluster_autoscaler = false # set true only if the lab allows it (then keep remediation_enabled = false)
control_plane_log_types   = ["api", "audit"]
network_mode              = "private-nat"
rds_instance_class        = "db.t4g.small"
rds_multi_az              = true # converted and failover-tested during a REHEARSAL, not on presentation day
