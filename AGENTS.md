# AGENTS.md — quizora-backend

| Field | Value |
|---|---|
| Scope | This repository (`quizora-backend`, submodule `backend/` of `quizora-ai`) |
| Governance | Project Engineering Governance V3.2 |
| Canonical policy | [quizora-ai/AGENTS.md](https://github.com/ChamathDilshanC/quizora-ai/blob/main/AGENTS.md) |
| Maintainer | ChamathDilshanC |
| Created | 2026-12-09 |
| Last Modified | 2026-12-09 |

This file adds backend-specific rules to the canonical project policy in the parent repository. The parent `AGENTS.md` is the source of truth for the full engineering lifecycle. If you work in this repository on its own, read the parent `AGENTS.md` from the link above before you start.

## 1. Repository purpose

Spring Boot REST API and SQS worker for Quizora AI: document ingest into pgvector, RAG-based MCQ generation, server-side scoring, attempt history. Status: **MVP implemented** (Java 21, Spring Boot 4.1, Maven).

## 2. Required reading sequence

1. This `AGENTS.md` and [CLAUDE.md](CLAUDE.md).
2. Parent [AGENTS.md](https://github.com/ChamathDilshanC/quizora-ai/blob/main/AGENTS.md) (canonical rules).
3. [README.md](README.md).
4. Parent docs: [docs/README.md](https://github.com/ChamathDilshanC/quizora-ai/blob/main/docs/README.md), [PRD](https://github.com/ChamathDilshanC/quizora-ai/blob/main/docs/PRD.md), [ARCHITECTURE](https://github.com/ChamathDilshanC/quizora-ai/blob/main/docs/ARCHITECTURE.md), [AI_SYSTEM](https://github.com/ChamathDilshanC/quizora-ai/blob/main/docs/AI_SYSTEM.md), [CODING_STANDARDS](https://github.com/ChamathDilshanC/quizora-ai/blob/main/docs/CODING_STANDARDS.md), [QUALITY_GATES](https://github.com/ChamathDilshanC/quizora-ai/blob/main/docs/QUALITY_GATES.md).

## 3. Backend boundaries (non-negotiable)

- **Answer secrecy:** `correct_index` and explanations are never part of any response DTO before an attempt is submitted. Use separate DTOs; never serialize domain records or database rows directly (there is no JPA). Keep a contract test that enforces this.
- **Ownership:** every repository query for user data filters by the authenticated `user_id`. Check ownership in the service layer. Return `404` for resources the caller does not own.
- **Upload keys:** presigned URLs only for keys under `users/{userId}/`; reject any `s3Key` outside the caller's prefix; verify the object with `HeadObject` before creating a document.
- **Untrusted input:** uploaded files are parsed with size, type, character, and time limits. Document text and LLM output are untrusted data; validate every generated question (4 options, `correctIndex` 0–3, no duplicates, a source passage number within the passages that were sent).
- **Secrets:** never commit secrets; read them from environment variables backed by Secrets Manager / SSM. Never log tokens, API keys, authorization headers, or full document text.

## 4. Module layering

- Transport (controllers, SQS consumer, DTOs) → application services → domain → persistence / adapters.
- Controllers and listeners stay thin; scoring and MCQ validation live in services/domain.
- Feature modules (`document`, `ingestion`, `quiz`, `attempt`) may depend on `ai`, `chunk`, `jobs`, `common`, and on each other's public service API only, never on repositories or other internals. `ai` and `common` depend on no feature module. No circular dependencies.
- External providers (S3, SQS, Redis, LLM, embeddings, Tika) are reached only through adapters in `ai`/`jobs`/module adapters so they can be mocked and swapped.

## 5. Data and migrations

- All schema changes go through Flyway (`src/main/resources/db/migration`). Never edit an applied migration. Persistence uses `JdbcClient`; do not introduce JPA without an ADR.
- Use foreign keys, unique constraints, and CHECK constraints described in the parent `docs/ARCHITECTURE.md` (Database Relationships).
- Related writes (chunks replacement, questions + quiz status, attempt + answers) run in one transaction.
- Use parameterized queries only. Watch for N+1 queries; use bounded pagination (max 50).
- Never run destructive production database operations without separate explicit authorization.

## 6. Resilience

- External AI calls: bounded retries (max 3) with exponential backoff and jitter, only for timeouts, `429`, and `5xx`.
- SQS jobs are idempotent (see parent architecture, Retries and Idempotency). Messages carry IDs only.
- Errors follow RFC 9457 Problem Details with a `traceId`; never return stack traces.

## 7. Source documentation

- Every new substantial Java file has a Javadoc header with: file/class purpose, architectural module, `@author ChamathDilshanC`, created `YYYY-MM-DD`, last modified `YYYY-MM-DD`.
- Public classes and methods use Javadoc (`@param`, `@return`, `@throws`), including transaction boundaries, authorization requirements, and idempotency guarantees where relevant.
- Comments explain intent and constraints. No commented-out code. TODOs only with real issue IDs.

## 8. Git workflow (summary of the canonical policy)

- Never commit or push directly to `main`. One dedicated branch per task: `feat/`, `fix/`, `docs/`, `refactor/`, `perf/`, `test/`, `chore/`, `security/`, `ci/`, `build/`, `hotfix/` + kebab-case name.
- Conventional Commits; stage explicit paths only.
- Author identity: `ChamathDilshanC` with the owner-verified email only. No assistant, model, or tool attribution and no `Co-authored-by` trailers.
- Push, open a PR to `main` with the mandatory sections, merge with a merge commit when checks pass, **never delete the local or remote branch**.
- Forbidden: force push, history rewrite, `git reset --hard`, `git clean -fd`, `git branch -D`, deleting remote branches, bypassing checks.
- After merging, update the submodule pointer in `quizora-ai` through its own branch and PR when the parent should track the new commit. API contract changes must be coordinated with `quizora-frontend` and documented in the parent `docs/ARCHITECTURE.md`.

## 9. Quality gates

Run every check that exists here (format, static analysis, unit and integration tests, build, container build) and report actual results: Passed, Failed, Not applicable, Not run, or Blocked. Commands are listed in [README.md](README.md); `./mvnw verify` is the main gate and needs Docker. Automated tests never call real LLM or embedding providers. Never invent results.

## 10. Brand Book

Not applicable to this repository. Never create one unless explicitly requested.

## 11. Definition of Done

Follow the Definition of Done and final report format in the parent `AGENTS.md`.
