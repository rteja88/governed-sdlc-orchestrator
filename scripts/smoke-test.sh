#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
if [[ -f .env ]]; then
  set -a
  # shellcheck disable=SC1091
  source .env
  set +a
fi
for name in ORCHESTRATOR_VIEWER_USERNAME ORCHESTRATOR_VIEWER_PASSWORD \
            ORCHESTRATOR_OPERATOR_USERNAME ORCHESTRATOR_OPERATOR_PASSWORD \
            ORCHESTRATOR_APPROVER_USERNAME ORCHESTRATOR_APPROVER_PASSWORD; do
  if [[ -z "${!name:-}" ]]; then
    echo "Missing required environment variable: $name" >&2
    exit 1
  fi
done

echo "1) Health check..."
curl -fsS "$BASE_URL/actuator/health" | grep -q "UP"
echo "   OK"

echo "2) Testing live Spring Boot URL Shortener..."
SMOKE_CODE="smoke-$(date +%s)-$$"
curl -fsS -X POST "$BASE_URL/api/v1/links" \
  -H "Content-Type: application/json" \
  -d "{\"longUrl\":\"https://example.com/github\",\"customAlias\":\"$SMOKE_CODE\",\"ttlSeconds\":3600}" >/dev/null
STATUS=$(curl -s -o /dev/null -w "%{http_code}" "$BASE_URL/s/$SMOKE_CODE")
echo "   Redirect HTTP status: $STATUS"
curl -fsS -u "$ORCHESTRATOR_VIEWER_USERNAME:$ORCHESTRATOR_VIEWER_PASSWORD" \
  "$BASE_URL/api/v1/links/$SMOKE_CODE/stats"

echo ""
echo "3) Uploading readymade Greenfield DOCX template to Orchestrator..."
RUN_RESPONSE=$(curl -fsS \
  -u "$ORCHESTRATOR_OPERATOR_USERNAME:$ORCHESTRATOR_OPERATOR_PASSWORD" \
  -F "file=@sample-templates/01-greenfield-url-shortener.docx" \
  "$BASE_URL/api/v1/orchestrator/runs/from-template")
RUN_ID=$(printf '%s' "$RUN_RESPONSE" | sed -n 's/.*"runId":"\([^"]*\)".*/\1/p')
if [[ -z "$RUN_ID" ]]; then
  echo "Could not read runId from orchestrator response: $RUN_RESPONSE" >&2
  exit 1
fi

echo ""
echo "4) Approving HITL RELEASE_READINESS gate..."
curl -fsS -u "$ORCHESTRATOR_APPROVER_USERNAME:$ORCHESTRATOR_APPROVER_PASSWORD" \
  -X POST "$BASE_URL/api/v1/orchestrator/runs/$RUN_ID/hitl/approve" \
  -H "Content-Type: application/json" \
  -d '{"checkpoint":"RELEASE_READINESS"}' >/dev/null

echo ""
echo "5) Downloading runnable project archive..."
DOWNLOAD_PATH=$(mktemp)
trap 'rm -f "$DOWNLOAD_PATH"' EXIT
curl -fsS -u "$ORCHESTRATOR_VIEWER_USERNAME:$ORCHESTRATOR_VIEWER_PASSWORD" \
  -o "$DOWNLOAD_PATH" "$BASE_URL/api/v1/orchestrator/runs/$RUN_ID/project"
test -s "$DOWNLOAD_PATH"

echo ""
echo "Smoke test completed successfully!"
