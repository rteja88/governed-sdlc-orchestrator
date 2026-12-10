# Run Report: RUN-ca8b62c2

- Scenario: BROWNFIELD
- Status: COMPLETED
- Application output: `./workspace/url-shortener-brownfield`
- Project archive: `F:\assessment\governed-sdlc-orchestrator\target\test-artifacts\RUN-ca8b62c2.zip`
- Download endpoint: `/api/v1/orchestrator/runs/RUN-ca8b62c2/project`
- Bounded retries: 0
- Rollbacks: 0
- Dynamic replans: 0
- End-to-end latency so far: 124 ms
- Validation results: `[ {
  "check" : "generated_project_static_verify",
  "details" : "Generated project source structure and expiry boundary passed static checks.",
  "result" : "PASS",
  "timestamp" : "2026-12-10T08:27:17.342930400Z"
}, {
  "check" : "security_allowlist",
  "details" : "Only http and https URL schemes are accepted.",
  "result" : "PASS",
  "timestamp" : "2026-12-10T08:27:17.347769200Z"
}, {
  "check" : "public_api_access",
  "details" : "Application endpoints are available without authentication.",
  "result" : "PASS",
  "timestamp" : "2026-12-10T08:27:17.347769200Z"
}, {
  "check" : "generated_integration_test_presence",
  "details" : "Generated API integration tests are included.",
  "result" : "PASS",
  "timestamp" : "2026-12-10T08:27:17.347769200Z"
} ]`

## Requirement Summary
Add TTL expiration support to short links and fix boundary bug where expir

## Assumptions
- None recorded.

## Clarifications
- None.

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

## Gates
`[ {
  "timestamp" : 1796891237.238230400,
  "taskId" : "T1_REQ",
  "gateName" : "EXIT_T1_REQ",
  "gateType" : "EXIT",
  "verdict" : "PASSED",
  "actor" : "SYSTEM",
  "reason" : "Requirements normalized."
}, {
  "timestamp" : 1796891237.245230200,
  "taskId" : "T2_PLAN",
  "gateName" : "EXIT_T2_PLAN",
  "gateType" : "EXIT",
  "verdict" : "PASSED",
  "actor" : "SYSTEM",
  "reason" : "Deterministic workspace inventory captured."
}, {
  "timestamp" : 1796891237.341809100,
  "taskId" : "T3_ARCH_IMPL",
  "gateName" : "EXIT_T3_ARCH_IMPL",
  "gateType" : "EXIT",
  "verdict" : "PASSED",
  "actor" : "SYSTEM",
  "reason" : "Generated a complete Spring Boot 3.4.3 application with API, relational persistence, integration tests, and run documentation."
}, {
  "timestamp" : 1796891237.347769200,
  "taskId" : "T4_TESTS",
  "gateName" : "EXIT_T4_TESTS",
  "gateType" : "EXIT",
  "verdict" : "PASSED",
  "actor" : "SYSTEM",
  "reason" : "Generated project static verification passed."
}, {
  "timestamp" : 1796891237.347769200,
  "taskId" : "T5_DOCS_RISK",
  "gateName" : "EXIT_T5_DOCS_RISK",
  "gateType" : "EXIT",
  "verdict" : "PASSED",
  "actor" : "SYSTEM",
  "reason" : "Documentation, risk, and safety checks passed."
}, {
  "timestamp" : 1796891237.347769200,
  "taskId" : "T6_RELEASE",
  "gateName" : "RELEASE_READINESS",
  "gateType" : "HITL",
  "verdict" : "HELD_HITL",
  "actor" : "POLICY_ENGINE",
  "reason" : "Paused at HITL checkpoint: RELEASE_READINESS"
}, {
  "timestamp" : 1796891237.350250600,
  "taskId" : "T6_RELEASE",
  "gateName" : "RELEASE_READINESS",
  "gateType" : "HITL",
  "verdict" : "APPROVED",
  "actor" : "scenario-approver",
  "reason" : "Approved via control-plane API."
}, {
  "timestamp" : 1796891237.351507900,
  "taskId" : "T6_RELEASE",
  "gateName" : "EXIT_T6_RELEASE",
  "gateType" : "EXIT",
  "verdict" : "PASSED",
  "actor" : "SYSTEM",
  "reason" : "Release readiness gate passed."
} ]`

## Decision lineage
`[ {
  "outcome" : "PASSED",
  "attempt" : 1,
  "taskId" : "T1_REQ",
  "detail" : "Requirements normalized.",
  "timestamp" : "2026-12-10T08:27:17.238230400Z"
}, {
  "outcome" : "PASSED",
  "attempt" : 1,
  "taskId" : "T2_PLAN",
  "detail" : "Deterministic workspace inventory captured.",
  "timestamp" : "2026-12-10T08:27:17.245230200Z"
}, {
  "outcome" : "PASSED",
  "attempt" : 1,
  "taskId" : "T3_ARCH_IMPL",
  "detail" : "Generated a complete Spring Boot 3.4.3 application with API, relational persistence, integration tests, and run documentation.",
  "timestamp" : "2026-12-10T08:27:17.341809100Z"
}, {
  "outcome" : "PASSED",
  "attempt" : 1,
  "taskId" : "T4_TESTS",
  "detail" : "Generated project static verification passed.",
  "timestamp" : "2026-12-10T08:27:17.347769200Z"
}, {
  "outcome" : "PASSED",
  "attempt" : 1,
  "taskId" : "T5_DOCS_RISK",
  "detail" : "Documentation, risk, and safety checks passed.",
  "timestamp" : "2026-12-10T08:27:17.347769200Z"
}, {
  "clarifications" : { },
  "timestamp" : "2026-12-10T08:27:17.350250600Z",
  "checkpoint" : "RELEASE_READINESS",
  "event" : "HUMAN_APPROVAL",
  "actor" : "scenario-approver"
}, {
  "outcome" : "PASSED",
  "attempt" : 1,
  "taskId" : "T6_RELEASE",
  "detail" : "Release readiness gate passed.",
  "timestamp" : "2026-12-10T08:27:17.351507900Z"
} ]`

## Artifacts
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\pom.xml
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\Dockerfile
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\docker-compose.yml
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\.gitignore
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\.env.example
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\README.md
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\ENGINEERING_REPORT.md
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\src\main\java\com\example\shortener\UrlShortenerApplication.java
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\src\main\java\com\example\shortener\api\LinkController.java
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\src\main\java\com\example\shortener\model\CreateLinkRequest.java
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\src\main\java\com\example\shortener\model\LinkEntity.java
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\src\main\java\com\example\shortener\model\LinkResponse.java
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\src\main\java\com\example\shortener\repository\LinkRepository.java
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\src\main\java\com\example\shortener\service\LinkService.java
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\src\main\resources\application.yml
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\src\main\resources\application-postgres.yml
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\src\test\java\com\example\shortener\LinkApiIntegrationTest.java
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\BROWNFIELD_IMPACT.json
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\ENGINEERING_REPORT.md
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\RUN_REPORT.json
- F:\assessment\governed-sdlc-orchestrator\workspace\url-shortener-brownfield\RUN_REPORT.md
- F:\assessment\governed-sdlc-orchestrator\target\test-artifacts\RUN-ca8b62c2.zip

