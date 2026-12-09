# Engineering Report

- Scenario: {{SCENARIO}}
- Service: {{SERVICE_NAME}}
- Requirement: {{REQUIREMENT_SUMMARY}}

## Plan and artifacts

The project includes a Spring Boot API, relational link storage, redirect handling, click analytics, unit/integration verification, and setup documentation. The build and test commands are `mvn -B verify` and `mvn spring-boot:run`.

## Assumptions

- Destination URLs must use HTTP or HTTPS.
- Analytics are aggregate click count and last access time per code.
- A link is expired when the current instant is equal to or later than its expiry time.
- H2 is used for zero-setup local execution; PostgreSQL is available through the `postgres` profile.

## Risks and trade-offs

- H2 is not durable across process restarts; use the PostgreSQL profile for persistent data.
- Link statistics require HTTP Basic Auth; create and redirect endpoints remain public as requested.
- The prototype has no rate limiting or abuse reporting.
- The default short code uses a random six-character alphabet and collisions are bounded by retries.

## Validation evidence

Validation is added by the orchestrator after it runs the generated project's Maven test suite. A release artifact is produced only after required gates pass.
