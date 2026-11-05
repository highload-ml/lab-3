#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
mkdir -p secrets
if [[ -e secrets/jwt-private.pem || -e secrets/jwt-public.pem ]]; then
  echo "JWT keys already exist; refusing to overwrite" >&2
  exit 1
fi
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out secrets/jwt-private.pem
openssl pkey -in secrets/jwt-private.pem -pubout -out secrets/jwt-public.pem
# Only the owner may read the private key.
chmod 700 secrets
chmod 600 secrets/jwt-private.pem
chmod 644 secrets/jwt-public.pem
