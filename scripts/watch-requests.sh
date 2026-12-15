#!/usr/bin/env bash
# Zero-token-burn long-poll watcher for TweakGen CLI agents.
# Exits 0 and prints the queued request JSON when a request arrives.

set -u

URL="${TWEAKGEN_URL:-http://127.0.0.1:29483}"
WAIT="${TWEAKGEN_WAIT:-50}"
AUTH_HEADER=()
if [ -n "${TWEAKGEN_TOKEN:-}" ]; then
  AUTH_HEADER=(-H "Authorization: Bearer ${TWEAKGEN_TOKEN}")
fi

while true; do
  resp=$(curl -s -w "\n%{http_code}" "${AUTH_HEADER[@]}" "${URL}/api/requests/next?wait=${WAIT}")
  code=$(printf "%s" "$resp" | tail -n1)
  body=$(printf "%s" "$resp" | sed '$d')
  if [ "$code" = "200" ]; then
    printf "%s\n" "$body"
    exit 0
  fi
  if [ "$code" != "204" ]; then
    sleep 2
  fi
done
