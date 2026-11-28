# Strict ingress: HTTPS (443) and HTTP->HTTPS redirect (80) ONLY.
# SSH (22), PostgreSQL (5432), Redis (6379), Kafka (9092/29092), Grafana (3000),
# Prometheus (9090), and internal service ports (8080-8085, 9081, 9084) are NOT exposed publicly.
# Administrative access is exclusively through AWS Systems Manager Session Manager.

resource "aws_security_group" "ec2_host" {
  name        = "${local.name_prefix}-ec2-sg"
  description = "Allow only HTTP/HTTPS to Caddy reverse proxy; all DB/Kafka/Redis/Grafana/SSH ports private"
  vpc_id      = aws_vpc.main.id

  ingress {
    description = "HTTP for ACME challenge and automatic HTTPS redirect"
    from_port   = 80
    to_port     = 80
    protocol    = "tcp"
    cidr_blocks = ["0.0.0.0/0"]
  }

  ingress {
    description = "HTTPS API Gateway traffic via Caddy"
    from_port   = 443
    to_port     = 443
    protocol    = "tcp"
    cidr_blocks = ["0.0.0.0/0"]
  }

  egress {
    description = "Outbound HTTPS for ECR pulls, SSM, Secrets Manager, and ACME"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }

  tags = {
    Name = "${local.name_prefix}-ec2-sg"
  }
}
