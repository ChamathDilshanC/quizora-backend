# Quizora AI — Backend

| Field | Value |
|---|---|
| Repository | `quizora-backend` (Git submodule `backend/` of [`quizora-ai`](https://github.com/ChamathDilshanC/quizora-ai)) |
| Maintainer | [@ChamathDilshanC](https://github.com/ChamathDilshanC) |
| Created | 2026-12-09 |
| Last Modified | 2026-12-09 |
| Status | **Not scaffolded** — documentation and governance only |

Backend REST API and background worker for **Quizora AI**. It ingests uploaded documents into PostgreSQL + pgvector, generates MCQ quizzes with an LLM using Retrieval-Augmented Generation (RAG), and scores answers on the server.

## Implemented capabilities

None yet. This repository currently contains documentation and agent instructions only.

## Planned capabilities (Proposed)

| Module | Responsibility |
|---|---|
| `auth` | Validate JWTs from the identity provider; resolve the current `user_id`. |
| `document` | Issue S3 presigned upload URLs, confirm uploads, own `documents` rows and ownership checks. |
| `ingestion` | Extract text (Apache Tika / PDFBox), chunk (500–800 tokens with overlap), embed, store in pgvector. |
| `quiz` | Select chunks (vector search or sampling), prompt the LLM with a JSON schema, validate output, store questions. |
| `attempt` | Accept answers, score on the server, store attempts, serve history. |
| `jobs` | Publish and consume SQS jobs; track progress in Redis. |
| `ai` | Provider-neutral interfaces for chat completion and embeddings. |
| `common` | Error model (RFC 9457 Problem Details), configuration properties, rate limiting. |

The same artifact runs in two Spring profiles: `api` (HTTP) and `worker` (SQS listeners).

## Technology stack (Proposed)

- Java 21, Spring Boot 3, Spring Security (OAuth2 Resource Server)
- Spring AI (alternative: LangChain4j)
- PostgreSQL + pgvector, schema migrations with Flyway (Assumption)
- AWS S3, AWS SQS, Upstash Redis
- LLM: Claude (Anthropic API / Bedrock) or OpenAI — Open Question
- Embeddings: OpenAI `text-embedding-3-small` or Bedrock Titan — Open Question
- Build tool: Maven or Gradle — Open Question
- Tests: JUnit 5, AssertJ, Testcontainers (PostgreSQL + pgvector, LocalStack)

## Non-negotiable rules

- `correct_index` and explanations are never serialized in any response before an attempt is submitted.
- Every query is scoped to the authenticated `user_id`; another user's resource returns `404`.
- LLM output is untrusted: validate every generated question against the schema before storing it.
- Secrets come from AWS Secrets Manager / SSM Parameter Store or environment variables, never from Git.

Full design: [Architecture](https://github.com/ChamathDilshanC/quizora-ai/blob/main/docs/ARCHITECTURE.md) · [AI System](https://github.com/ChamathDilshanC/quizora-ai/blob/main/docs/AI_SYSTEM.md) · [PRD](https://github.com/ChamathDilshanC/quizora-ai/blob/main/docs/PRD.md)

## Planned structure

```text
quizora-backend/
├── src/main/java/.../quizora/
│   ├── auth/  document/  ingestion/  quiz/  attempt/  jobs/  ai/  common/
├── src/main/resources/
│   ├── application.yml
│   └── db/migration/      # Flyway migrations (Assumption)
├── src/test/java/...
├── Dockerfile
└── docker-compose.yml     # Local Postgres + pgvector and Redis
```

## Prerequisites

- JDK 21
- Docker (for local PostgreSQL + pgvector, Redis, and Testcontainers)

## Setup, development, test, and build commands

Not available yet. They will be documented here when the Spring Boot project is scaffolded. Do not rely on commands that are not listed in this README.

## Environment configuration (Proposed)

| Variable | Description |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `api`, `worker`, or both |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | PostgreSQL connection |
| `S3_BUCKET` | Upload bucket |
| `SQS_INGEST_QUEUE_URL`, `SQS_GENERATE_QUEUE_URL` | Job queues |
| `REDIS_URL` | Upstash Redis |
| `JWT_ISSUER_URI`, `JWT_AUDIENCE` | Token validation |
| `LLM_PROVIDER`, `LLM_MODEL`, `LLM_API_KEY` | MCQ generation |
| `EMBEDDING_PROVIDER`, `EMBEDDING_MODEL`, `EMBEDDING_API_KEY` | Embeddings |
| `UPLOAD_MAX_BYTES` | Maximum upload size |
| `QUIZ_DAILY_LIMIT` | Quiz generations per user per day |

An `.env.example` with safe placeholders will be added together with the scaffold.

## Contributing

Follow [AGENTS.md](AGENTS.md) and the parent repository's [CONTRIBUTING.md](https://github.com/ChamathDilshanC/quizora-ai/blob/main/CONTRIBUTING.md).

## License

No license has been chosen yet.
