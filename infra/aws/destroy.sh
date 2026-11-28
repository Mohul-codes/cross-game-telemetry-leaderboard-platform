#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TF_DIR="${SCRIPT_DIR}/terraform"

AWS_REGION="${AWS_REGION:-us-east-1}"
DOMAIN_NAME="${DOMAIN_NAME:-api.telemetry.example.com}"
IMAGE_TAG="${IMAGE_TAG:-0000000}"
AWS_MAX_MONTHLY_USD="${AWS_MAX_MONTHLY_USD:-160}"

echo "Destroying single-EC2 AWS infrastructure in region ${AWS_REGION}..."
terraform -chdir="${TF_DIR}" destroy -auto-approve \
  -var="aws_region=${AWS_REGION}" \
  -var="domain_name=${DOMAIN_NAME}" \
  -var="image_tag=${IMAGE_TAG}" \
  -var="max_monthly_cost_usd=${AWS_MAX_MONTHLY_USD}"
echo "Teardown complete."
