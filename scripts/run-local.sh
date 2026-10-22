#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
if [ ! -f .env.local ]; then
  echo 'Run sh scripts/setup-local.sh first.' >&2
  exit 1
fi
# This is a trusted, locally generated shell env file; never load downloaded files.
set -a
. ./.env.local
set +a
export SPRING_PROFILES_ACTIVE=local
exec ./mvnw spring-boot:run
