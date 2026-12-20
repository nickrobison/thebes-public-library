# thebes-public-library — Agent Instructions

## Project Overview

**React + TanStack Router frontend** (Vite, Tailwind v4, React 18) served from `/frontend`  
**Quarkus 4.0.2 backend** (Java 25, Quarkus Data Hibernate, PostgreSQL, Flyway) in `src/main/java`  
**Async DB-backed job pipeline** for document imports and artifact processing  
**Dev mode**: `quarkus.observability.enabled=false` (no Grafana/LGTM); Podman Dev Services for Postgres

---

## Developer Commands

### Backend (from repo root)
```bash
./mvnw quarkus:dev          # Dev mode (live reload, Dev Services starts Postgres)
./mvnw test                 # Unit tests (skips ITs via -DskipITs=true)
./mvnw verify               # Runs integration tests (ITs)
./mvnw package              # Build JAR (target/quarkus-app/quarkus-run.jar)
./mvnw package -Dnative     # Native image (requires GraalVM or container)
```

### Frontend (from `/frontend`)
```bash
npm run dev                 # Vite dev server on :3000 (proxies /api → :8080)
npm run build               # tsc + vite build → dist/
npm run test                # vitest run (unit tests)
npm run test:e2e            # Playwright against running backend + Vite
```

### Full Stack Verification
```bash
# Terminal 1: Backend
./mvnw quarkus:dev

# Terminal 2: Frontend
cd frontend && npm run dev

# Terminal 3: E2E tests
cd frontend && npm run test:e2e
```

---

## Architecture Notes

### Backend Package Structure
```
com.nickrobison.tpl
├── model/              # Managed entities (Quarkus Data Hibernate): Document, Artifact, ArtifactState, ImportOperation
├── resource/           # JAX-RS endpoints: UploadResource, LibraryResource, FailedItemsResource
├── workflow/           # Durable job pipeline (see Workflow Pipeline below)
├── storage/            # Storage interface + FilesystemStorage/ZfsStorage impls
├── temp/               # TempInput abstraction for staging upload bytes
├── checksum/           # Blake3Checksum
├── validation/         # PdfValidator + PdfBoxValidator
├── metrics/            # ImportMetrics (Micrometer)
├── service/            # ArtifactPublicationService (orchestrates storage + verification)
└── search/             # LibraryIndex (Elasticsearch, currently unused)
```

### Workflow Pipeline (Critical Path)

**Tables**: `workflow_jobs` (id, type, status, payload, submitted_at, completed_at, failure_reason, current_stage, retry_count)

**Job Types**: `IMPORT_SINGLE` (web upload), `ADD_ARTIFACT` (attach to existing doc)

**Stages** (persisted in `current_stage` for restart-recovery):
1. `VALIDATION` — PDF validation via `PdfValidator`
2. `STORAGE` — Write bytes via `ArtifactPublicationService.publish()` (Storage interface only)
3. `VERIFICATION` — BLAKE3 re-check after storage (handled inside `publish()`)
4. `COMPLETED` / `FAILED`

**Key Components**:
- `WorkflowWorker` — `@Scheduled` poller (every 2s) claims PENDING jobs → `WorkflowJobRunner`
- `WorkflowJobRunner` — **Separate bean** from Worker so `@Transactional` on `claim()` applies (CDI proxy requirement). `claim()` moves PENDING→RUNNING; `run()` calls `ImportWorkflow.process()`
- `ImportWorkflow` — Stage machine with **per-stage retry (max 3)**. Each stage persists `current_stage` before advancing. On exception: job marked FAILED in-band (same txn) + `WorkflowFailureRecorder` out-of-band (new txn for rollback-only cases).
- `WorkflowFailureRecorder` — Uses `QuarkusTransaction.requiringNew()` to write FAILED state when caller's txn is already rollback-only.

**Restart Recovery**: On process restart, `ImportWorkflow` reads `current_stage` and resumes from that stage. Never exposes partial AVAILABLE artifacts.

### Frontend Key Patterns
- **TanStack Router** with URL search params for sort/filter/view state
- **React Query** for server state (`useLibrary`, `useDocumentMetadata`, `useArtifacts`)
- **Tailwind v4** via `@tailwindcss/vite` plugin
- **Radix UI** primitives for dialogs, selects, tooltips
- **Sort UX**: URL serializes default `title/asc` on mount; first user click forces `asc` (tracked via `hasUserSorted` ref in `library.tsx`)

---

## Testing

### Backend
- **Unit tests**: `src/test/java/.../*Test.java` — run with `./mvnw test`
- **Integration tests**: `src/test/java/.../*IT.java` — run with `./mvnw verify` (uses `%test` profile in `application.properties`: Flyway clean-at-start, no schema management)
- **Testcontainers/Dev Services**: Not explicitly configured; Quarkus Dev Services starts Postgres automatically in dev/test

### Frontend
- **E2E**: `frontend/test/e2e/library.spec.ts` — Playwright against live backend `:8080` + Vite `:3000`
- Run: `cd frontend && npm run test:e2e` (requires both servers running)

---

## Configuration Quirks

| File | Purpose |
|------|---------|
| `application.properties` | Main config. `quarkus.observability.enabled=false` disables Grafana Dev Service. CORS locked to `http://localhost:3000`. |
| `%test.*` properties | Test profile: Flyway `clean-at-start=true`, JSON logging off |
| `vite.config.mts` | Port **3000** pinned (matches CORS + Playwright). Proxy `/api`, `/health`, `/q` → `:8080` |
| `playwright.config.ts` | `webServer` reuses Vite dev server outside CI (`reuseExistingServer: !process.env.CI`) |
| `tsconfig.json` | `@/*` → `./src/*` alias (mirrored in Vite `resolve.alias`) |
| `package.json` (frontend) | Colophon design-system packages are `link:../../colophon/packages/*` — requires the [colophon](https://github.com/nickrobison/colophon) repo cloned as a sibling directory (see `frontend/README.md`). |

---

## Database Migrations (Flyway)

| Version | Description |
|---------|-------------|
| V1 | `documents`, `artifacts` base tables |
| V2 | `workflow_jobs` table |
| V3 | `failure_reason` column |
| V4 | `current_stage`, `retry_count` columns |
| V5 | Phase 1 columns: `documents.updated_at`, artifact status/filenames/metadata/provenance, `import_operations` table |
| V6 | Phase 3 columns: `authors`, `pub_year`, `journal`, `volume`, `issue`, `pages`, `doi`, `version`, `processing_status` |
| V7 | `artifact_preferred` (adds `is_preferred` column) |

**Migrations run at startup** (`quarkus.flyway.migrate-at-start=true`). Test profile cleans first.

---

## Common Gotchas

1. **`WorkflowJobRunner` MUST be a separate bean** from `WorkflowWorker`. Self-invocation inside one bean bypasses `@Transactional` (CDI proxy not applied).

2. **`FilesystemTempInput` requires `@PostConstruct`** to create its temp dir. Never `new FilesystemTempInput()` — inject it.

3. **Artifact bytes buffered once** in `ImportWorkflow.STORAGE` stage: checksum consumes stream, then publication needs same bytes. Reading twice silently publishes truncated/empty artifact.

4. **Frontend sort default**: URL has `sortField=title&sortDir=asc` on mount. First header click forces `asc` regardless of URL (see `hasUserSorted` ref in `library.tsx`).

5. **CORS/Proxy alignment**: Vite port **3000** hardcoded in `vite.config.mts`, `application.properties`, and `playwright.config.ts`. Changing one requires changing all three.

6. **Integration tests use `QuarkusTransaction.requiringNew()`** to commit job rows so the runner/recorder can observe them (same as `UploadResource` in prod).

7. **No OTel exporter on classpath** → `quarkus.otel.enabled=false` (enabling fails at startup).

8. **Dev Services**: Podman required for Quarkus Dev Services (Postgres). No `docker`/`testcontainers` config in repo.

---

## File References for Deep Dives

- Workflow pipeline: `src/main/java/com/nickrobison/tpl/workflow/ImportWorkflow.java`
- Job runner + worker: `WorkflowJobRunner.java`, `WorkflowWorker.java`
- Failure recording: `WorkflowFailureRecorder.java`
- REST endpoints: `UploadResource.java`, `LibraryResource.java`
- Frontend library route: `frontend/src/routes/library.tsx`
- Test regression for stage-advance bug: `WorkflowJobRunnerIT.java::runCompletesImportAndPersistsArtifact`