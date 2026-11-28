# Cross-Game Player Telemetry & Leaderboard Platform

[![CI](https://github.com/Mohul-codes/cross-game-telemetry-leaderboard-platform/actions/workflows/ci.yml/badge.svg)](https://github.com/Mohul-codes/cross-game-telemetry-leaderboard-platform/actions/workflows/ci.yml)
[![Java 21](https://img.shields.io/badge/Java-21%20LTS-007396?logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Spring Boot 4.1.3](https://img.shields.io/badge/Spring%20Boot-4.1.3-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![Spring Cloud 2025.1.5](https://img.shields.io/badge/Spring%20Cloud-2025.1.5-6DB33F?logo=spring&logoColor=white)](https://spring.io/projects/spring-cloud)
[![Apache Kafka 4.4](https://img.shields.io/badge/Apache%20Kafka-4.4%20KRaft-231F20?logo=apachekafka&logoColor=white)](https://kafka.apache.org/)
[![PostgreSQL 17](https://img.shields.io/badge/PostgreSQL-17.12-4169E1?logo=postgresql&logoColor=white)](https://www.postgresql.org/)
[![Redis 7](https://img.shields.io/badge/Redis-7.4.12-DC382D?logo=redis&logoColor=white)](https://redis.io/)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

A production-oriented **Java 21 / Spring Boot 4.1.3** microservices monorepo that ingests multi-game match telemetry and powers real-time cross-game player profiles, statistics, global/regional/seasonal/friends leaderboards, and achievement tracking with end-to-end distributed tracing and failure recovery.

## Table of Contents

- [1. Project Overview & Problem Statement](#1-project-overview--problem-statement)
- [2. Core Capabilities](#2-core-capabilities)
- [3. System Architecture](#3-system-architecture)
- [4. Microservice Responsibilities & Modules](#4-microservice-responsibilities--modules)
- [5. Pinned Technology Stack](#5-pinned-technology-stack)
- [6. Communication Model, Event Flow & Failure Recovery](#6-communication-model--event-flow)
- [7. Database Isolation, Redis 53-Bit Scoring & Schema Design](#7-database-ownership--schema-design)
- [8. Local Setup & One-Command Run](#8-local-setup--one-command-run-16-gb-ram-optimized)
- [9. API Documentation, Auth & Sample Requests](#9-api-documentation-auth--sample-requests)
- [10. Testing & Verification](#10-testing--verification)
- [11. Observability & Performance Benchmarks](#11-observability--performance-benchmarks)
- [12. Deployment (AWS Single-EC2 & Kubernetes)](#12-deployment-aws-single-ec2--kubernetes)
- [13. Repository Layout, Known Limitations & Future Improvements](#13-known-limitations--future-improvements)

---

## 1. Project Overview & Problem Statement

Modern multiplayer game studios operate multiple titles (`valorant`, `apex-legends`, `ea-fc-25`, etc.) that emit high-frequency match completion telemetry. Building this as a monolithic CRUD application causes database write contention, couples match ingestion availability to downstream analytics, and degrades leaderboard query latency under peak load.

This platform solves those challenges as a **fully integrated distributed system** featuring:
- Synchronous edge security and gRPC player validation where request-time consistency is mandatory.
- Atomic **Transactional Outbox** ingestion (`match_db`) guaranteeing zero lost telemetry during broker outages.
- Independent **Apache Kafka 4.x (KRaft)** consumer groups with **at-least-once delivery**, deterministic **UUID v5** idempotency, non-blocking exponential retries, and Dead Letter Topic isolation.
- **Exact 53-bit IEEE-754 integer composite scoring** in Redis 7 Sorted Sets with atomic Lua updates and deterministic tie-breaking (earlier timestamp wins).
- **Strict database-per-service isolation** across 4 PostgreSQL 17 databases with least-privilege roles.
- **Full OpenTelemetry -> Tempo -> Prometheus -> Grafana** observability with W3C `traceparent` propagation across HTTP, gRPC, PostgreSQL outbox, and Kafka.

---

## 2. Core Capabilities

- **Player Registration & RS256 Authentication**: BCrypt password hashing, RS256 asymmetric JWTs (15-minute expiry), cross-game profiles, and bidirectional friendship workflows (`PENDING` / `ACCEPTED` / `DECLINED`).
- **Hardened Edge Gateway**: Spring Cloud Gateway 5 WebFlux (`spring.cloud.gateway.server.webflux.*`), `X-Player-*` spoofing header stripping, game-server `X-Api-Key` verification, JWT verification, strict HTTP `403` ownership checks on friends leaderboards, and Redis token-bucket rate limiting (plus `loadtest` profile).
- **Idempotent Match Ingestion**: `external_match_id` deduplication (`201 Created` vs `200 OK` with concurrent unique-constraint race recovery), 1-second deadline gRPC player validation (`422` missing IDs / `503` + `Retry-After` on outage), and `FOR UPDATE SKIP LOCKED` outbox publishing.
- **Real-Time Cross-Game Statistics**: Atomic PostgreSQL `ON CONFLICT DO UPDATE` aggregations with read-time `kdRatio` and `winRate` calculations.
- **Multi-Scope Leaderboards**: Global, regional, seasonal, player rank (`+/- 5` neighbors via `ZREVRANK`/`ZREVRANGE`), and `ZMSCORE`-backed friends leaderboards (500 ms gRPC `GetFriendIds`, zero `ZINTERSTORE`).
- **Strategy-Pattern Achievement Engine**: 6 seeded achievements (`FIRST_BLOOD`, `CENTURION_100_KILLS`, `WIN_STREAK_5`, `CROSS_GAME_VETERAN`, `FLAWLESS_VICTORY`, `ASSIST_MASTER_50`) with event-time win-streak protection against out-of-order delivery.

---

## 3. System Architecture

```mermaid
flowchart TB
    Client[Game Clients / Players] -->|HTTPS / REST + RS256 JWT| GW[api-gateway :8080<br/>Spring Cloud Gateway 5 WebFlux]
    GS[Game Servers] -->|POST /api/v1/matches/complete + X-Api-Key| GW

    GW -->|Rate Limit| Redis[(Redis 7.4.12<br/>Rate Limit + ZSET Leaderboards)]
    GW -->|/api/v1/auth, /players| PS[player-service :8081 / gRPC :9081]
    GW -->|/api/v1/matches| MS[match-service :8082]
    GW -->|/api/v1/stats| SS[statistics-service :8083]
    GW -->|/api/v1/leaderboards| LS[leaderboard-service :8084 / gRPC :9084]
    GW -->|/api/v1/achievements| AS[achievement-service :8085]

    MS -->|gRPC ValidatePlayers 1s deadline| PS
    LS -->|gRPC GetFriendIds 500ms deadline| PS

    PS --> PDB[(player_db<br/>PostgreSQL 17.12)]
    MS --> MDB[(match_db + outbox_events<br/>PostgreSQL 17.12)]
    SS --> SDB[(stats_db<br/>PostgreSQL 17.12)]
    AS --> ADB[(achievement_db<br/>PostgreSQL 17.12)]
    LS -->|Atomic Lua ZADD + ZMSCORE| Redis

    MDB -->|OutboxPublisher 200ms<br/>FOR UPDATE SKIP LOCKED + traceparent| Kafka[(Apache Kafka 4.4.0 KRaft<br/>match.completed.v1 · 6 partitions)]

    Kafka -->|statistics-group| SS
    Kafka -->|leaderboard-group| LS
    Kafka -->|achievement-group| AS
    Kafka -.->|Non-blocking retry 1s/2s/4s + DLT| DLT[(match.completed.v1.dlt)]

    GW & PS & MS & SS & LS & AS -->|OTLP gRPC :4317| OTEL[OTel Collector 0.149.0]
    OTEL --> Tempo[Grafana Tempo 2.10.10]
    GW & PS & MS & SS & LS & AS -->|/actuator/prometheus| Prom[Prometheus 3.16.0]
    Tempo & Prom --> Grafana[Grafana 12.4.16 :3000]
```

---

## 4. Microservice Responsibilities & Modules

| Module | Ports | Owned Store | Responsibility |
|---|---|---|---|
| `common-proto` | — | — | Frozen Protobuf 3 contracts (`com.telemetry.proto.v1`: `player.proto`, `leaderboard.proto`) & generated Java/gRPC stubs. |
| `common-events` | — | — | Frozen Java 21 Kafka event records (`MatchCompletedEvent`, `PlayerMatchResult`), deterministic UUID v5 `EventIdGenerator`, `TelemetryConstants`. |
| `api-gateway` | `8080` | Redis (rate limit) | Spring Cloud Gateway 5 WebFlux routing, `X-Player-*` stripping, API-key & RS256 JWT validation, `403` friends ownership check, token-bucket rate limiting. |
| `player-service` | `8081` (HTTP), `9081` (gRPC) | `player_db` | Registration, BCrypt login, RS256 JWT issuance, profiles, friendships, gRPC `PlayerService` (`GetPlayer`, `ValidatePlayers`, `GetFriendIds`). |
| `match-service` | `8082` | `match_db` | Match ingestion, 1s gRPC validation, `external_match_id` idempotency, atomic outbox persistence & `200 ms` `FOR UPDATE SKIP LOCKED` Kafka publishing. |
| `statistics-service` | `8083` | `stats_db` | `statistics-group` Kafka consumer, atomic `processed_events` dedup, atomic SQL `ON CONFLICT DO UPDATE` stats aggregation, cross-game & per-game read APIs. |
| `leaderboard-service` | `8084` (HTTP), `9084` (gRPC) | Redis 7 | `leaderboard-group` Kafka consumer, 53-bit composite score Lua updates, global/regional/seasonal/rank/friends queries, gRPC `LeaderboardService`. |
| `achievement-service` | `8085` | `achievement_db` | `achievement-group` Kafka consumer, 6 seeded achievements, strategy-pattern `AchievementRule` evaluators, event-time win-streak guard. |

---

## 5. Pinned Technology Stack

| Layer | Technology | Pinned Version |
|---|---|---|
| Language & Build | Java 21 LTS (Temurin) + Maven Wrapper (`./mvnw`) | `21` / Maven `3.9.9` |
| Framework | Spring Boot / Spring Framework 7 / Spring Security 7 | `4.1.3` |
| API Gateway | Spring Cloud (`spring-cloud-starter-gateway-server-webflux`) | `2025.1.5` (Gateway `5.0.5`) |
| RPC | Spring gRPC + Protobuf 3 + gRPC Java | `1.1.2` / `4.36.2` / `1.84.1` |
| Serialization | Jackson 3 (`tools.jackson.*`) | `3.1.8` |
| Messaging | Spring Kafka + Apache Kafka (KRaft) | `4.1.3` / `apache/kafka:4.4.0` |
| Databases & Cache | PostgreSQL + Flyway + Redis | `postgres:17.12-alpine` / `12.4.0` / `redis:7.4.12-alpine` |
| Auth | Nimbus JOSE+JWT (RS256) + BCrypt | `10.11` |
| Observability | OpenTelemetry Collector + Tempo + Prometheus + Grafana | `0.149.0` / `2.10.10` / `3.16.0` / `12.4.16` |
| Testing & Perf | JUnit 5 + Testcontainers 2 + k6 | `2.0.5` / `grafana/k6:1.8.3` |
| Deployment | Docker (`eclipse-temurin:21-jre-alpine`), K8s (`kubeconform 0.6.7`), Terraform + Caddy | `1.10.5` / `caddy:2.11.9-alpine` |

---

## 6. Communication Model & Event Flow

### Synchronous vs. Asynchronous Boundaries
- **HTTP/JSON**: External clients -> `api-gateway` -> downstream services (RFC 9457 `ProblemDetail` errors).
- **gRPC**: `match-service -> player-service:9081` (`ValidatePlayers`, 1s deadline); `leaderboard-service -> player-service:9081` (`GetFriendIds`, 500ms deadline); `leaderboard-service:9084` (`GetPlayerRank`).
- **Kafka**: `match.completed.v1` (6 partitions, key = `gameId`, JSON payload with `schemaVersion: 1`) + non-blocking `-retry-0/-1/-2` + `match.completed.v1.dlt`.

### Match Ingestion & Asynchronous Fan-Out Sequence

```mermaid
sequenceDiagram
    autonumber
    participant GS as Game Server
    participant GW as api-gateway (:8080)
    participant MS as match-service (:8082)
    participant PS as player-service (gRPC :9081)
    participant DB as match_db (PostgreSQL)
    participant K as Kafka (match.completed.v1)
    participant SS as statistics-service
    participant LS as leaderboard-service (Redis)
    participant AS as achievement-service

    GS->>GW: POST /api/v1/matches/complete (X-Api-Key, traceparent)
    GW->>MS: Forward validated request
    MS->>PS: gRPC ValidatePlayers(playerIds) [1s deadline]
    PS-->>MS: allValid = true
    MS->>DB: BEGIN TX: INSERT matches, match_player_results, outbox_events(traceparent) -> COMMIT
    MS-->>GW: 201 Created (MatchResponse)
    GW-->>GS: 201 Created

    loop Every 200ms (FOR UPDATE SKIP LOCKED)
        MS->>DB: SELECT unpublished outbox_events LIMIT 50
        MS->>K: Produce MatchCompletedEvent (key=gameId, header=traceparent, acks=all)
        K-->>MS: Broker Ack
        MS->>DB: UPDATE outbox_events SET published_at = NOW()
    end

    par Independent Consumer Groups
        K->>SS: statistics-group (ON CONFLICT dedup + atomic SQL upsert)
    and
        K->>LS: leaderboard-group (Atomic Lua SET NX + 53-bit ZADD)
    and
        K->>AS: achievement-group (ON CONFLICT dedup + 6 rules + win-streak guard)
    end
```

### Failure Recovery, Non-Blocking Retries & Dead Letter Topic Flow

```mermaid
flowchart LR
    Outbox[(match_db.outbox_events<br/>FOR UPDATE SKIP LOCKED)] -->|200ms poller · acks=all| Primary[match.completed.v1<br/>6 Partitions]
    Primary --> Consumer{Kafka Consumer<br/>stats / leaderboard / achievement}
    Consumer -->|Success + Idempotent Dedup| Store[(Postgres ON CONFLICT<br/>or Redis Lua SET NX)]
    Consumer -->|Transient Error| R0[match.completed.v1-retry-0<br/>Delay: 1s]
    R0 -->|Retry Fail| R1[match.completed.v1-retry-1<br/>Delay: 2s]
    R1 -->|Retry Fail| R2[match.completed.v1-retry-2<br/>Delay: 4s]
    R2 -->|Exhausted| DLT[match.completed.v1.dlt<br/>Dead Letter Topic]
    Consumer -->|Poison / Deserialization Error<br/>Immediate Bypass| DLT
```

---

## 7. Database Ownership & Schema Design

Four strictly isolated PostgreSQL databases (`player_db`, `match_db`, `stats_db`, `achievement_db`) each owned by a dedicated least-privilege user (`player_user`, `match_user`, `stats_user`, `achievement_user`), plus Redis 7 for `leaderboard-service` and `api-gateway` rate limiting.

### Database Isolation & Redis 53-Bit Composite Scoring Pipeline

```mermaid
flowchart TB
    subgraph PG["PostgreSQL 17.12 — Strict Database-per-Service Isolation"]
        direction LR
        P["player_db<br/>Role: player_user<br/>players · friendships"]
        M["match_db<br/>Role: match_user<br/>matches · results · outbox_events"]
        S["stats_db<br/>Role: stats_user<br/>processed_events · player_game_stats"]
        A["achievement_db<br/>Role: achievement_user<br/>achievements · player_achievements · streaks"]
    end

    subgraph REDIS["Redis 7.4.12 — Exact 53-Bit Composite ZSET Engine"]
        direction LR
        LUA["update_leaderboard.lua<br/>SET processed:lb:eventId NX EX 604800<br/>score = points * 2^27 + invertedTime"]
        ZSET["ZSET Scopes<br/>lb:game:global · region · season"]
        FR["Friends Query Path<br/>gRPC GetFriendIds (500ms) -> ZMSCORE"]
        LUA --> ZSET
        ZSET --> FR
    end
```

- Full ER diagrams for all 4 databases, index strategies, and HikariCP budgets: **[docs/DATABASE-DESIGN.md](docs/DATABASE-DESIGN.md)**
- Architecture Decision Records:
  - [ADR 001: Synchronous gRPC vs. Asynchronous Kafka](docs/adr/001-grpc-vs-kafka.md)
  - [ADR 002: Consumer Idempotency & Deterministic UUID v5 Event IDs](docs/adr/002-consumer-idempotency.md)
  - [ADR 003: 53-Bit Redis Composite Score & Kafka Replay Recovery](docs/adr/003-redis-leaderboard-encoding.md)
  - [ADR 004: Transactional Outbox Pattern](docs/adr/004-transactional-outbox.md)
  - [ADR 005: Non-Blocking Kafka Retries, DLT & Ordering Trade-Offs](docs/adr/005-retry-and-ordering.md)
- Failure recovery matrix (Scenarios A–D) & runbooks: **[docs/FAILURE-RECOVERY.md](docs/FAILURE-RECOVERY.md)**

---

## 8. Local Setup & One-Command Run (16 GB RAM Optimized)

### Prerequisites
- Docker Engine & Docker Compose v2 (`>= 2.20`)
- Java 21 LTS (optional for host builds; Dockerfiles build inside `eclipse-temurin:21-jdk-alpine`)
- `openssl`, `jq`, `curl`

### Step 1: Configure Environment & Generate RS256 Keys

```bash
cp .env.example .env
./infra/scripts/gen-jwt-keys.sh
```

> `infra/keys/*.pem` and `.env` are gitignored and must never be committed.

### Step 2: Launch Complete Platform (Infrastructure + All 6 Microservices)

```bash
docker compose --profile infra --profile apps up --build -d
./infra/scripts/wait-for-infra.sh
```

To start only infrastructure (PostgreSQL, Redis, Kafka, Kafka UI, OTel Collector, Tempo, Prometheus, Grafana) while running services in an IDE:

```bash
docker compose --profile infra up -d
```

### Local Service Endpoints
- **API Gateway**: `http://localhost:8080`
- **Grafana**: `http://localhost:3000` (auto-provisioned dashboard: *Cross-Game Telemetry Platform — Overview*)
- **Prometheus**: `http://localhost:9090`
- **Kafka UI**: `http://localhost:8090`
- **Grafana Tempo**: `http://localhost:3200`

---

## 9. API Documentation, Auth & Sample Requests

- **Unified OpenAPI 3.1 Specification**: **[docs/api/openapi.yaml](docs/api/openapi.yaml)**
- **Per-Service Swagger UI** (when running locally): `http://localhost:{8081..8085}/swagger-ui.html`

### Authentication Modes
1. **Players (`Authorization: Bearer <jwt>`)**: Register or log in via `/api/v1/auth/register` or `/api/v1/auth/login` to receive an RS256 JWT (15-minute expiry). `api-gateway` strips client-supplied `X-Player-*` headers, verifies the RSA signature, injects trusted `X-Player-Id`, and rejects cross-player friends leaderboard access with `403 Forbidden`.
2. **Game Servers (`X-Api-Key: <key>`)**: `POST /api/v1/matches/complete` validates the API key against `GAME_SERVER_API_KEYS` at `api-gateway`.

### Sample Requests

**1. Register a Player**
```bash
curl -s -X POST http://localhost:8080/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{
    "username": "nova_striker",
    "email": "nova@example.com",
    "password": "StrongPassword!2026",
    "displayName": "Nova Striker",
    "region": "NA"
  }' | jq .
```

**2. Ingest a Completed Match (Idempotent via `externalMatchId`)**
```bash
curl -s -X POST http://localhost:8080/api/v1/matches/complete \
  -H "Content-Type: application/json" \
  -H "X-Api-Key: change_me_valorant_key" \
  -d '{
    "externalMatchId": "val-na-2026-0001",
    "gameId": "valorant",
    "mode": "ranked",
    "region": "NA",
    "season": "S2026-Q4",
    "durationSeconds": 1840,
    "completedAt": "2026-11-28T12:00:00Z",
    "players": [
      {"playerId": "<PLAYER_A_UUID>", "kills": 24, "deaths": 0, "assists": 7, "score": 320, "placement": 1, "won": true},
      {"playerId": "<PLAYER_B_UUID>", "kills": 14, "deaths": 16, "assists": 4, "score": 180, "placement": 2, "won": false}
    ]
  }' | jq .
```

**3. Query Global Leaderboard & Player Rank (`+/- 5` Neighbors)**
```bash
curl -s "http://localhost:8080/api/v1/leaderboards/valorant/global?limit=10" \
  -H "Authorization: Bearer $TOKEN" | jq .

curl -s "http://localhost:8080/api/v1/leaderboards/valorant/players/$PLAYER_A_ID/rank" \
  -H "Authorization: Bearer $TOKEN" | jq .
```

---

## 10. Testing & Verification

### Unit & Integration Tests (Maven + Testcontainers 2)
```bash
./mvnw -B clean verify
```
- **Unit tests (`*Test.java`)**: Execute without Docker (`common-events`, `player-service`, `api-gateway`, `match-service`, `statistics-service`, `leaderboard-service`, `achievement-service`).
- **Integration tests (`*IT.java`)**: Run via Maven Failsafe with real PostgreSQL 17, Redis 7, and Apache Kafka 4 Testcontainers (`PlayerServiceIT`, `DatabaseIsolationIT`, `MatchOutboxRecoveryIT`, `StatisticsReliabilityIT`, `LeaderboardServiceIT`, `AchievementServiceIT`). Annotated with `@Testcontainers(disabledWithoutDocker = true)` so Docker-less build hosts still compile and run all unit tests cleanly while Docker-enabled hosts and GitHub Actions execute the full integration suite.

### End-to-End Smoke Test (16-Step Flow)
```bash
./scripts/e2e-smoke.sh
```
Verifies player registration, login, friendship creation & acceptance, match ingestion (`201`), idempotent replay (`200`), invalid player rejection (`422`), `403` ownership enforcement, statistics convergence, global/regional/seasonal/rank/friends leaderboards, achievement unlocks (`FIRST_BLOOD`, `FLAWLESS_VICTORY`), and Prometheus metrics endpoints.

---

## 11. Observability & Performance Benchmarks

### Observability (`infra/grafana/provisioning/dashboards/telemetry-overview.json`)
Auto-provisioned Grafana dashboard includes all 9 platform panels:
1. Matches Ingested / sec (`telemetry_matches_ingested_total`)
2. Match Ingestion Latency p50 / p95 / p99
3. Leaderboard Query Latency p50 / p95 / p99 (`leaderboard_query_latency_seconds`)
4. Kafka Consumer Lag (`kafka_consumer_fetch_manager_records_lag`)
5. Achievements Unlocked / min (`achievements_unlocked_total`)
6. HTTP Error Rate (4xx / 5xx)
7. JVM Heap Usage per Service
8. HikariCP Active vs. Max Connections
9. Redis Memory Usage & Commands / sec

> **Screenshot & Live Benchmark Status**: See [docs/images/README.md](docs/images/README.md) and [docs/BENCHMARKS.md](docs/BENCHMARKS.md). Live Docker/k6/Grafana execution was **BLOCKED** in the Docker-less build sandbox; no synthetic screenshots or fabricated benchmark numbers are included.

### Running Benchmarks on a Docker-Enabled Host
```bash
./load-tests/run-benchmarks.sh
```
Seeds 10,000 deterministic players directly into `player_db` (`load-tests/seed-10k-players.sql`), seeds 1,000+ matches strictly through `POST /api/v1/matches/complete` (`load-tests/seed-matches-via-api.js`) to populate `match_db`, `stats_db`, `achievement_db`, and Redis organically, switches `api-gateway` to the `loadtest` profile, and executes all 4 k6 scenarios (`match-ingestion.js`, `leaderboard-queries.js`, `stats-queries.js`, `mixed-traffic.js`).

---

## 12. Deployment (AWS Single-EC2 & Kubernetes)

```mermaid
flowchart TB
    Internet((HTTPS 443 / HTTP 80)) --> EIP[Elastic IP]
    EIP --> EC2[AWS EC2 t3.large · IMDSv2 · KMS EBS<br/>No SSH Port 22 · SSM Session Manager Only]

    subgraph EC2_Host[Single-EC2 AWS Runtime]
        Caddy[Caddy 2.11.9 Auto-TLS] --> GW[api-gateway :8080]
        GW --> Services[5 Spring Boot 4.1.3 Services<br/>Immutable SHA Images from ECR]
        Services --> Data[PostgreSQL 17 · Redis 7 · Kafka 4.4]
        Obs[OTel Collector · Tempo · Prometheus · Grafana<br/>127.0.0.1 Loopback Only]
    end

    ECR[(Amazon ECR<br/>6 Scanned Repos)] -.->|IAM Pull| Services
    SM[(AWS Secrets Manager)] -.->|SSM Deploy Fetch| EC2_Host
    Operator[Operator Workstation] -.->|AWS SSM Port-Forward :3000| Obs
```

### AWS Single-EC2 (Terraform + ECR + SSM + Secrets Manager + Caddy HTTPS)
- Complete architecture, IAM/Security Group hardening (no SSH port 22, IMDSv2, KMS-encrypted EBS, Secrets Manager), cost breakdown (~$69/mo on-demand), and teardown instructions: **[docs/AWS-DEPLOYMENT.md](docs/AWS-DEPLOYMENT.md)**
- Validation: `terraform -chdir=infra/aws/terraform fmt -check -recursive && terraform -chdir=infra/aws/terraform validate`

### Kubernetes (`k8s/`)
- Independent Deployment, Service, ConfigMap, Secrets template, and `autoscaling/v2` HPAs (`leaderboard-service` max 6 replicas matching Kafka partitions; `match-service` max 8 replicas).
- Validation: `kubeconform -strict -summary k8s/` (17/17 resources valid).

---

## 13. Known Limitations & Future Improvements

### Repository Layout
```text
.
├── .github/                  # GitHub Actions CI, Dependabot, PR & issue templates
├── common-proto/             # Protobuf 3 & gRPC Java contracts (com.telemetry.proto.v1)
├── common-events/            # Kafka payload records & deterministic UUID v5 generator
├── api-gateway/              # Spring Cloud Gateway 5 WebFlux (HTTP 8080, JWT, API key, rate limit)
├── player-service/           # Auth, RS256 JWT, profiles, friendships, gRPC server (8081 / 9081)
├── match-service/            # Match ingestion, 1s gRPC validation, transactional outbox (8082)
├── statistics-service/       # Kafka stats consumer, ON CONFLICT upserts, retry/DLT (8083)
├── leaderboard-service/      # Redis Lua 53-bit ZSET scoring, ZMSCORE friends, gRPC (8084 / 9084)
├── achievement-service/      # 6 seeded achievements, strategy rules, streak guard (8085)
├── infra/                    # Compose stack, Postgres isolation SQL, OTel/Tempo/Prom/Grafana, AWS Terraform
├── k8s/                      # Kubernetes deployments, services, configmap, secrets template, 2 HPAs
├── load-tests/               # 10k SQL player seed, API match seeder, 4 k6 load scenarios
├── scripts/                  # 16-step e2e smoke script & GitHub publish script
└── docs/                     # 5 ADRs, OpenAPI 3.1 spec, DB ER diagrams, failure recovery, AWS & benchmark docs
```

### Known Limitations
1. **At-Least-Once Eventual Consistency**: Downstream stats, leaderboards, and achievements converge asynchronously (~200 ms outbox poll + consumer latency).
2. **27-Bit Epoch Window (ADR 003)**: Redis composite tie-breaking covers `2026-01-01` through `2030-04-03` before requiring an epoch rollover on a seasonal reset.
3. **Out-of-Order Win-Streak Guard (ADR 005)**: Late-arriving historical wins (`completedAt < last_event_at`) are safely ignored for streak mutation rather than re-folding full match history.
4. **Single-EC2 AWS Topology**: Shared host is a single point of failure intended for cost-effective demos; HA production requires EKS/ECS + RDS Multi-AZ + ElastiCache + MSK.
5. **Deviation Log**: See [docs/DEVIATIONS.md](docs/DEVIATIONS.md) for full transparency on environment blockers encountered during autonomous verification.

### Future Improvements
- Debezium CDC outbox connector for sub-50 ms outbox propagation at >10k matches/sec.
- Periodic outbox & `processed_events` archival jobs partitioned by month.
- Dedicated player-facing WebSocket push notifications on achievement unlock and rank changes.
- Automated multi-region active-active leaderboard federation.

---

## License

Licensed under the [MIT License](LICENSE). See [SECURITY.md](SECURITY.md) for vulnerability reporting and [CONTRIBUTING.md](CONTRIBUTING.md) for contributor guidelines.
