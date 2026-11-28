# Security Policy

## Reporting a Vulnerability
If you discover a security vulnerability in this repository, please report it privately via GitHub Security Advisories or contact the repository maintainers directly. Do not open public issues for undisclosed vulnerabilities.

## Security Architecture Highlights
- **Authentication**: Player passwords are hashed with BCrypt. Access tokens use RS256 asymmetric signatures with a 15-minute expiration (`sub`, `region`, `roles`). Refresh tokens are intentionally out of scope for the initial release.
- **Key Management**: RSA private keys are generated out-of-band (`infra/scripts/gen-jwt-keys.sh`), mounted via environment-configured paths or AWS Secrets Manager, and strictly excluded from Git via `.gitignore`.
- **Gateway Header Hygiene**: `api-gateway` unconditionally strips client-supplied `X-Player-Id` and `X-Player-Region` headers prior to injecting verified claims from validated RS256 JWTs.
- **Game Server Ingestion**: `POST /api/v1/matches/complete` authenticates game servers via `X-Api-Key` using constant-time comparison against configured server keys.
- **Database Isolation**: Each JDBC microservice connects with a dedicated PostgreSQL user granted privileges exclusively on its own database (`player_db`, `match_db`, `stats_db`, `achievement_db`).
- **Cloud Hardening**: AWS deployments restrict ingress to HTTPS (443) and HTTP->HTTPS redirect (80), block public SSH (`0.0.0.0/0`), use AWS Systems Manager Session Manager for administrative access, and pull ECR images via IAM instance profile roles.
