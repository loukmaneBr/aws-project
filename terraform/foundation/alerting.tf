# SNS topic + remediation Lambda: free when idle, so they live here (an e-mail subscription survives sessions).
# The CloudWatch ALARMS depend on the running cluster and belong to the session layer.

resource "aws_sns_topic" "alerts" {
  name = "aulara-alerts"
}

resource "aws_sns_topic_subscription" "email" {
  count     = var.alert_email == "" ? 0 : 1
  topic_arn = aws_sns_topic.alerts.arn
  protocol  = "email"
  endpoint  = var.alert_email
}

data "archive_file" "remediation" {
  type        = "zip"
  source_file = "${path.module}/lambda/remediation.py"
  output_path = "${path.module}/.build/remediation.zip"
}

resource "aws_cloudwatch_log_group" "remediation" {
  name              = "/aws/lambda/aulara-remediation"
  retention_in_days = 7
}

resource "aws_lambda_function" "remediation" {
  function_name    = "aulara-remediation"
  role             = data.aws_iam_role.lab.arn
  runtime          = "python3.13"
  handler          = "remediation.handler"
  filename         = data.archive_file.remediation.output_path
  source_code_hash = data.archive_file.remediation.output_base64sha256
  timeout          = 30
  memory_size      = 128
  environment {
    variables = {
      INCIDENTS_TABLE     = aws_dynamodb_table.incidents.name
      REPORT_BUCKET       = aws_s3_bucket.backups.id
      CLUSTER_NAME        = var.cluster_name
      REMEDIATION_ENABLED = tostring(var.remediation_enabled)
      MAX_NODES           = tostring(var.remediation_max_nodes)
      COOLDOWN_MINUTES    = "30"
    }
  }
  depends_on = [aws_cloudwatch_log_group.remediation]
}

resource "aws_lambda_permission" "sns" {
  statement_id  = "AllowSnsInvoke"
  action        = "lambda:InvokeFunction"
  function_name = aws_lambda_function.remediation.function_name
  principal     = "sns.amazonaws.com"
  source_arn    = aws_sns_topic.alerts.arn
}

resource "aws_sns_topic_subscription" "remediation" {
  topic_arn = aws_sns_topic.alerts.arn
  protocol  = "lambda"
  endpoint  = aws_lambda_function.remediation.arn
}
