# Governed SDLC Agent

A Java 21 / Spring Boot and Spring AI prototype that accepts requirement documents and runs a stateful, governed engineering workflow. The home page is agent-only; there is no separate Link Desk UI. The agent can also create short links and inspect their usage through chat.

## Run locally

The default profile uses a local H2 database and deterministic generation when no `OPENAI_API_KEY` is configured.

```shell
mvn spring-boot:run
```

Open [http://localhost:8080](http://localhost:8080). Attach a DOCX, PDF, or TXT requirement, review the parsed contract and warnings, then ask the agent to start. Follow-up prompts answer ambiguity questions and approve or reject human checkpoints. Run IDs remain control-plane identifiers; they do not determine the generated application directory.

## Generated output

The app and scenario artifacts are written directly to the template's `REPO_PATH`, for example:

- `workspace/url-shortener-greenfield`
- `workspace/url-shortener-brownfield`
- `workspace/url-shortener-ambiguous`

Each output includes the runnable Spring Boot project, `ENGINEERING_REPORT.md`, `RUN_REPORT.md`, `RUN_REPORT.json`, and validation evidence. Brownfield runs also include `BROWNFIELD_IMPACT.json`. The downloadable archive remains available at `workspace/artifacts/<RUN_ID>.zip`; the ID is used to retrieve the run, not to choose the project output path. A rollback snapshot is stored separately under `.snapshots/<RUN_ID>`.

Brownfield generation writes into the supplied `REPO_PATH` after capturing its snapshot. Review the intended destination before starting. The prototype does not deploy to production.

## Governed workflow

The workflow records its task DAG, gate ledger, decision lineage, validation results, assumptions, clarifications, risks, trade-offs, and limitations:

1. `T1_REQ` normalizes requirements and pauses for clarification when ambiguity is unresolved.
2. `T2_PLAN` captures deterministic workspace inventory; this is evidence, not inferred semantic impact analysis.
3. `T3_ARCH_IMPL` writes the runnable app into `REPO_PATH`; brownfield modifications can be rolled back from the run snapshot.
4. `T4_TESTS` verifies the generated project, in parallel with `T5_DOCS_RISK`.
5. `T6_RELEASE` applies the configured human release checkpoint.

The generated project includes its own Maven verification and scenario engineering report. Bounded retries, replanning, rollback, and safe-stop state are recorded in the run report. Aggregate reliability metrics are available at `/api/v1/orchestrator/reliability-metrics`.

## Scenarios and sample templates

Use the included requirement files in `sample-templates/`:

- `01-greenfield-url-shortener.docx` — build the URL shortener in its `REPO_PATH`.
- `02-brownfield-ttl-fix.pdf` — apply the TTL/HTTP 410 work to the existing repository path and retain a separate rollback snapshot.
- `03-ambiguous-usage-tracking.docx` — pause for clarification before implementing usage tracking.

The ambiguous template intentionally requires human clarification. The UI presents the questions and records answers before continuing. Human approval and rejection remain available as governed checkpoints.

The run API is unauthenticated in this prototype, including approval endpoints. The generic actor label `human` is recorded for approvals because identity is not verified. Do not expose this prototype to an untrusted network.

## Verify

Run the unit and integration test suite:

```shell
mvn -B verify
```

Run the end-to-end smoke test against an already-running instance:

```shell
./scripts/smoke-test.sh
```

Generated project verification runs Maven in the orchestrator process and may need network access or a warm dependency cache. Production use should move generated builds to an isolated worker.

## PostgreSQL / Docker Compose

For a PostgreSQL-backed deployment, set `POSTGRES_PASSWORD` in `.env`, then run:

```shell
docker compose up --build -d
```

The database has its own credentials; the application APIs do not require authentication. Do not expose the HTTP service publicly without adding an appropriate access-control layer.

## Prototype limitations

- Brownfield analysis is a bounded deterministic inventory, not semantic architecture or complete dependency/data-flow analysis.
- Brownfield changes are written to `REPO_PATH`; snapshots support rollback but are not a substitute for source control.
- Generated Maven builds run inside the orchestrator process with a timeout. Production use should isolate untrusted build code.
- The default H2 demo is local and file-backed; PostgreSQL is available for Compose.
- Requirement interpretation, release readiness, and deployment still need domain-owner and engineering review.

## License

MIT License; see [LICENSE](LICENSE).
