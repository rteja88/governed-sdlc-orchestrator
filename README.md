# Governed SDLC Orchestrator (Spring Boot + Spring AI) & URL Shortener

A GitHub-ready **Java 21 / Spring Boot + Spring AI** repository combining:
1. **SDLC Governance & Stateful DAG Orchestrator (`/api/v1/orchestrator/...`)**
   - Ingests readymade `.docx`, `.pdf`, or `.txt` requirement templates (`sample-templates/`) into a validated JSON `RequirementContract`.
   - Uses **Spring AI (`ChatClient` + `.entity(...)`)** with deterministic generation when no provider key is configured. Each run writes an isolated, complete Spring Boot project under `./workspace/generated/<runId>/project`; Brownfield input is copied as a read-only evidence baseline and the supplied repository is not modified.
   - Planning captures a deterministic workspace inventory (build manifests, module paths, source/test files, language counts, and Java API-annotation matches) rather than returning a fixed list of modules. This is inventory evidence, not semantic impact analysis: affected components are not inferred. The scanner skips common generated/dependency directories, does not follow symlinks, and caps its scan at 20,000 files.
   - Executes **`T4_TESTS` (`mvn -B verify` in the generated project)** in parallel with **`T5_DOCS_RISK`**, tracks upstream artifact hashes, triggers dynamic re-plans on upstream changes, performs bounded retries with MTTR calculation, rolls back generated workspaces on exhaustion, and enforces HTTP HITL checkpoints. Maven and network access (or a warm Maven cache) are required for first-time dependency resolution.
   - Produces per-run `RUN_REPORT.md`, `RUN_REPORT.json`, validation evidence, and a downloadable ZIP at `./workspace/artifacts/<runId>.zip`. Brownfield runs also include a workspace-impact inventory and a copy of the input baseline.
   - Exposes authenticated aggregate reliability metrics at `/api/v1/orchestrator/reliability-metrics` (success rate, retry/rollback frequency, MTTR, and end-to-end latency).
   - Protects orchestration APIs and link analytics with HTTP Basic Auth; create-link and redirect routes remain public. Configure viewer, operator, and approver accounts through environment variables.
2. **Live Spring Boot URL Shortener (`/api/v1/links`, `/s/{code}`, `/api/v1/links/{code}/stats`, `/actuator/health`)**
   - Includes a browser UI to create short links, open them, and inspect click statistics.
   - Directly callable in the running container and mirrored into generated workspaces.

---

## Run locally with Maven

The default profile uses a file-backed H2 database at `workspace/data/orchestrator` and does not require PostgreSQL or Docker. Copy `.env.example` to `.env` and set non-empty values for the three Basic Auth passwords. Spring Boot imports `.env` from the project root for both Maven and IDE launches; no credentials are hard-coded.

```bash
mvn spring-boot:run
```

The database file preserves demo data across restarts. The AI worker uses deterministic fallback generation when no `OPENAI_API_KEY` is configured. The first generated-project Maven verification may download dependencies. Open [http://localhost:8080](http://localhost:8080) to use the URL shortener UI.

### Start from VS Code on Windows

1. Copy `.env.example` to `.env` and set non-empty values for the three Basic Auth passwords. PostgreSQL values are not needed for the H2 demo.
2. Open the project folder in VS Code and select **Orchestrator (H2 demo)** from Run and Debug, then press F5. The regular Java launch configuration and direct Java runs also load `.env` through Spring Boot; Docker Desktop is not required.

To use PostgreSQL locally instead, select **Orchestrator (PostgreSQL)**. That configuration starts the PostgreSQL Compose service and uses the database values in `.env`. Do not commit `.env`; it is gitignored.

## Verify

Run the unit and integration test suite with:

```bash
mvn -B verify
```

GitHub Actions runs this verification and builds the Docker image for pushes and pull requests targeting `main` or `master`.

## Architecture and execution model

The control plane accepts a DOCX/PDF/TXT template or a validated JSON contract. Each run has a persisted state, task graph, gate ledger, decision lineage, validation results, and scenario contract:

1. `T1_REQ` normalizes the requirement and pauses for human clarification when ambiguity is unresolved.
2. `T2_PLAN` inventories the supplied workspace. Brownfield runs require a supported build manifest and report observed files/APIs; this is deterministic inventory evidence, not inferred semantic impact.
3. `T3_ARCH_IMPL` creates a run-specific output directory. Brownfield input is copied into `source-baseline` (known local credential/private-key files and build caches are excluded); generated code is written separately under `project/`.
4. `T4_TESTS` runs `mvn -B verify` while `T5_DOCS_RISK` produces engineering documentation, security checks, and risk/limitation evidence. Both must pass before release.
5. `T6_RELEASE` is gated by human approval when configured. On completion, the orchestrator writes JSON/Markdown reports and packages the runnable project and evidence into a ZIP.

Tasks with unmet prerequisites remain blocked; independent verification/documentation tasks run concurrently and synchronize before release. Failed work receives bounded retries with feedback, downstream tasks are invalidated after implementation changes, and exhausted retries restore the generated workspace snapshot. The supplied Brownfield repository is never modified. The generated app does not deploy to production.

HTTP Basic Auth separates run viewing, run operations, and approvals. The default H2 profile stores run state and short links in a local file database; the PostgreSQL profile is available for Compose deployments. Filesystem artifacts are stored under `workspace/`. `GET /api/v1/orchestrator/reliability-metrics` reports success rate, retry/rollback frequency, MTTR, and end-to-end latency over persisted runs.

## Scenario outcomes

| Scenario | Orchestration behavior | Run output |
|---|---|---|
| Greenfield | Normalize and plan a new service, then validate generated code. | Runnable Spring Boot project, tests, assumptions, validation and release reports. |
| Brownfield | Inventory the supplied project and preserve a separate input baseline. | New runnable project, `BROWNFIELD_IMPACT.json`, and unchanged `source-baseline/`. |
| Ambiguous | Pause at clarification; resume only after all ambiguity items have answers. | Clarifications and decisions in the run record/report, plus the same runnable project and verification artifacts. |

---

## Run with Docker Compose

```bash
cp .env.example .env
# Replace all blank passwords before running Compose.
docker compose up --build -d
```

Compose runs the PostgreSQL profile and reads `.env` automatically. All required database and Basic Auth passwords must be non-empty. Configure `OPENAI_API_KEY` only when intentionally enabling live Spring AI generation.

Open [http://localhost:8080](http://localhost:8080) to use the app.

### Agent mode UI

1. Select **Agent mode** in the top navigation.
2. Chat with the deterministic assistant: ask it to shorten an `http(s)` URL or attach a `.docx`, `.pdf`, or `.txt` requirement template.
3. For templates, review the parsed fields and validation warnings before saying **start**. Missing values are called out before defaults are used; unreadable or unsupported documents are rejected with an explanation.
4. Follow-up messages answer clarification checkpoints, approve or reject human gates, and can request stats for links created in the conversation. The run ID is generated by the service and shown for auditability.
5. Review the rendered workflow DAG, status, validation evidence, and generated artifacts. After release approval, select **Download runnable project (.zip)** to retrieve the Spring Boot project and run report. Use **Refresh** if a run is still in progress.

The UI uses the same `/api/v1/orchestrator/runs/...` endpoints as the API examples below. For plain-text templates, provide recognized `FIELD: value` lines such as `SCENARIO`, `TARGET_SERVICE`, `REPO_PATH`, `REQUIREMENT_SUMMARY`, `POLICY_MAX_RETRIES`, `ALLOW_PROVISIONAL_DEFAULTS`, and `HITL_GATES`. `RUN_ID` is not a template field; run IDs are assigned by the service.

Run the included end-to-end smoke test script after setting the Basic Auth account variables in the shell (or loading them from `.env`):
```bash
chmod +x scripts/smoke-test.sh
./scripts/smoke-test.sh
```

### URL shortener UI

At the home page, enter a destination URL and optionally choose a custom alias and expiry in hours. Leave expiry blank for a link that does not expire. After creation, use **Copy link** or **Open link**; the stats panel shows click counts and link details. You can also look up stats by short code.

Short links and run state are stored in the H2 file database for local demos and in PostgreSQL for Compose deployments. Custom aliases must be unique.

---

## Test with Readymade `.docx` & `.pdf` Templates

Ready-to-upload templates are included in `sample-templates/`:
- `sample-templates/01-greenfield-url-shortener.docx` — Greenfield Spring Boot URL Shortener with `RELEASE_READINESS` HITL gate.
- `sample-templates/02-brownfield-ttl-fix.pdf` — Brownfield TTL expiration scenario. Its sample input is checked in under `workspace/url-shortener-brownfield/`; generated work stays isolated from it.
- `sample-templates/03-ambiguous-usage-tracking.docx` — Underspecified requirement pausing at `PAUSED_FOR_CLARIFICATION` until answered via HTTP HITL.

### 1. Greenfield Run (`.docx` upload + HITL Approval)
```bash
curl -u "$ORCHESTRATOR_OPERATOR_USERNAME:$ORCHESTRATOR_OPERATOR_PASSWORD" -F "file=@sample-templates/01-greenfield-url-shortener.docx" http://localhost:8080/api/v1/orchestrator/runs/from-template

# Copy the generated runId from the response, then approve the release checkpoint:
RUN_ID="paste-generated-runId-here"
curl -u "$ORCHESTRATOR_APPROVER_USERNAME:$ORCHESTRATOR_APPROVER_PASSWORD" -X POST "http://localhost:8080/api/v1/orchestrator/runs/$RUN_ID/hitl/approve" -H "Content-Type: application/json" -d '{"checkpoint":"RELEASE_READINESS"}'
curl -u "$ORCHESTRATOR_VIEWER_USERNAME:$ORCHESTRATOR_VIEWER_PASSWORD" -o "$RUN_ID.zip" "http://localhost:8080/api/v1/orchestrator/runs/$RUN_ID/project"
```

### 2. Brownfield Run (`.pdf` upload + isolated analysis + generated project verification)
```bash
curl -u "$ORCHESTRATOR_OPERATOR_USERNAME:$ORCHESTRATOR_OPERATOR_PASSWORD" -F "file=@sample-templates/02-brownfield-ttl-fix.pdf" http://localhost:8080/api/v1/orchestrator/runs/from-template

# Copy the generated runId from the response:
RUN_ID="paste-generated-runId-here"
curl -u "$ORCHESTRATOR_APPROVER_USERNAME:$ORCHESTRATOR_APPROVER_PASSWORD" -X POST "http://localhost:8080/api/v1/orchestrator/runs/$RUN_ID/hitl/approve" -H "Content-Type: application/json" -d '{"checkpoint":"RELEASE_READINESS"}'
curl -u "$ORCHESTRATOR_VIEWER_USERNAME:$ORCHESTRATOR_VIEWER_PASSWORD" -o "$RUN_ID.zip" "http://localhost:8080/api/v1/orchestrator/runs/$RUN_ID/project"
```

### 3. Ambiguous Run (`.docx` upload + Clarification Resume)
```bash
curl -u "$ORCHESTRATOR_OPERATOR_USERNAME:$ORCHESTRATOR_OPERATOR_PASSWORD" -F "file=@sample-templates/03-ambiguous-usage-tracking.docx" http://localhost:8080/api/v1/orchestrator/runs/from-template

# Copy the generated runId from the response:
RUN_ID="paste-generated-runId-here"
curl -u "$ORCHESTRATOR_APPROVER_USERNAME:$ORCHESTRATOR_APPROVER_PASSWORD" -X POST "http://localhost:8080/api/v1/orchestrator/runs/$RUN_ID/hitl/approve" -H "Content-Type: application/json" -d '{
    "checkpoint":"AMBIGUITY_CLARIFICATION",
    "clarifications":{
      "AMB-1":"Aggregate clickCount and lastAccessedAt per short code",
      "AMB-2":"Create a new short code unless customAlias is supplied"
    }
  }'

# Approve release after the run resumes and reaches RELEASE_READINESS, using the same runId
curl -u "$ORCHESTRATOR_APPROVER_USERNAME:$ORCHESTRATOR_APPROVER_PASSWORD" -X POST "http://localhost:8080/api/v1/orchestrator/runs/$RUN_ID/hitl/approve" -H "Content-Type: application/json" -d '{"checkpoint":"RELEASE_READINESS"}'
curl -u "$ORCHESTRATOR_VIEWER_USERNAME:$ORCHESTRATOR_VIEWER_PASSWORD" -o "$RUN_ID.zip" "http://localhost:8080/api/v1/orchestrator/runs/$RUN_ID/project"
```

## License

This project is licensed under the [MIT License](LICENSE).

## Prototype limitations and trade-offs

- Brownfield analysis is a bounded deterministic inventory, not semantic architecture reasoning or a complete dependency/data-flow analysis.
- Maven verification executes generated build and test code inside the orchestrator process with a timeout. Production use should move it to a constrained ephemeral build worker.
- Demo data is persisted in a local H2 file; PostgreSQL is available for Compose deployments. Automatic recovery/replay of interrupted in-flight runs after a process restart is not implemented.
- HTTP Basic Auth is suitable for this local prototype; production deployment should terminate TLS and use a managed identity provider.
- Generated projects are starter implementations. Human review remains required before deployment; no production release is performed.
