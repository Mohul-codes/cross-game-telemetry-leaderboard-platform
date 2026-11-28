# ADR 001: Synchronous gRPC vs. Asynchronous Kafka Communication Boundaries

- **Status**: Accepted
- **Date**: 2026-11-28
- **Decision Makers**: Platform Architecture

## Context

The Cross-Game Player Telemetry & Leaderboard Platform consists of six microservices that collaborate across both latency-sensitive request/response paths and high-throughput fan-out pipelines. Selecting a single communication paradigm for every interaction creates severe operational drawbacks:
- Using synchronous REST/gRPC fan-out from `match-service` to `statistics-service`, `leaderboard-service`, and `achievement-service` couples ingestion availability and tail latency to all downstream consumers and prevents independent replay.
- Using asynchronous Kafka for request-time validation (such as checking whether referenced players exist before accepting a match, or retrieving accepted friend IDs for a live friends leaderboard request) breaks request-time consistency and adds unacceptable complexity.

## Decision

We enforce a strict hybrid communication architecture with clear boundary rules:

1. **External Client Ingress -> HTTP/JSON via `api-gateway` (Port `8080`)**:
   - Browser/mobile/game-server clients communicate exclusively with Spring Cloud Gateway 5 over REST/JSON with RFC 9457 `ProblemDetail` errors.
2. **Synchronous Internal Service-to-Service Queries -> gRPC / Protobuf 3 (`com.telemetry.proto.v1`)**:
   - `match-service` -> `player-service:9081` (`PlayerService.ValidatePlayers`) with a strict **1,000 ms deadline**: rejects matches containing non-existent players with HTTP `422`, and fails fast with HTTP `503` + `Retry-After: 5` when `player-service` is unavailable.
   - `leaderboard-service` -> `player-service:9081` (`PlayerService.GetFriendIds`) with a strict **500 ms deadline**: fetches `ACCEPTED` friendships only for `ZMSCORE`-based friends leaderboard queries.
   - `leaderboard-service:9084` exposes `LeaderboardService.GetPlayerRank` for future internal callers requiring strongly-typed rank lookups.
3. **Asynchronous Post-Ingestion Fan-Out -> Apache Kafka (`match.completed.v1`, 6 partitions, JSON payloads)**:
   - `match-service` persists the match and an outbox row in a single ACID transaction, then publishes `MatchCompletedEvent` (keyed by `gameId`) asynchronously.
   - `statistics-service` (`statistics-group`), `leaderboard-service` (`leaderboard-group`), and `achievement-service` (`achievement-group`) independently consume `match.completed.v1` at their own pace.

## Alternatives Considered

- **REST over HTTP/1.1 between internal services**: Higher serialization overhead, weaker compile-time schema enforcement, and no built-in deadline propagation compared to Protobuf + gRPC.
- **Synchronous orchestration during match ingestion**: Any outage or slowness in Redis, `stats_db`, or `achievement_db` would stall or fail match ingestion.
- **Avro + Confluent Schema Registry for Kafka**: Adds an extra stateful infrastructure component, breaks the 16 GB RAM laptop target, and complicates debugging compared to versioned JSON records (`match.completed.v1` + `schemaVersion: 1`) shared via `common-events`.

## Consequences

### Positive
- Match ingestion remains fast and decoupled from downstream read-model storage outages.
- Strong compile-time contracts for internal RPCs via `common-proto` generated Java stubs.
- Independent consumer scaling (up to 6 replicas per consumer group matching the 6 partitions) and independent replay from Kafka offsets.
- Bounded tail latency on synchronous RPCs via explicit gRPC deadlines (`1s` validation, `500ms` friend lookup).

### Negative
- Downstream statistics, leaderboards, and achievements are **eventually consistent** (typically sub-second via the 200 ms outbox poller).
- Requires transactional outbox (ADR 004), consumer idempotency (ADR 002), and retry/DLT handling (ADR 005) to guarantee reliability under at-least-once delivery.
