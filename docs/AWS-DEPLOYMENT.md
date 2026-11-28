# AWS Deployment Guide (Single-EC2 + ECR + SSM + Secrets Manager + Caddy HTTPS)

## Current Deployment Status

> **Live AWS Deployment Status: `BLOCKED` (Environment Limitation)**
>
> No AWS credentials (`AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY` / AWS SSO profile) and no `AWS_MAX_MONTHLY_USD` budget cap were provided in the autonomous execution environment, and Docker is unavailable in the sandbox for ECR image pushes.
>
> All Terraform configurations (`infra/aws/terraform/*.tf`), runtime composition (`infra/aws/docker-compose.aws.yml`), TLS reverse proxy (`infra/aws/Caddyfile`), and automation scripts (`infra/aws/deploy.sh`, `infra/aws/destroy.sh`) are implemented and statically verified via `terraform fmt -check`, `terraform init -backend=false`, `terraform validate`, and `bash -n`.

---

## 1. Architecture Overview

The AWS deployment targets a cost-conscious single-host production-like environment designed for portfolio demos and interview walkthroughs without incurring NAT Gateway, EKS, RDS, or MSK baseline charges:

```
Internet (HTTPS 443 / HTTP 80)
   │
   ▼
Elastic IP ──► EC2 Instance (t3.large, 2 vCPU / 8 GiB RAM, 40 GiB gp3 EBS)
                ├── Caddy 2.11.9 (TLS 1.2/1.3 auto-ACME + reverse proxy)
                │     └──► api-gateway:8080 (only public backend ingress)
                ├── Spring Boot 4.1.3 Services (ECR images, pinned immutable SHA)
                │     ├── player-service:8081 / gRPC:9081
                │     ├── match-service:8082
                │     ├── statistics-service:8083
                │     ├── leaderboard-service:8084 / gRPC:9084
                │     └── achievement-service:8085
                ├── Stateful Engines (EBS-backed Docker volumes, loopback/internal only)
                │     ├── PostgreSQL 17.12 (4 isolated DBs + 4 least-privilege roles)
                │     ├── Redis 7.4.12 (AOF + password auth)
                │     └── Apache Kafka 4.4.0 (KRaft single broker, 6 partitions)
                └── Observability Stack (bound to 127.0.0.1 only; access via SSM port-forward)
                      ├── OpenTelemetry Collector 0.149.0
                      ├── Grafana Tempo 2.10.10
                      ├── Prometheus 3.16.0
                      └── Grafana 12.4.16 (127.0.0.1:3000)
```

### Security Controls
- **No SSH Port 22**: Security Group allows inbound TCP `80` and `443` only. All host administration uses AWS Systems Manager (SSM) Session Manager over IAM instance profile (`AmazonSSMManagedInstanceCore`).
- **Private Service Ports**: Ports `5432`, `6379`, `9092`, `3000`, `8080-8085`, `9081`, `9084`, `9090`, `3200` are never exposed in the Security Group.
- **IMDSv2 Required**: `http_tokens = "required"` enforced on the EC2 launch specification.
- **Encrypted Storage**: Root 40 GiB `gp3` EBS volume is KMS/AES-256 encrypted at rest.
- **Secrets Manager**: Application secrets (`DB passwords`, `Redis password`, `GAME_SERVER_API_KEYS`, `Grafana admin password`, RS256 `jwt-private.pem` / `jwt-public.pem`) live in AWS Secrets Manager and are fetched by the EC2 instance role at deploy time; zero secrets exist in Git or Terraform state.
- **ECR Image Scanning**: All 6 private ECR repositories enforce `scan_on_push = true`, `IMMUTABLE` tags, and lifecycle cleanup keeping the latest 10 tagged images.

---

## 2. Prerequisites

1. AWS CLI v2 authenticated to the target account (`aws sts get-caller-identity`).
2. Terraform `>= 1.10.0` (validated with `1.10.5`).
3. Docker Engine with Buildx enabled locally (for building and pushing `linux/amd64` images to ECR).
4. Optional custom domain pointing an `A` record at the provisioned Elastic IP (otherwise Caddy falls back to self-signed HTTPS or `:80` depending on `SITE_ADDRESS`).

---

## 3. Provisioning Infrastructure

```bash
cd infra/aws/terraform
cp terraform.tfvars.example terraform.tfvars
# Edit terraform.tfvars (region, instance_type, domain_name, budget_limit_usd)

terraform init
terraform plan -out=tfplan
terraform apply tfplan
```

Capture the outputs:
- `instance_id`
- `public_ip`
- `ecr_repository_urls`
- `secrets_manager_arn`
- `ssm_grafana_port_forward_command`

---

## 4. Populating Secrets Manager

Generate RS256 keys locally (never commit `infra/keys/*.pem`):

```bash
./infra/scripts/gen-jwt-keys.sh
```

Populate the Secrets Manager secret created by Terraform (replace placeholder values with strong generated secrets):

```bash
SECRET_ARN=$(terraform -chdir=infra/aws/terraform output -raw secrets_manager_arn)

jq -n \
  --arg player_pw "$(openssl rand -base64 24)" \
  --arg match_pw "$(openssl rand -base64 24)" \
  --arg stats_pw "$(openssl rand -base64 24)" \
  --arg ach_pw "$(openssl rand -base64 24)" \
  --arg redis_pw "$(openssl rand -base64 24)" \
  --arg grafana_pw "$(openssl rand -base64 20)" \
  --arg api_keys "valorant-$(openssl rand -hex 16),apex-$(openssl rand -hex 16),fifa-$(openssl rand -hex 16)" \
  --rawfile jwt_priv infra/keys/jwt-private.pem \
  --rawfile jwt_pub infra/keys/jwt-public.pem \
  '{
    PLAYER_DB_PASSWORD: $player_pw,
    MATCH_DB_PASSWORD: $match_pw,
    STATS_DB_PASSWORD: $stats_pw,
    ACHIEVEMENT_DB_PASSWORD: $ach_pw,
    REDIS_PASSWORD: $redis_pw,
    GRAFANA_ADMIN_PASSWORD: $grafana_pw,
    GAME_SERVER_API_KEYS: $api_keys,
    JWT_PRIVATE_KEY_PEM: $jwt_priv,
    JWT_PUBLIC_KEY_PEM: $jwt_pub
  }' | aws secretsmanager put-secret-value \
       --secret-id "$SECRET_ARN" \
       --secret-string file:///dev/stdin
```

---

## 5. Building Images & Deploying via SSM

```bash
./infra/aws/deploy.sh
```

`deploy.sh` performs:
1. Reads Terraform outputs (`aws_region`, `instance_id`, `ecr_registry`, `secrets_manager_arn`).
2. Builds all 6 Docker images with `--platform linux/amd64` tagged with the current Git commit SHA (`git rev-parse --short=12 HEAD`).
3. Authenticates Docker to ECR and pushes all 6 immutable tags.
4. Executes an AWS SSM Run Command on the EC2 host to:
   - Fetch secrets from Secrets Manager into `/opt/telemetry/.env` (mode `0600`) and `/opt/telemetry/keys/jwt-{private,public}.pem` (`0600` / `0644`).
   - Authenticate host Docker to ECR, pull all 6 SHA-pinned images, and run `docker compose -f /opt/telemetry/docker-compose.aws.yml up -d`.
5. Verifies `https://<domain>/actuator/health` (or `http://<public_ip>/actuator/health`).

---

## 6. Accessing Grafana & Observability via SSM Port Forwarding

Grafana and Prometheus bind strictly to `127.0.0.1` on the EC2 host. Access Grafana securely without exposing port 3000 to the internet:

```bash
INSTANCE_ID=$(terraform -chdir=infra/aws/terraform output -raw instance_id)
aws ssm start-session \
  --target "$INSTANCE_ID" \
  --document-name AWS-StartPortForwardingSession \
  --parameters '{"portNumber":["3000"],"localPortNumber":["3000"]}'
```

Then open `http://localhost:3000` locally.

---

## 7. Monthly Cost Estimate (`us-east-1`, On-Demand)

| Resource | Specification | Est. Monthly Cost (USD) |
|---|---|---|
| EC2 `t3.large` | 2 vCPU, 8 GiB RAM, 730 hrs/mo | ~$60.74 |
| EBS `gp3` | 40 GiB, 3,000 IOPS baseline | ~$3.20 |
| Elastic IP | Attached to running EC2 | ~$3.65 |
| AWS Secrets Manager | 1 secret + API calls | ~$0.45 |
| Amazon ECR | 6 repos, < 5 GiB total storage | ~$0.50 |
| Data Transfer Out | < 10 GiB/mo demo traffic | ~$0.90 |
| **Estimated Total** | | **~$69.44 / month** |

> Tip: For short portfolio demos, stop the EC2 instance when idle or run `./infra/aws/destroy.sh` immediately after verification to reduce costs to near $0.

---

## 8. Known Architectural Limitations (Single-EC2 Topology)

1. **Single Point of Failure (SPOF)**: All 6 services, PostgreSQL, Redis, and Kafka share one EC2 host and one EBS volume. Multi-AZ failover requires migrating to EKS/ECS + RDS Multi-AZ + ElastiCache + MSK (the `k8s/` manifests provide the workload layer for Kubernetes migration).
2. **Memory Headroom**: 8 GiB RAM (`t3.large`) supports functional demos and moderate load tests; sustained high-throughput benchmarking benefits from `t3.xlarge` (16 GiB RAM).
3. **Database Backups**: Automated EBS snapshots or `pg_dump` to S3 are not enabled by default to avoid extra storage spend.

---

## 9. Troubleshooting

- **Inspect host logs via SSM**:
  ```bash
  aws ssm start-session --target "$INSTANCE_ID"
  sudo docker compose -f /opt/telemetry/docker-compose.aws.yml ps
  sudo docker compose -f /opt/telemetry/docker-compose.aws.yml logs --tail=100 api-gateway
  ```
- **Caddy ACME certificate failure**: Verify DNS `A` record points to `public_ip` and ports `80`/`443` are reachable. For IP-only testing without a domain, set `domain_name = ""` so Caddy serves HTTP on `:80`.
- **ECR pull authorization expired**: Re-run `./infra/aws/deploy.sh` or refresh `aws ecr get-login-password` on the host.

---

## 10. Clean Teardown

Destroy all provisioned AWS resources (EC2, Elastic IP, VPC/IGW/Subnets, Security Group, IAM role/profile, ECR repositories, Secrets Manager secret) with one command:

```bash
./infra/aws/destroy.sh
```
