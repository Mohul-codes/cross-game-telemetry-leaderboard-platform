# Secrets Manager containers ONLY — plaintext secret values are NEVER written to Terraform code or state.
# Populate secret versions out-of-band via AWS CLI inside deploy.sh or operator terminal before starting the stack.

resource "aws_secretsmanager_secret" "app_env" {
  name                    = "${local.name_prefix}/app-env"
  description             = "Database passwords, Redis password, and game-server API keys (JSON key/value map)"
  recovery_window_in_days = 7
}

resource "aws_secretsmanager_secret" "jwt_private_key" {
  name                    = "${local.name_prefix}/jwt-private-key"
  description             = "RS256 PKCS#8 private PEM key mounted read-only into player-service"
  recovery_window_in_days = 7
}

resource "aws_secretsmanager_secret" "jwt_public_key" {
  name                    = "${local.name_prefix}/jwt-public-key"
  description             = "RS256 X.509 public PEM key mounted read-only into api-gateway and player-service"
  recovery_window_in_days = 7
}
