---
name: sales-backend
description: Conventions and known pitfalls for the Spring Boot backend in backend/ (Java 21, Spring Boot 4, PostgreSQL + Flyway, Redis, Testcontainers). Use before writing or changing backend code, migrations or backend tests, and when a backend build or test fails.
user-invocable: false
---

# Backend

## Stack
- Java 21, Spring Boot 4 (Web, Data JPA, Security, Validation), Maven (`./mvnw` in `backend/`; `mvn` is not on PATH).
- PostgreSQL is the source of truth; schema changes only through Flyway migrations (`V<n>__name.sql`).
- Redis only for reference data (settings, price list, trade measures), sessions/tokens and rate limiting.
- Tests: JUnit 5 + Mockito; Testcontainers (Postgres, Redis) for `*IntegrationTest` classes.
- Use the Context7 MCP for current Spring Boot / Spring Security documentation when it is available.

## Rules
- Business rules (prices, status transitions, validations, permissions) live in the service layer. Web and mobile only display results.
- `BigDecimal` for money and weight, never `double`. Currency and unit are separate fields. Amounts travel as strings in JSON. Money is never summed across currencies; incomplete tons are reported with "≥".
- Packages by feature (`quote`, `customer`, `report`, ...): controller → service → repository + DTOs.
- Errors: RFC 7807 problem details with an English `code` and a Turkish `message`. Unknown query params → 400 `VALIDATION_ERROR`.
- Every user-visible text is Turkish (ApiException messages, violations, activity notes, `ValidationMessages.properties`; locale fixed to tr-TR). Codes, enums and logs stay English.
- Visibility: a rep sees only their own data. Reports go through `ReportScope.ownerScope(id)` (rep forced to self, other id → 403) and `requireManager()`. Others' records answer 404 with the same body as a missing record; forbidden actions answer 403.
- Paged lists sort and filter on the server; text sorts use `collate tr_icu`; every sort ends with a unique tie-breaker (id).
- Dates: Europe/Istanbul clock (injected `MutableClock` in tests). Date warnings are stateless (`QuoteWarnings.forQuote`) and returned in `warnings[{code,message}]`.
- No secrets in code; env variables / `application.yml` profiles.
- Simplest working solution; no new infrastructure unless the spec asks for it.

## Build and test
- `export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-25.0.5.8-hotspot"` first (the shell default is JDK 17).
- While working: `./mvnw test` (unit only, no Docker) or one class: `./mvnw verify -Dit.test=<Class> -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false`.
- Full gate once at the end: `./mvnw verify` (needs Docker Desktop running). Read results with `grep "Tests run" target/failsafe-reports/*.txt`, not the console.
- A Redis `QueryTimeoutException` in `AbstractIntegrationTest.resetState` is a known flake under load; rerun the class once.
- After code changes: `graphify update .` from the repo root, then commit (Conventional Commits, e.g. `feat(backend): ...`).

## Before you start
Read [pitfalls.md](pitfalls.md) before writing integration tests, migrations, report SQL, cache code, or any scripted (non-Edit-tool) file change. When you hit a new non-obvious pitfall, add one line to the matching section of that file.
