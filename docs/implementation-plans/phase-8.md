# Phase 8 Implementation Plan — Architecture Decision Records, Database & Recovery Docs, OpenAPI, and Final Verification

## 1. Expected Deliverables
1. Five Architecture Decision Records (`docs/adr/`):
   - `001-grpc-vs-kafka.md` — Synchronous gRPC vs. Asynchronous Kafka boundary decisions.
   - `002-consumer-idempotency.md` — Deterministic UUID v5 `eventId` + atomic SQL/Lua deduplication.
   - `003-redis-leaderboard-encoding.md` — Exact 53-bit integer IEEE-754 composite score, tie-breaking, and full Redis rebuild procedure via Kafka replay.
   - `004-transactional-outbox.md` — Postgres outbox table with `FOR UPDATE SKIP LOCKED`, atomic match persistence, and W3C `traceparent` propagation.
   - `005-retry-and-ordering.md` — Non-blocking `@RetryableTopic` exponential backoff, DLT routing, poison-message bypass, and event-time win-streak semantics.
2. `docs/FAILURE-RECOVERY.md` — Comprehensive failure-mode matrix covering Scenarios A, B, C, and D, at-least-once delivery trade-offs, and recovery runbooks.
3. `docs/DATABASE-DESIGN.md` — Complete database ownership specification across all 4 isolated PostgreSQL databases (`player_db`, `match_db`, `stats_db`, `achievement_db`) with Mermaid ER diagrams, indexes, constraints, transaction boundaries, and HikariCP sizing.
4. `docs/api/openapi.yaml` — Synchronized OpenAPI 3.1.0 contract for all public API Gateway REST endpoints, RS256 Bearer / `X-Api-Key` security schemes, and RFC 9457 `ProblemDetail` responses.
5. Comprehensive root `README.md` covering all 24 architecture, operational, security, testing, observability, benchmarking, cloud deployment, and limitation sections.
6. Final `docs/DEVIATIONS.md` update reflecting exact environment blockers and verification outcomes.

## 2. Files & Modules Affected
- `docs/implementation-plans/phase-8.md`
- `docs/adr/001-grpc-vs-kafka.md` through `docs/adr/005-retry-and-ordering.md`
- `docs/FAILURE-RECOVERY.md`
- `docs/DATABASE-DESIGN.md`
- `docs/api/openapi.yaml`
- `README.md`
- `docs/DEVIATIONS.md`

## 3. Architectural Decisions
- Every contract documented in `docs/api/openapi.yaml`, `docs/DATABASE-DESIGN.md`, and `README.md` is verified directly against the implemented Java 21 controllers, Flyway SQL migrations, `.proto` contracts, and Lua scripts.
- All diagrams use standard Mermaid syntax (`flowchart`, `sequenceDiagram`, `erDiagram`) renderable directly on GitHub.
- Zero fabricated runtime metrics, screenshots, or deployment claims — all blocked items are labeled transparently with root causes.

## 4. Security & Hygiene Checks
- Confirm zero secrets, private keys (`*.pem`), `.env`, or Terraform state files are tracked in Git.
- Verify `./mvnw -B clean verify`, `kubeconform -strict -summary k8s/`, and `terraform validate` all exit 0 before final commit.

## 5. Acceptance Criteria
- All 5 ADRs exist and address their required trade-offs and recovery strategies.
- `docs/DATABASE-DESIGN.md` includes Mermaid ER diagrams for all 4 service databases.
- `docs/FAILURE-RECOVERY.md` documents Scenarios A–D and at-least-once semantics accurately.
- `docs/api/openapi.yaml` matches all gateway routes and DTOs.
- Root `README.md` is complete, accurate, and honest.
