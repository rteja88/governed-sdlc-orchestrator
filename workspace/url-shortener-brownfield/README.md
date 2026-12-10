# url-shortener

Standalone Java 21 / Spring Boot 3.4.3 URL shortener generated for the `BROWNFIELD` scenario.

## Run locally

The default profile uses H2 and requires no credentials.

```shell
mvn spring-boot:run
```

The default profile uses H2 for a zero-setup demo. For PostgreSQL, set `SPRING_PROFILES_ACTIVE=postgres`, `DATABASE_URL`, `DATABASE_USERNAME`, and `DATABASE_PASSWORD`.

## API

- `POST /api/v1/links` with `{"longUrl":"https://example.com/path","customAlias":"optional","ttlSeconds":3600}`
- `GET /s/{code}` redirects and records a click.
- `GET /api/v1/links/{code}/stats` returns click count and link timestamps.
- `GET /actuator/health` reports application health.

All application endpoints are available without authentication.
Only valid `http` and `https` destination URLs are accepted. Expired links return HTTP 410; unknown codes return HTTP 404. Click counters are updated in the relational store.

## Verify

```shell
mvn -B verify
```

The integration tests exercise link creation, redirects, public analytics, unsafe URL rejection, and TTL expiry.

For PostgreSQL/Docker Compose, configure `DATABASE_PASSWORD` in `.env`.

## Requirement delivered

Add TTL expiration support to short links and fix boundary bug where expir

See [ENGINEERING_REPORT.md](ENGINEERING_REPORT.md) for scenario-specific assumptions, validation evidence, risks, and trade-offs.
