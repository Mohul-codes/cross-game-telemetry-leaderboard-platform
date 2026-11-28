variable "project_name" {
  description = "Prefix used for AWS resource naming"
  type        = string
  default     = "telemetry-platform"
}

variable "environment" {
  description = "Deployment environment label"
  type        = string
  default     = "prod"
}

variable "aws_region" {
  description = "AWS region for single-EC2 deployment"
  type        = string
  default     = "us-east-1"
}

variable "vpc_cidr" {
  description = "VPC CIDR block"
  type        = string
  default     = "10.42.0.0/16"
}

variable "public_subnet_cidr" {
  description = "Public subnet CIDR block hosting the single EC2 instance"
  type        = string
  default     = "10.42.1.0/24"
}

variable "instance_type" {
  description = "EC2 instance type (target ~4 vCPU / 16 GiB RAM such as t3.xlarge or m6i.xlarge)"
  type        = string
  default     = "t3.xlarge"
}

variable "root_volume_size_gb" {
  description = "Root EBS gp3 volume size in GiB"
  type        = number
  default     = 30
}

variable "data_volume_size_gb" {
  description = "Dedicated persistent EBS gp3 data volume size in GiB for Postgres/Redis/Kafka/Tempo"
  type        = number
  default     = 60
}

variable "domain_name" {
  description = "Public DNS hostname terminated with HTTPS via Caddy (required for TLS)"
  type        = string
}

variable "image_tag" {
  description = "Immutable Git commit SHA tag for all six application ECR images (never use latest)"
  type        = string

  validation {
    condition     = var.image_tag != "latest" && length(var.image_tag) >= 7
    error_message = "image_tag must be an immutable Git commit SHA (at least 7 chars) and never 'latest'."
  }
}

variable "max_monthly_cost_usd" {
  description = "Explicit monthly cost budget threshold (USD) for AWS Budgets notification (note: alerts are not hard caps)"
  type        = number
}

variable "budget_alert_email" {
  description = "Optional email recipient for AWS Budgets threshold alerts"
  type        = string
  default     = ""
}
