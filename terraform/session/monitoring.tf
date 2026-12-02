# CloudWatch alarms -> SNS aulara-alerts (foundation) -> Lambda aulara-remediation (records the incident;
# optionally scales the node group). Alarms depend on the running cluster, so they live in the session layer.

resource "aws_cloudwatch_metric_alarm" "node_cpu" {
  count               = var.enable_alarms ? 1 : 0
  alarm_name          = "aulara-node-cpu-high" # "node-cpu" lets the Lambda recognise a scale-out candidate
  alarm_description   = "EKS worker nodes average CPU above 75 % for 3 minutes"
  namespace           = "AWS/EC2"
  metric_name         = "CPUUtilization"
  dimensions          = { AutoScalingGroupName = aws_eks_node_group.main.resources[0].autoscaling_groups[0].name }
  statistic           = "Average"
  period              = 60
  evaluation_periods  = 3
  threshold           = 75
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = [local.f.alerts_topic_arn]
  ok_actions          = [local.f.alerts_topic_arn]
}

resource "aws_cloudwatch_metric_alarm" "rds_cpu" {
  count               = var.enable_alarms ? 1 : 0
  alarm_name          = "aulara-rds-cpu-high"
  alarm_description   = "RDS CPU above 80 % for 5 minutes"
  namespace           = "AWS/RDS"
  metric_name         = "CPUUtilization"
  dimensions          = { DBInstanceIdentifier = local.db.db_identifier }
  statistic           = "Average"
  period              = 60
  evaluation_periods  = 5
  threshold           = 80
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = [local.f.alerts_topic_arn]
}

resource "aws_cloudwatch_metric_alarm" "rds_connections" {
  count               = var.enable_alarms ? 1 : 0
  alarm_name          = "aulara-rds-connections-high"
  alarm_description   = "More than 150 database connections (db.t4g.small allows ~200)"
  namespace           = "AWS/RDS"
  metric_name         = "DatabaseConnections"
  dimensions          = { DBInstanceIdentifier = local.db.db_identifier }
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 3
  threshold           = 150
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = [local.f.alerts_topic_arn]
}
