#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"

echo "1) Health check..."
curl -fsS "$BASE_URL/actuator/health" | grep -q "UP"
echo "   OK"

echo "2) Testing live Spring Boot URL Shortener..."
curl -fsS -X POST "$BASE_URL/api/v1/links"   -H "Content-Type: application/json"   -d '{"longUrl":"https://example.com/github","customAlias":"gh01","ttlSeconds":3600}' >/dev/null
STATUS=$(curl -s -o /dev/null -w "%{http_code}" "$BASE_URL/s/gh01")
echo "   Redirect HTTP status: $STATUS"
curl -fsS "$BASE_URL/api/v1/links/gh01/stats"

echo ""
echo "3) Uploading readymade Greenfield DOCX template to Orchestrator..."
curl -fsS -F "file=@sample-templates/01-greenfield-url-shortener.docx"   "$BASE_URL/api/v1/orchestrator/runs/from-template"

echo ""
echo "4) Approving HITL RELEASE_READINESS gate..."
curl -fsS -X POST "$BASE_URL/api/v1/orchestrator/runs/RUN-GF-001/hitl/approve"   -H "Content-Type: application/json"   -d '{"checkpoint":"RELEASE_READINESS"}'

echo ""
echo "Smoke test completed successfully!"
