#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
if [ -e .env.local ]; then
  echo '.env.local already exists; left unchanged.'
  exit 0
fi
umask 077
task_tmp=$(mktemp -d)
trap 'rm -rf "$task_tmp"' EXIT HUP INT TERM
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out "$task_tmp/private.pem"
openssl pkcs8 -topk8 -nocrypt -in "$task_tmp/private.pem" -outform DER -out "$task_tmp/private.der"
openssl pkey -in "$task_tmp/private.pem" -pubout -outform DER -out "$task_tmp/public.der"
cp .env.example "$task_tmp/env"
printf '\nWELL_EATER_JWT_PRIVATE_KEY=%s\nWELL_EATER_JWT_PUBLIC_KEY=%s\n' \
  "$(openssl base64 -A -in "$task_tmp/private.der")" \
  "$(openssl base64 -A -in "$task_tmp/public.der")" >> "$task_tmp/env"
cp "$task_tmp/env" .env.local
echo 'Created .env.local with a local EC key pair. Do not commit it.'
