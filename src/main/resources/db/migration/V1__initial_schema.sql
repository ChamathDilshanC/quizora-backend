-- Initial Quizora AI schema.
-- Author: ChamathDilshanC
-- Created: 2026-12-09
-- Applied migrations are immutable: change the schema with a new V<n>__ file.

CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE documents (
    id             uuid        PRIMARY KEY,
    user_id        text        NOT NULL,
    title          text        NOT NULL CHECK (char_length(title) BETWEEN 1 AND 200),
    s3_key         text        NOT NULL UNIQUE,
    content_type   text        NOT NULL,
    size_bytes     bigint      NOT NULL CHECK (size_bytes > 0),
    status         text        NOT NULL CHECK (status IN ('UPLOADED', 'PROCESSING', 'READY', 'FAILED')),
    failure_reason text,
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX documents_user_created_idx ON documents (user_id, created_at DESC);
CREATE INDEX documents_in_flight_idx ON documents (updated_at) WHERE status IN ('UPLOADED', 'PROCESSING');

CREATE TABLE chunks (
    id          uuid         PRIMARY KEY,
    document_id uuid         NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    chunk_index int          NOT NULL CHECK (chunk_index >= 0),
    content     text         NOT NULL,
    embedding   vector(1024) NOT NULL,
    -- Also serves as the document_id lookup index.
    UNIQUE (document_id, chunk_index)
);
-- No HNSW index on purpose: every similarity search is restricted to one document (a few hundred rows),
-- where an exact scan is fast and a filtered approximate index would silently lose recall (ADR-0006).

CREATE TABLE quizzes (
    id              uuid        PRIMARY KEY,
    user_id         text        NOT NULL,
    document_id     uuid        NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    topic           text        CHECK (topic IS NULL OR char_length(topic) <= 200),
    difficulty      text        NOT NULL CHECK (difficulty IN ('EASY', 'MEDIUM', 'HARD')),
    requested_count int         NOT NULL CHECK (requested_count BETWEEN 1 AND 20),
    question_count  int         NOT NULL DEFAULT 0 CHECK (question_count >= 0),
    status          text        NOT NULL CHECK (status IN ('GENERATING', 'READY', 'FAILED')),
    failure_reason  text,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX quizzes_user_created_idx ON quizzes (user_id, created_at DESC);
CREATE INDEX quizzes_document_idx ON quizzes (document_id);
CREATE INDEX quizzes_in_flight_idx ON quizzes (updated_at) WHERE status = 'GENERATING';

CREATE TABLE questions (
    id              uuid     PRIMARY KEY,
    quiz_id         uuid     NOT NULL REFERENCES quizzes (id) ON DELETE CASCADE,
    position        int      NOT NULL CHECK (position >= 0),
    text            text     NOT NULL,
    options         jsonb    NOT NULL CHECK (jsonb_typeof(options) = 'array' AND jsonb_array_length(options) = 4),
    correct_index   smallint NOT NULL CHECK (correct_index BETWEEN 0 AND 3),
    explanation     text     NOT NULL,
    source_chunk_id uuid     REFERENCES chunks (id) ON DELETE SET NULL,
    UNIQUE (quiz_id, position)
);
CREATE INDEX questions_source_chunk_idx ON questions (source_chunk_id);

CREATE TABLE attempts (
    id              uuid        PRIMARY KEY,
    quiz_id         uuid        NOT NULL REFERENCES quizzes (id) ON DELETE CASCADE,
    user_id         text        NOT NULL,
    score           int         NOT NULL CHECK (score >= 0),
    total           int         NOT NULL CHECK (total > 0),
    idempotency_key text        NOT NULL,
    submitted_at    timestamptz NOT NULL DEFAULT now(),
    CHECK (score <= total),
    UNIQUE (user_id, idempotency_key)
);
CREATE INDEX attempts_user_submitted_idx ON attempts (user_id, submitted_at DESC);
CREATE INDEX attempts_quiz_idx ON attempts (quiz_id);

CREATE TABLE attempt_answers (
    id             uuid     PRIMARY KEY,
    attempt_id     uuid     NOT NULL REFERENCES attempts (id) ON DELETE CASCADE,
    question_id    uuid     NOT NULL REFERENCES questions (id) ON DELETE CASCADE,
    -- NULL means the question was left unanswered (counts as incorrect).
    selected_index smallint CHECK (selected_index BETWEEN 0 AND 3),
    is_correct     boolean  NOT NULL,
    UNIQUE (attempt_id, question_id)
);
CREATE INDEX attempt_answers_question_idx ON attempt_answers (question_id);
