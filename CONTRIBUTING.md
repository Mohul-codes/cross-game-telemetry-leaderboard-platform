# Contributing Guide

Thank you for contributing to the **Cross-Game Player Telemetry & Leaderboard Platform**.

## Engineering Standards
- **Java 21 & Spring Boot 4.1**: Use Java 21 `record` types for DTOs and Kafka payloads, constructor injection only, Jackson 3 (`tools.jackson`), and package-by-feature organization.
- **Database Ownership**: Never query or mutate another service's database. All schema changes must be delivered as Flyway migrations (`V{n}__{description}.sql`) with `spring.jpa.hibernate.ddl-auto=validate`.
- **Frozen Contracts**: Changes to `common-proto/*.proto` or `common-events` require an updated ADR or entry in `docs/DEVIATIONS.md` and a schema version bump (`match.completed.v2`) for breaking changes.
- **Reliability**: Kafka consumers must remain idempotent via `event_id` deduplication, use `@RetryableTopic` (1 initial + 3 retries at 1s/2s/4s, `.dlt`), and never use dual writes without the transactional outbox.

## Local Development Workflow
1. Generate local RS256 keys: `bash infra/scripts/gen-jwt-keys.sh`
2. Copy `.env.example` to `.env` and populate local passwords.
3. Start infrastructure: `docker compose -f infra/docker-compose.yml --profile infra up -d`
4. Run full build and test suite: `./mvnw -B clean verify`

## Commit Convention
Use [Conventional Commits](https://www.conventionalcommits.org/):
- `feat(match-service): add transactional outbox publisher`
- `fix(leaderboard-service): enforce composite score upper bound`
- `docs(adr): document Redis ZSET score encoding`
- `chore(infra): pin PostgreSQL 17.12 and Kafka 4.4.0 images`

## Pull Requests
- All unit tests and Testcontainers integration tests must pass.
- Update OpenAPI specs (`docs/api/`) when modifying REST endpoints.
- Never commit secrets, `.env` files, RSA private keys, or Terraform state.
