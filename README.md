# Quizora AI — Backend

| Field | Value |
|---|---|
| Repository | `quizora-backend` (Git submodule `backend/` of [`quizora-ai`](https://github.com/ChamathDilshanC/quizora-ai)) |
| Maintainer | [@ChamathDilshanC](https://github.com/ChamathDilshanC) |
| Created | 2026-12-09 |
| Last Modified | 2026-12-16 |
| Status | **MVP implemented** — verified locally with emulators and stub AI; not yet deployed or run against real AWS models |

REST API and background worker for **Quizora AI**. It ingests uploaded documents into PostgreSQL + pgvector, generates multiple-choice quizzes with Retrieval-Augmented Generation, and scores answers on the server.

## Capabilities

| Module | Responsibility |
|---|---|
| `auth` | Stateless JWT resource server (Amazon Cognito access tokens). |
| `document` | Presigned S3 uploads, document records, ownership, retry. |
| `ingestion` | Text extraction (Apache Tika) with type, size and time limits; chunking; embeddings. |
| `chunk` | Chunk storage and per-document vector search. |
| `quiz` | Passage selection, question generation, validation of model output, option shuffling. |
| `attempt` | Server-side scoring, idempotent submission, history. |
| `jobs` | SQS publishing and consuming, retries, progress, cleanup of stuck jobs. |
| `ai` | Claude on Amazon Bedrock (Anthropic Java SDK), Titan Text Embeddings V2, offline stub. |
| `common` | Configuration, Problem Details errors, daily quotas, trace IDs. |

One artifact serves both roles: it always exposes the HTTP API and consumes the queues when `WORKER_ENABLED=true` (default).

## Stack

Java 21 · Spring Boot 4.1 · Spring Security · JDBC (`JdbcClient`) · Flyway · PostgreSQL 17 + pgvector · Redis · AWS SDK v2 (S3, SQS, Bedrock Runtime) · Anthropic Java SDK · Apache Tika · Maven · JUnit 5 + Testcontainers

## Prerequisites

- JDK 21 (`JAVA_HOME` must point to it)
- Docker (local dependencies and integration tests)
- Python 3 (only for the smoke test script)

No AWS account is needed for development or tests.

## Run locally

```bash
docker compose up -d
./mvnw spring-boot:run -Dspring-boot.run.profiles=local     # Windows: mvnw.cmd
python local/smoke_test.py                                  # in a second terminal
```

The API listens on `http://localhost:8081`. The `local` profile uses emulators and **stub AI**: questions are placeholders built from your document, which exercises the pipeline but says nothing about question quality.

| Service | Local address | Stands in for |
|---|---|---|
| PostgreSQL + pgvector | `localhost:15432` | RDS / self-hosted Postgres |
| Redis | `localhost:16379` | Redis |
| ElasticMQ | `localhost:9324` | SQS (with dead-letter queues) |
| S3Mock | `localhost:9090` | S3 |
| mock-oauth2-server | `localhost:8090` | Cognito |

Get a token for manual calls (the client ID becomes the user):

```bash
curl -s -X POST http://localhost:8090/default/token \
  -d grant_type=client_credentials -d client_id=alice -d client_secret=local
```

### Use the real models from your machine

With AWS credentials that may invoke Bedrock, and model access enabled for Claude Haiku 5.5 and Titan Text Embeddings V2 in the account:

```bash
AI_PROVIDER=bedrock AWS_REGION=ap-south-1 ./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

This costs money. Chunks embedded by the stub are not comparable with Titan vectors, so upload documents again after switching.

## Test and build

| Command | What it does |
|---|---|
| `./mvnw test` | Unit tests |
| `./mvnw verify` | Format check, unit tests, integration tests (Docker required), package |
| `./mvnw spotless:apply` | Apply formatting (palantir-java-format) |
| `docker build -t quizora-backend .` | Container image (non-root, JRE 21) |

Compiler warnings fail the build (`-Werror`).

## API

Base path `/api/v1`. Every endpoint needs `Authorization: Bearer <access token>`. Errors are RFC 9457 Problem Details with a `traceId`. Full schema: [docs/openapi.json](docs/openapi.json).

| Method and path | Purpose | Success |
|---|---|---|
| `POST /documents/upload-url` | Presigned URL for a PDF, DOCX, TXT or Markdown file | 200 |
| `POST /documents` | Register the upload and start ingestion | 202 |
| `GET /documents`, `GET /documents/{id}` | List and read own documents | 200 |
| `GET /documents/{id}/status` | Ingestion progress | 200 |
| `POST /documents/{id}/retry` | Retry a failed ingestion | 202 |
| `POST /quizzes` | Generate a quiz (`documentId`, `questionCount` 1–20, `difficulty`, optional `topic`) | 202 |
| `GET /quizzes?documentId=` | List own quizzes | 200 |
| `GET /quizzes/{id}` | Status and questions **without answers** | 200 |
| `POST /quizzes/{id}/retry` | Retry a failed generation | 202 |
| `POST /quizzes/{id}/attempts` | Submit answers; header `Idempotency-Key` required | 201 |
| `GET /attempts`, `GET /attempts/{id}` | History with answers, explanations and source passages | 200 |

Upload with `PUT <uploadUrl>`, sending exactly the declared `Content-Type` and size.

Health probes: `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness`.

## Configuration

All settings come from environment variables; [.env.example](.env.example) lists them. Required outside the `local` profile: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `REDIS_URL`, `JWT_ISSUER_URI`, `JWT_CLIENT_ID`, `CORS_ALLOWED_ORIGINS`, `S3_BUCKET`, `SQS_INGEST_QUEUE_URL`, `SQS_GENERATE_QUEUE_URL`.

AWS credentials come from the IAM role. Never put keys in configuration.

## Database

Flyway runs the migrations in `src/main/resources/db/migration` at startup. Applied migrations are immutable; add a new `V<n>__name.sql` file.

## Behaviour worth knowing

- A job is retried up to 3 times; after that it is marked failed and the message goes to the dead-letter queue. A job stuck for 30 minutes is marked failed.
- Daily limits per user (defaults): 20 uploads (and 40 upload URLs), 10 quiz generations. If Redis is down, these operations are refused rather than left unmetered.
- Vector search has no approximate index on purpose: it is always limited to one document.
- Scanned (image-only) documents are not supported; there is no OCR.

## CI and deployment

- `.github/workflows/ci.yml`: format check, tests, image build, Trivy vulnerability scan, gitleaks secret scan.
- `.github/workflows/deploy.yml`: manual deployment to `dev` or `prod` through GitHub OIDC. The image is scanned with Trivy again before it is pushed. It needs the infrastructure from [`quizora-infra`](https://github.com/ChamathDilshanC/quizora-infra) and the environment variables listed at the top of the workflow.

## Non-negotiable rules

- Correct answers and explanations are never serialized before an attempt is stored.
- Every user-data query is scoped to the authenticated user; another user's resource returns `404`.
- Uploaded files, document text and model output are untrusted input.
- Secrets never go into Git or logs.

Design: [Architecture](https://github.com/ChamathDilshanC/quizora-ai/blob/main/docs/ARCHITECTURE.md) · [AI System](https://github.com/ChamathDilshanC/quizora-ai/blob/main/docs/AI_SYSTEM.md) · [PRD](https://github.com/ChamathDilshanC/quizora-ai/blob/main/docs/PRD.md)

## Contributing

Follow [AGENTS.md](AGENTS.md) and the parent repository's [CONTRIBUTING.md](https://github.com/ChamathDilshanC/quizora-ai/blob/main/CONTRIBUTING.md).

## License

No license has been chosen yet.
