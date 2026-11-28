#!/usr/bin/env bash
set -euo pipefail

# Creates a new GitHub repository under your authenticated GitHub CLI (`gh`) account
# and pushes the full Phases 0–8 conventional commit history.
#
# Usage:
#   ./scripts/publish-to-github.sh [repo-name] [--public|--private]
#
# Example:
#   ./scripts/publish-to-github.sh cross-game-telemetry-leaderboard-platform --public

REPO_NAME="${1:-cross-game-telemetry-leaderboard-platform}"
VISIBILITY="${2:---public}"

if [[ "$VISIBILITY" != "--public" && "$VISIBILITY" != "--private" ]]; then
  echo "Error: visibility must be --public or --private (got: $VISIBILITY)" >&2
  exit 1
fi

if ! command -v gh >/dev/null 2>&1; then
  echo "Error: GitHub CLI (gh) is not installed. Install from https://cli.github.com/" >&2
  exit 1
fi

if ! gh auth status >/dev/null 2>&1; then
  echo "Error: GitHub CLI is not authenticated. Run 'gh auth login' first." >&2
  exit 1
fi

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

if [[ -n "$(git status --porcelain)" ]]; then
  echo "Error: working tree has uncommitted changes. Commit or stash before publishing." >&2
  exit 1
fi

# Safety check: refuse to push if any private keys or local secrets are tracked.
if git ls-files | grep -Eq '(\.pem$|\.tfstate|^\.env$|k8s/secrets\.yaml$)'; then
  echo "Error: sensitive files detected in git index. Aborting push." >&2
  exit 1
fi

DESCRIPTION="Cross-Game Player Telemetry & Leaderboard Platform — Java 21, Spring Boot 4.1.3, Spring Cloud Gateway 5, gRPC, Kafka 4, Redis 7 (53-bit Lua ZSET), PostgreSQL 17, OpenTelemetry, Terraform & Kubernetes."

echo "Creating GitHub repository '${REPO_NAME}' (${VISIBILITY#--}) and pushing main..."
gh repo create "$REPO_NAME" \
  "$VISIBILITY" \
  --description "$DESCRIPTION" \
  --source=. \
  --remote=origin \
  --push

OWNER_REPO="$(gh repo view --json nameWithOwner -q .nameWithOwner)"
echo "Applying GitHub repository topics to ${OWNER_REPO}..."

gh repo edit "$OWNER_REPO" \
  --add-topic java-21 \
  --add-topic spring-boot-4 \
  --add-topic microservices \
  --add-topic distributed-systems \
  --add-topic apache-kafka \
  --add-topic grpc \
  --add-topic redis \
  --add-topic postgresql \
  --add-topic opentelemetry \
  --add-topic terraform \
  --add-topic kubernetes

echo "Published successfully: https://github.com/${OWNER_REPO}"
