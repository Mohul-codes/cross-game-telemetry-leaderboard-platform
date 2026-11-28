locals {
  name_prefix = "${var.project_name}-${var.environment}"
  services = toset([
    "api-gateway",
    "player-service",
    "match-service",
    "statistics-service",
    "leaderboard-service",
    "achievement-service"
  ])
}

data "aws_caller_identity" "current" {}

resource "aws_ecr_repository" "services" {
  for_each             = local.services
  name                 = "${var.project_name}/${each.key}"
  image_tag_mutability = "IMMUTABLE"

  image_scanning_configuration {
    scan_on_push = true
  }

  encryption_configuration {
    encryption_type = "AES256"
  }
}

resource "aws_ecr_lifecycle_policy" "services" {
  for_each   = aws_ecr_repository.services
  repository = each.value.name

  policy = jsonencode({
    rules = [
      {
        rulePriority = 1
        description  = "Retain last 10 immutable SHA-tagged images"
        selection = {
          tagStatus   = "any"
          countType   = "imageCountMoreThan"
          countNumber = 10
        }
        action = {
          type = "expire"
        }
      }
    ]
  })
}

resource "aws_cloudwatch_log_group" "platform" {
  name              = "/aws/ec2/${local.name_prefix}"
  retention_in_days = 14
}

resource "aws_budgets_budget" "monthly_cost_alert" {
  count        = var.budget_alert_email != "" ? 1 : 0
  name         = "${local.name_prefix}-monthly-budget"
  budget_type  = "COST"
  limit_amount = tostring(var.max_monthly_cost_usd)
  limit_unit   = "USD"
  time_unit    = "MONTHLY"

  notification {
    comparison_operator        = "GREATER_THAN"
    threshold                  = 80
    threshold_type             = "PERCENTAGE"
    notification_type          = "ACTUAL"
    subscriber_email_addresses = [var.budget_alert_email]
  }
}
