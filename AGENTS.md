# AGENTS.md

Domain-specific skills are in `.agents/skills/` (each has a `SKILL.md`).

## Commands

```bash
# Unit tests
scripts/run-tests.sh -pl <module> -Dtest=TestClassName

# Integration tests (fast, no dependency rebuild)
scripts/run-tests.sh -pl integrasjonstest --integration -Dtest=TestClassIT

# Integration tests (with dependency rebuild — use after changing upstream modules)
scripts/run-tests.sh -pl integrasjonstest -am --integration -Dtest=TestClassIT

# Run application
make run
```

Use `-am` after changing code in upstream modules (service, domain, repository, etc.).
Full logs saved at `/tmp/mvn.log`.

## Git Rules

- **Never** amend, force push, or push without asking first
- Stage only relevant files (not `git add -A`)
- Commit titles max 72 chars, messages in Norwegian

## Key Conventions

- Write new code in **Kotlin**; convert Java to idiomatic Kotlin when touched
- Spring Boot, Jakarta EE, Oracle DB with Flyway
- Architecture details: see `.agents/skills/architecture/SKILL.md`
- Module dependency graph for Kotlin conversion: see `.agents/skills/architecture/SKILL.md`

## Code Style

- Write concise, readable and idiomatic code, without unnecessary comments.
- Use existing domain terms. Do not invent new ones; ask first, as new terms must be agreed upon to keep a common domain language.
- Prefer better naming over a comment.
- Extension functions only for pure business rules on types we don't own; put them in a file named after the type, never at the bottom of a service or mapper.
- Good comments explain *why* (e.g. legal basis, workaround, business rule), never *what* the code does.
- No `// Given` / `// When` / `// Then` comments in tests; use blank lines.
