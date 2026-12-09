# Governed SDLC Orchestrator (Spring Boot + Spring AI) & URL Shortener

A GitHub-ready **Java 21 / Spring Boot + Spring AI** repository combining:
1. **SDLC Governance & Stateful DAG Orchestrator (`/api/v1/orchestrator/...`)**
   - Ingests readymade `.docx`, `.pdf`, or `.txt` requirement templates (`sample-templates/`) into a validated JSON `RequirementContract`.
   - Uses **Spring AI (`ChatClient` + `.entity(...)`)** with deterministic offline generation by default; no `OPENAI_API_KEY` is required. Set a key only if you explicitly want live LLM generation. Generated Maven projects are written inside `./workspace/...`.
   - Executes **`T4_TESTS` (`mvn -B -o test` in the generated workspace)** in parallel with **`T5_DOCS_RISK`**, tracks upstream artifact SHA-256 hashes, triggers dynamic re-plans on upstream changes, performs bounded retries with MTTR calculation, rolls back workspaces via snapshots on exhaustion, and enforces HTTP HITL checkpoints. Maven must be available in the orchestrator's environment, with required dependencies already cached because T4 runs offline; Docker is not used to launch T4.
2. **Live Spring Boot URL Shortener (`/api/v1/links`, `/s/{code}`, `/api/v1/links/{code}/stats`, `/actuator/health`)**
   - Includes a browser UI to create short links, open them, and inspect click statistics.
   - Directly callable in the running container and mirrored into generated workspaces.

---

## Run locally with Maven

With Java 21 and Maven installed, start the application from the project root:

```bash
mvn spring-boot:run
```

The app runs in deterministic offline/demo mode by default; neither Docker nor an `OPENAI_API_KEY` is required for local development. Open [http://localhost:8080](http://localhost:8080) to use the URL shortener UI.

## Verify

Run the unit and integration test suite with:

```bash
mvn -B verify
```

GitHub Actions runs this verification and builds the Docker image for pushes and pull requests targeting `main` or `master`.

---

## Run with Docker Compose

```bash
docker compose up --build -d
```

Docker Compose also runs in deterministic offline mode without an API key. Configure `OPENAI_API_KEY` only when intentionally enabling live Spring AI generation.

Open [http://localhost:8080](http://localhost:8080) to use the app.

### Agent mode UI

1. Select **Agent mode** in the top navigation.
2. Upload a `.docx`, `.pdf`, or `.txt` requirement template. The included files in `sample-templates/` follow the supported contract schema.
3. Review the run status, workflow tasks, and generated artifacts. Use **Refresh** to retrieve the latest status if the run is still in progress.
4. At a clarification checkpoint, answer each question and submit the clarifications. At an approval checkpoint, review the run and choose the approval button to resume it.

The UI uses the same `/api/v1/orchestrator/runs/...` endpoints as the API examples below. For plain-text templates, provide recognized `FIELD: value` lines such as `RUN_ID`, `SCENARIO`, `TARGET_SERVICE`, `REPO_PATH`, `REQUIREMENT_SUMMARY`, `POLICY_MAX_RETRIES`, `ALLOW_PROVISIONAL_DEFAULTS`, and `HITL_GATES`.

Run the included end-to-end smoke test script:
```bash
chmod +x scripts/smoke-test.sh
./scripts/smoke-test.sh
```

### URL shortener UI

At the home page, enter a destination URL and optionally choose a custom alias and expiry in hours. Leave expiry blank for a link that does not expire. After creation, use **Copy link** or **Open link**; the stats panel shows click counts and link details. You can also look up stats by short code.

Short links are currently stored in memory and are cleared when the application restarts. Custom aliases must be unique while the app is running.

---

## Test with Readymade `.docx` & `.pdf` Templates

Ready-to-upload templates are included in `sample-templates/`:
- `sample-templates/01-greenfield-url-shortener.docx` — Greenfield Spring Boot URL Shortener with `RELEASE_READINESS` HITL gate.
- `sample-templates/02-brownfield-ttl-fix.pdf` — Brownfield TTL expiration bug fix demonstrating bounded retry + dynamic re-plan + real Maven test recovery.
- `sample-templates/03-ambiguous-usage-tracking.docx` — Underspecified requirement pausing at `PAUSED_FOR_CLARIFICATION` until answered via HTTP HITL.

### 1. Greenfield Run (`.docx` upload + HITL Approval)
```bash
curl -F "file=@sample-templates/01-greenfield-url-shortener.docx"   http://localhost:8080/api/v1/orchestrator/runs/from-template

# Approve HITL release checkpoint
curl -X POST http://localhost:8080/api/v1/orchestrator/runs/RUN-GF-001/hitl/approve   -H "Content-Type: application/json"   -d '{"checkpoint":"RELEASE_READINESS"}'
```

### 2. Brownfield Run (`.pdf` upload + Bounded Retry + Real Maven Test)
```bash
curl -F "file=@sample-templates/02-brownfield-ttl-fix.pdf"   http://localhost:8080/api/v1/orchestrator/runs/from-template

curl -X POST http://localhost:8080/api/v1/orchestrator/runs/RUN-BF-002/hitl/approve   -H "Content-Type: application/json"   -d '{"checkpoint":"RELEASE_READINESS"}'
```

### 3. Ambiguous Run (`.docx` upload + Clarification Resume)
```bash
curl -F "file=@sample-templates/03-ambiguous-usage-tracking.docx"   http://localhost:8080/api/v1/orchestrator/runs/from-template

curl -X POST http://localhost:8080/api/v1/orchestrator/runs/RUN-AMB-003/hitl/approve   -H "Content-Type: application/json"   -d '{
    "checkpoint":"AMBIGUITY_CLARIFICATION",
    "clarifications":{
      "AMB-1":"Aggregate clickCount and lastAccessedAt per short code",
      "AMB-2":"Create a new short code unless customAlias is supplied"
    }
  }'

# Approve release after the run resumes and reaches RELEASE_READINESS
curl -X POST http://localhost:8080/api/v1/orchestrator/runs/RUN-AMB-003/hitl/approve   -H "Content-Type: application/json"   -d '{"checkpoint":"RELEASE_READINESS"}'
```

## License

This project is licensed under the [MIT License](LICENSE).
