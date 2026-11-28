## Summary
<!-- Concise explanation of what changed and why. -->

## Modules Affected
- [ ] `common-proto`
- [ ] `common-events`
- [ ] `api-gateway`
- [ ] `player-service`
- [ ] `match-service`
- [ ] `statistics-service`
- [ ] `leaderboard-service`
- [ ] `achievement-service`
- [ ] `infra/` / `k8s/` / `docs/`

## Contract & Invariant Checklist
- [ ] Frozen gRPC (`com.telemetry.proto.v1`) and Kafka (`match.completed.v1`) contracts preserved or formally versioned.
- [ ] Database-per-service isolation maintained (no cross-database SQL or shared credentials).
- [ ] No Spring Boot 3-era starters, Jackson 2 (`com.fasterxml.jackson`) imports, or unpinned image tags introduced.
- [ ] No secrets, `.env`, private keys, or Terraform state committed.
- [ ] Relevant ADRs / OpenAPI / docs updated if behavior changed.

## Verification Evidence
<!-- Paste exact commands and results (`./mvnw -B verify`, `kubeconform`, `terraform validate`, etc.). -->
