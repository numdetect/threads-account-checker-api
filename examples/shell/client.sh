#!/usr/bin/env bash
# NumDetect API example: single, bulk.
# Requires curl and jq.
#   export NUMDETECT_API_KEY=YOUR_API_KEY
#   MODE=single ./client.sh
# Environment: MODE, PRODUCTS, INPUT, COUNTRY, FILE, HEADER, JOB_ID, OUTPUT, API_BASE_URL.
set -euo pipefail

BASE="${API_BASE_URL:-https://api.numdetect.com}"
API="${BASE%/}/api/v1"
KEY="${NUMDETECT_API_KEY:?Set NUMDETECT_API_KEY first.}"
MODE="${MODE:-single}"

case "$MODE" in
  single) DEFAULT_PRODUCTS="threads" ;;
  bulk) DEFAULT_PRODUCTS="threads" ;;
  *) echo "MODE must be one of: single, bulk" >&2; exit 1 ;;
esac
PRODUCTS="${PRODUCTS:-$DEFAULT_PRODUCTS}"

if [ "$MODE" = single ]; then
  VALUE="${INPUT:-+12025550101}"
  case "$VALUE" in *@*) KIND=email ;; *) KIND=phone ;; esac
  BODY=$(jq -cn --arg kind "$KIND" --arg value "$VALUE" --arg products "$PRODUCTS" --arg country "${COUNTRY:-}" \
    '{($kind): $value, products: ($products | split(","))} + (if $country == "" then {} else {country: $country} end)')
  # results are sorted by product_id; fields is present only when status is "success"
  curl --fail-with-body -sS -X POST "$API/checks" \
    -H "Authorization: Bearer $KEY" -H "Content-Type: application/json" -d "$BODY" \
    | jq -r '.results[] | "\(.product_id) \(.status) \(.fields // null | tojson)"'
  exit 0
fi

JOB="${JOB_ID:-}"
if [ -z "$JOB" ]; then
  ARGS=(-F "products=$PRODUCTS" -F "header=${HEADER:-true}")
  if [ -n "${COUNTRY:-}" ]; then ARGS+=(-F "country=$COUNTRY"); fi
  ARGS+=(-F "file=@${FILE:-../numbers.csv}")
  JOB=$(curl --fail-with-body -sS -X POST "$API/bulk-jobs" -H "Authorization: Bearer $KEY" "${ARGS[@]}" | jq -r .id)
  echo "job id: $JOB" >&2
fi
while :; do
  JSON=$(curl --fail-with-body -sS "$API/bulk-jobs/$JOB" -H "Authorization: Bearer $KEY")
  STATUS=$(printf '%s' "$JSON" | jq -r .status)
  echo "status: $STATUS" >&2
  [ "$STATUS" = running ] || break
  sleep 60  # or use the bulk_job.finished webhook
done
URL=$(printf '%s' "$JSON" | jq -er .result_url)
curl --fail -sS --output "${OUTPUT:-result.csv}" "$URL"  # no key needed; valid 10 minutes
echo "saved ${OUTPUT:-result.csv}"
printf '%s' "$JSON" | jq -r '.tasks[]? | "\(.product_id) \(.country) \(.status) \(.true_counts // {} | tojson)"'
