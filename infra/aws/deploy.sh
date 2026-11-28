#!/usr/bin/env bash
set -euo pipefail

# =============================================================================
# Automated Single-EC2 AWS Deployment Workflow
# Safety Gate: Refuses to create billable infrastructure unless BOTH:
#   1. Usable AWS credentials are already configured
#   2. AWS_MAX_MONTHLY_USD is explicitly provided in the environment
# =============================================================================

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
TF_DIR="${SCRIPT_DIR}/terraform"

SERVICES=(
  "api-gateway"
  "player-service"
  "match-service"
  "statistics-service"
  "leaderboard-service"
  "achievement-service"
)

echo "=== 1. Checking prerequisites (aws, terraform, docker, git) ==="
for cmd in aws terraform docker git jq; do
  command -v "${cmd}" >/dev/null 2>&1 || { echo "ERROR: ${cmd} is required" >&2; exit 1; }
done

echo "=== 2. Verifying AWS account identity and region ==="
AWS_REGION="${AWS_REGION:-$(aws configure get region || true)}"
[[ -n "${AWS_REGION}" ]] || { echo "ERROR: AWS_REGION is not configured" >&2; exit 1; }
AWS_ACCOUNT_ID="$(aws sts get-caller-identity --query Account --output text)"
echo "Authenticated AWS Account: ${AWS_ACCOUNT_ID} (Region: ${AWS_REGION})"

echo "=== 3. Checking mandatory monthly cost limit ==="
if [[ -z "${AWS_MAX_MONTHLY_USD:-}" ]]; then
  echo "BLOCKED: AWS_MAX_MONTHLY_USD must be set explicitly before provisioning billable AWS resources." >&2
  echo "Note: AWS Budget alerts are NOT a hard spending cap." >&2
  exit 1
fi
if [[ -z "${DOMAIN_NAME:-}" ]]; then
  echo "BLOCKED: DOMAIN_NAME must be set for public HTTPS TLS termination via Caddy." >&2
  exit 1
fi

IMAGE_TAG="$(git -C "${REPO_ROOT}" rev-parse --short=12 HEAD)"
ECR_REGISTRY="${AWS_ACCOUNT_ID}.dkr.ecr.${AWS_REGION}.amazonaws.com"
echo "Using immutable Git SHA image tag: ${IMAGE_TAG}"

echo "=== 4. Validating Terraform configuration ==="
terraform -chdir="${TF_DIR}" init -input=false
terraform -chdir="${TF_DIR}" validate

echo "=== 5. Provisioning ECR repositories first ==="
terraform -chdir="${TF_DIR}" apply -auto-approve \
  -target=aws_ecr_repository.services \
  -var="aws_region=${AWS_REGION}" \
  -var="domain_name=${DOMAIN_NAME}" \
  -var="image_tag=${IMAGE_TAG}" \
  -var="max_monthly_cost_usd=${AWS_MAX_MONTHLY_USD}"

echo "=== 6-7. Building and pushing immutable SHA-tagged images to ECR ==="
aws ecr get-login-password --region "${AWS_REGION}" | docker login --username AWS --password-stdin "${ECR_REGISTRY}"
for svc in "${SERVICES[@]}"; do
  IMAGE_URI="${ECR_REGISTRY}/telemetry-platform/${svc}:${IMAGE_TAG}"
  echo "Building ${IMAGE_URI}..."
  docker build -f "${REPO_ROOT}/${svc}/Dockerfile" -t "${IMAGE_URI}" "${REPO_ROOT}"
  docker push "${IMAGE_URI}"
done

echo "=== 8-9. Provisioning EC2, VPC, EBS, IAM, and Secrets Manager containers ==="
terraform -chdir="${TF_DIR}" apply -auto-approve \
  -var="aws_region=${AWS_REGION}" \
  -var="domain_name=${DOMAIN_NAME}" \
  -var="image_tag=${IMAGE_TAG}" \
  -var="max_monthly_cost_usd=${AWS_MAX_MONTHLY_USD}"

INSTANCE_ID="$(terraform -chdir="${TF_DIR}" output -raw instance_id)"
PUBLIC_IP="$(terraform -chdir="${TF_DIR}" output -raw public_ip)"
HTTPS_ENDPOINT="$(terraform -chdir="${TF_DIR}" output -raw https_api_endpoint)"

echo "=== 10-14. Bootstrapping remote stack over AWS Systems Manager (no SSH) ==="
aws ssm wait instance-information-status --instance-id "${INSTANCE_ID}" 2>/dev/null || sleep 20
aws ssm send-command \
  --region "${AWS_REGION}" \
  --instance-ids "${INSTANCE_ID}" \
  --document-name "AWS-RunShellScript" \
  --parameters commands="[
    \"set -euo pipefail\",
    \"aws ecr get-login-password --region ${AWS_REGION} | docker login --username AWS --password-stdin ${ECR_REGISTRY}\",
    \"aws secretsmanager get-secret-value --region ${AWS_REGION} --secret-id telemetry-platform-prod/jwt-private-key --query SecretString --output text > /opt/telemetry/keys/jwt-private.pem && chmod 600 /opt/telemetry/keys/jwt-private.pem\",
    \"aws secretsmanager get-secret-value --region ${AWS_REGION} --secret-id telemetry-platform-prod/jwt-public-key --query SecretString --output text > /opt/telemetry/keys/jwt-public.pem && chmod 644 /opt/telemetry/keys/jwt-public.pem\",
    \"aws secretsmanager get-secret-value --region ${AWS_REGION} --secret-id telemetry-platform-prod/app-env --query SecretString --output text | jq -r 'to_entries[] | \\\"\\(.key)=\\(.value)\\\"' > /opt/telemetry/.env && chmod 600 /opt/telemetry/.env\",
    \"cd /opt/telemetry/infra/aws && ECR_REGISTRY=${ECR_REGISTRY} IMAGE_TAG=${IMAGE_TAG} DOMAIN_NAME=${DOMAIN_NAME} docker compose --env-file /opt/telemetry/.env -f docker-compose.aws.yml pull && ECR_REGISTRY=${ECR_REGISTRY} IMAGE_TAG=${IMAGE_TAG} DOMAIN_NAME=${DOMAIN_NAME} docker compose --env-file /opt/telemetry/.env -f docker-compose.aws.yml up -d\"
  ]" >/dev/null

echo "=== 15. Waiting for HTTPS health check (${HTTPS_ENDPOINT}/actuator/health/readiness) ==="
for _ in $(seq 1 40); do
  if curl -sf "${HTTPS_ENDPOINT}/actuator/health/readiness" >/dev/null 2>&1; then
    echo "Application is healthy at ${HTTPS_ENDPOINT}"
    break
  fi
  sleep 5
done

echo "=== 16. Running End-to-End Smoke Test against ${HTTPS_ENDPOINT} ==="
GATEWAY_URL="${HTTPS_ENDPOINT}" bash "${REPO_ROOT}/scripts/e2e-smoke.sh"

echo "=== DEPLOYMENT COMPLETE ==="
echo "Instance ID: ${INSTANCE_ID} (SSM: aws ssm start-session --target ${INSTANCE_ID})"
echo "Elastic IP:  ${PUBLIC_IP}"
echo "HTTPS API:   ${HTTPS_ENDPOINT}"
echo "Grafana SSM Tunnel: aws ssm start-session --target ${INSTANCE_ID} --document-name AWS-StartPortForwardingSession --parameters '{\"portNumber\":[\"3000\"],\"localPortNumber\":[\"3000\"]}'"
