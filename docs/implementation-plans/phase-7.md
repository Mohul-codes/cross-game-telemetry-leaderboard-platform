# Phase 7 Implementation Plan — Docker, AWS Single-EC2 Deployment, Kubernetes & CI/CD

## Objective
Deliver production-grade multi-stage Dockerfiles for all six Spring Boot 4.1.3 services (using `-Djarmode=tools` extraction, non-root runtime user, `-Xms128m -Xmx256m`, 512 MB memory limit), complete the `apps` profile in `infra/docker-compose.yml`, build the complete single-EC2 AWS Terraform + ECR + Systems Manager + Secrets Manager + Caddy HTTPS deployment stack, create independent Kubernetes manifests with HPAs validated by `kubeconform`, and configure GitHub Actions CI.

## Expected Deliverables
- Six multi-stage Dockerfiles (`api-gateway`, `player-service`, `match-service`, `statistics-service`, `leaderboard-service`, `achievement-service`) using `eclipse-temurin:21-jre-alpine` and Spring Boot 4.1 `-Djarmode=tools` layered extraction.
- Updated `infra/docker-compose.yml` adding the `apps` profile for all six services (512 MB limit each, health checks, OTLP pointing to `otel-collector:4317`, mounted JWT keys).
- Complete AWS Terraform configuration under `infra/aws/terraform/`:
  `main.tf`, `providers.tf`, `variables.tf`, `outputs.tf`, `network.tf`, `security-groups.tf`, `compute.tf`, `iam.tf`, `storage.tf`, `secrets.tf`, `terraform.tfvars.example`.
- AWS deployment scripts & runtime config under `infra/aws/`:
  `deploy.sh`, `destroy.sh`, `docker-compose.aws.yml`, `Caddyfile`, `README.md`.
- Complete Kubernetes manifests under `k8s/`:
  `namespace.yaml`, `configmap.yaml`, `secrets.example.yaml`, 6 Deployments + 6 Services (liveness/readiness probes, resource requests/limits), `hpa-leaderboard-service.yaml`, `hpa-match-service.yaml`.
- `.github/workflows/ci.yml`, `.github/dependabot.yml`, `.github/PULL_REQUEST_TEMPLATE.md`, `.github/ISSUE_TEMPLATE/`.
- `docs/AWS-DEPLOYMENT.md`.

## Security & Cost Safety
- No SSH port 22 exposed to `0.0.0.0/0`; administrative access exclusively via AWS Systems Manager Session Manager.
- Only ports 80/443 exposed publicly via Caddy reverse proxy; Postgres/Redis/Kafka/Grafana remain strictly private.
- IAM instance role grants ECR pull, Secrets Manager read, SSM Session Manager, and CloudWatch Logs write (zero static AWS credentials on EC2).
- Terraform creates Secrets Manager containers without storing plaintext secret values in Terraform state.
- Live AWS provisioning is blocked unless BOTH usable AWS credentials AND `AWS_MAX_MONTHLY_USD` are explicitly configured; validated locally using `terraform fmt` and `terraform validate` / `kubeconform`.
