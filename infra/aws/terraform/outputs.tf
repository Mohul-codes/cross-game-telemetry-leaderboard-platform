output "instance_id" {
  description = "EC2 instance ID (use with aws ssm start-session --target <instance_id>)"
  value       = aws_instance.platform.id
}

output "public_ip" {
  description = "Elastic IP address to point DNS A record for domain_name"
  value       = aws_eip.platform.public_ip
}

output "https_api_endpoint" {
  description = "Public HTTPS API Gateway endpoint terminated by Caddy"
  value       = "https://${var.domain_name}"
}

output "ecr_repository_urls" {
  description = "Map of service name to private ECR repository URL"
  value       = { for k, v in aws_ecr_repository.services : k => v.repository_url }
}

output "secret_arns" {
  description = "ARNs of Secrets Manager secrets to populate out-of-band"
  value = {
    app_env         = aws_secretsmanager_secret.app_env.arn
    jwt_private_key = aws_secretsmanager_secret.jwt_private_key.arn
    jwt_public_key  = aws_secretsmanager_secret.jwt_public_key.arn
  }
}

output "cloudwatch_log_group" {
  description = "CloudWatch log group for EC2 deployment logs"
  value       = aws_cloudwatch_log_group.platform.name
}
