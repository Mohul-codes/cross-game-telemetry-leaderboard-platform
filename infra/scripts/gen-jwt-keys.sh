#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
KEYS_DIR="${1:-${SCRIPT_DIR}/../keys}"

mkdir -p "${KEYS_DIR}"
PRIVATE_KEY="${KEYS_DIR}/jwt-private.pem"
PUBLIC_KEY="${KEYS_DIR}/jwt-public.pem"

if [[ -f "${PRIVATE_KEY}" && -f "${PUBLIC_KEY}" ]]; then
    echo "RSA keypair already exists in ${KEYS_DIR}."
    exit 0
fi

openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "${PRIVATE_KEY}"
openssl rsa -pubout -in "${PRIVATE_KEY}" -out "${PUBLIC_KEY}"
chmod 600 "${PRIVATE_KEY}"
chmod 644 "${PUBLIC_KEY}"

echo "Generated RS256 JWT keypair:"
echo "  Private key (mode 600, gitignored): ${PRIVATE_KEY}"
echo "  Public key  (mode 644):             ${PUBLIC_KEY}"
