# Claude Code Project Instructions — quizora-backend

@AGENTS.md

## Operating rules

- Read and follow this repository's AGENTS.md and the canonical parent policy it links to (quizora-ai/AGENTS.md) before making changes.
- When this repository is checked out as the `backend/` submodule of quizora-ai, the parent's `../AGENTS.md` and `../CLAUDE.md` also apply; open them directly if they were not loaded.
- Follow the source header, author/date and Javadoc documentation standards for all applicable changed files.
- Follow the mandatory branching, validation, documentation, commit, pull request, safe merge and branch preservation policies.
- If imported instructions are unavailable, open AGENTS.md directly.
- If instructions conflict, investigate and report the conflict before proceeding with an affected operation.

## Project commands

```bash
docker compose up -d                                        # local dependencies
./mvnw spring-boot:run -Dspring-boot.run.profiles=local     # API on :8081, stub AI
./mvnw verify                                               # format check + all tests
./mvnw spotless:apply                                       # fix formatting
python local/smoke_test.py                                  # end-to-end check
```

`JAVA_HOME` must point to JDK 21. See README.md for details.
