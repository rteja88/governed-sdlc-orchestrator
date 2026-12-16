# Engineering Report

- Scenario: BROWNFIELD
- Target: url-shortener
- Requirement: Add TTL expiration support to short links and fix boundary bug where expir
- Normalized requirement: `{
  "service" : "url-shortener",
  "targetStack" : "Java 21 / Spring Boot 3.4.3",
  "apis" : [ "POST /api/v1/links", "GET /s/{code}", "GET /api/v1/links/{code}/stats", "GET /actuator/health" ],
  "ttlExpiration" : true,
  "allowedSchemes" : [ "http", "https" ],
  "analytics" : [ "clickCount", "lastAccessedAt" ],
  "persistence" : "H2 demo profile and PostgreSQL profile"
}`

## Assumptions
- None recorded.

## Risks
- Generated code requires human review before deployment.
- The bundled project uses in-memory H2 by default; PostgreSQL is available through the production profile.
- Maven verification runs generated build and test code in the orchestrator process; production should use a constrained ephemeral build worker.
- The prototype has no application authentication; do not expose it to untrusted networks.

## Trade-offs
- A deterministic template guarantees a complete runnable output when no AI provider is configured.
- Brownfield output is written to the supplied REPO_PATH; rollback snapshots preserve the pre-run state.

## Limitations
- Requirement interpretation and impact mapping are evidence-based but not a substitute for domain-owner review.
- The generated project is a starter service, not a production deployment configuration.
- Release archives omit common local credential and private-key file patterns; this is not a general secret scanner.

## Security
The prototype has no application authentication. Only HTTP and HTTPS destination URLs are accepted.

## Validation
See `RUN_REPORT.json` for the workflow gates, runtime verification, and validation evidence.
