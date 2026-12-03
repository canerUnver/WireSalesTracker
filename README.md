# Wire Sales Tracker

A sales tracking prototype for the export sales team of a Turkish steel-wire manufacturer (galvanized and annealed wire, welded mesh, fence rolls), **built end to end with an agentic Claude Code workflow**: a main orchestrator session, three specialised subagents, four project skills, two slash commands and three MCP servers.

> **About this repository.** It was built as a working demo for a sales-process pitch. The company's name, logo and location are removed; every customer, user, price and volume in it is synthetic. Industry facts come from a domain review and are marked as unverified where the company would have to confirm them.

## What the app does

Sales reps quote steel wire by the ton to buyers in Europe, Latin America and MENA. Quotes go stale fast because wire rod, zinc and exchange rates move every week. The app keeps the daily loop in one place:

- **Today list:** whom to call, which quotes expire, which orders wait for confirmation.
- **Quotes:** per-ton pricing with a price list, a floor price and manager approval below the floor; Incoterms, validity, follow-ups, partial wins and lost reasons.
- **Trade rules:** EU anti-dumping measures and country rules shown as warnings on the quote.
- **Reports:** rep performance, won and missed sales, open pipeline, targets, inquiry response time, price discipline, reorder radar. Money is never summed across currencies.
- **Roles:** a rep sees only their own customers and quotes; a manager sees the team.

The web UI is Turkish (its users are Turkish sales reps); code, specs and docs are English.

## The agentic workflow

```mermaid
flowchart LR
    U([User]) -->|/spec idea| M[Main session<br/>orchestrator]
    M -->|loads| S1[[sales-spec skill]]
    M -->|loads| S2[[sales-ux skill]]
    M -->|review request| D[domain-expert<br/>Opus · read-only]
    D -->|findings ≤ 250 words| M
    M -->|spec file| U
    U -->|/build spec| M
    M -->|large backend work| B[developer<br/>Sonnet]
    M -->|large web work| F[frontend-developer<br/>Sonnet]
    B -. preloads .-> S3[[sales-backend skill]]
    F -. preloads .-> S4[[sales-web + sales-ux]]
    B -->|report ≤ 300 words| M
    F -->|report ≤ 300 words| M
    M -->|runs tests, checks screens,<br/>ticks acceptance criteria| U
```

**Flow.** `/spec <problem>` turns a sales problem into a feature spec in `docs/features/`, has the domain expert review it for industry fit, and stops for approval. `/build <spec>` implements it and verifies it independently. The main session is the only orchestrator; subagents never call each other.

| Piece | Role |
|---|---|
| `.claude/agents/domain-expert.md` | Steel-wire export expert (standards, Incoterms, per-ton pricing, CBAM, anti-dumping). Read-only, runs on Opus, gives an independent review in a fresh context. |
| `.claude/agents/developer.md` | Backend (Spring Boot) and mobile. Builds end-to-end slices: migration → entity → service + tests → controller. Runs on Sonnet. |
| `.claude/agents/frontend-developer.md` | React web app. Runs on Sonnet; checks every changed screen at desktop and phone size. |
| `.claude/skills/sales-spec` | How to find sales problems and write a spec (format, prioritisation, what is already known). |
| `.claude/skills/sales-ux` | Screen design rules: one screen one job, five chart types only, Turkish dates and wording. |
| `.claude/skills/sales-backend`, `sales-web` | Conventions, build commands and a `pitfalls.md` that grows with every non-obvious bug. |
| `.claude/commands/spec.md`, `build.md` | The two-step loop above. |
| `.mcp.json` | Context7 (current library docs), Expo docs, and a Postgres MCP in restricted read-only mode against the local dev database. |

### Decisions that keep context and token cost down

1. **Fewer subagents, know-how in skills** ([decision Q102](docs/frontend-decisions.md)). The first version had five subagents. Specs lost detail between the business-analyst, UX and developer agents, and stalled subagents had to be finished by the main session anyway. The business-analyst and UX-designer agents were folded into the main session as on-demand skills. Subagents remain only where a fresh context pays off: an independent review, or a build whose output would flood the main context.
2. **Model routing.** The reviewer that must be right runs on Opus; the coding agents, which do most of the token-heavy work, run on Sonnet.
3. **Skills load only when relevant.** `CLAUDE.md` stays short and lists what exists; the detail sits in skills that load when a task needs them. Coding agents preload only their own skill.
4. **A code knowledge graph instead of grep.** [graphify](https://pypi.org/project/graphifyy/) builds an AST graph of the code. Agents ask `graphify query "<question>"` for a scoped subgraph instead of reading many files, and refresh it with `graphify update .` (AST only, no model cost). Docs are excluded from the graph because extracting them costs model tokens; specs are read directly.
5. **Capped hand-offs.** Subagent reports are limited to about 300 words and the domain review to about 250; the detail lives in files, not in the conversation.
6. **Pitfalls in files, not agent memory.** A new pitfall becomes one line in the skill's `pitfalls.md`, so every future session and agent gets it without a long memory.

## Engineering highlights

- **Backend:** Java 21, Spring Boot 4, PostgreSQL with 20 Flyway migrations, Redis for reference data and rate limiting behind a circuit breaker (the app keeps working when Redis is down). 167 main classes, 70 test classes, 484 test cases, with Testcontainers for integration tests.
- **Money and weight:** `BigDecimal` everywhere, amounts as strings in JSON, currency and unit kept apart, incomplete tonnage shown as "≥".
- **Scale testing:** a synthetic dataset of 20,000 customers and 300,000 quotes (`backend/dev-data/`) to measure query plans and indexes; a smaller demo dataset for showing screens.
- **Auth:** JWT access tokens, rotating refresh tokens, login rate limiting, forced password change, one-shot manager recovery.
- **Web:** React 19 + Vite, plain CSS tokens, TanStack Query, server-side paging and filters kept in the URL; 219 Vitest tests.
- **Specs as the source of truth:** 14 feature specs and analyses in `docs/features/`, and a design decision log (Q1–Q102) in `docs/frontend-decisions.md`.

## Repository layout

```
.claude/        agents, skills, slash commands, hooks
backend/        Spring Boot API, Flyway migrations, dev datasets
web/            React + Vite web app (Turkish UI), HTML prototypes in web/prototype/
mobile/         Expo app (skeleton only; not built yet)
docs/           feature specs, analyses, design decisions
CLAUDE.md       project instructions for Claude Code
```

## Run it locally

Requirements: JDK 21+, Node.js 22, Docker.

```bash
cp .env.example .env              # set DB_PASSWORD and APP_JWT_SECRET (32+ characters)
set -a && . ./.env && set +a      # Spring reads environment variables, not the .env file
docker compose up -d postgres redis
(cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev)
(cd web && npm install && npm run dev)   # second terminal; http://localhost:5173
```

The `dev` profile creates one manager and two reps and prints their temporary passwords once. To load the demo dataset instead, see `backend/dev-data/README.md`. On Windows, `dev.cmd` starts everything in one step.

## Status

A working prototype, not a production system. The mobile app is an empty Expo shell; industry figures and the open questions in `docs/features/verification-questions.md` would need confirmation by a real sales team.
