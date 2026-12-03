# Wire Sales Tracker

Sales tracking software for the sales reps of a Turkish steel-wire manufacturer. Goal: quickly identify problems in the sales processes and solve them as small, working features. There is no project management process; the idea → specification → code loop is kept short.

## Skills (project know-how, loaded when relevant)
- `sales-spec`: finding sales problems and writing feature specs.
- `sales-ux`: screen design rules, screen specs, UX audits, prototypes.
- `sales-backend`: backend conventions, commands and pitfalls.
- `sales-web`: web app conventions, commands and pitfalls.
New pitfalls go into the skill's `pitfalls.md`, not into agent memory.

## Agents
- `domain-expert`: Knowledge of wire/mesh manufacturing and export sales; reviews specs for industry fit (read-only, independent check).
- `developer`: Backend (and mobile) implementation, preloads `sales-backend`.
- `frontend-developer`: Web implementation in `web/`, preloads `sales-web` and `sales-ux`.

## When to spawn a coding subagent
The main session does the work itself by default: specs, screen design, bug fixes, small changes and follow-ups (a few files, one area). Spawn `developer` / `frontend-developer` only when:
- a feature needs new backend work (migration, endpoints, integration tests) and web screens, so both can run in parallel against an agreed API contract; or
- the work would flood the main context (large multi-file builds, long test or log output).
The main session always does the final verification itself. If a subagent stalls or comes back with gaps, finish the work in the main session instead of starting another round.

## Flow
The main session is the orchestrator; subagents do not call each other.
1. `/spec <problem or idea>` → the main session writes the spec with the `sales-spec` skill, `domain-expert` reviews it, then stop for user approval. Screen work: the main session adds the screen spec with the `sales-ux` skill (and an HTML prototype when useful) before approval.
2. The user approves or corrects the spec.
3. `/build <docs/features/file.md>` → implemented per "When to spawn a coding subagent"; the main session runs the backend and web tests, checks the changed screens in a browser, and checks the acceptance criteria.

## Tools
- Use the Context7 MCP for up-to-date Spring Boot, Expo, and React Native documentation before writing code against these libraries.
- Use the Postgres MCP (if configured) read-only against the local development database only.

## Tech stack
- Backend: Java 21, Spring Boot 4, Maven
- Database: PostgreSQL (Flyway migrations)
- Cache: Redis (reference data, sessions, rate limiting only)
- Web: React + Vite, JavaScript (no TypeScript), plain CSS
- Mobile: React Native + Expo, JavaScript (no TypeScript)
- Business rules live on the backend; the web and mobile apps only display data and handle input.

## Project structure
- `backend/`: Spring Boot application
- `web/`: React + Vite web application (responsive)
- `mobile/`: Expo application
- `docs/features/`: Feature definitions

## Language
- Everything in English: documents, communication with the user, code, field names, commit messages.

## graphify

This project has a knowledge graph at graphify-out/ with god nodes, community structure, and cross-file relationships.

Setup (the graph and the graphify skill are not part of this public copy): install graphify (`pip install graphifyy`), add its Claude Code skill, then run `/graphify` once from the repo root to build `graphify-out/`.

Rules:
- The graph is code-only (`.graphifyignore` excludes docs and Markdown); read specs in `docs/` directly.
- When you do not know which files hold the answer, run `graphify query "<question>"` before grepping or reading, and put this rule in every subagent prompt that explores code. When you already know the file, read it directly. Keep queries narrow (a class, method or concept); broad queries get truncated. Read raw files only for lines the graph or an earlier read already located. Use `graphify path "<A>" "<B>"` for relationships and `graphify explain "<concept>"` for focused concepts. These return a scoped subgraph, usually much smaller than GRAPH_REPORT.md or raw grep output.
- If graphify-out/wiki/index.md exists, use it for broad navigation instead of raw source browsing.
- Read graphify-out/GRAPH_REPORT.md only for broad architecture review or when query/path/explain do not surface enough context.
- After modifying code, run `graphify update .` to keep the graph current (AST-only, no API cost).
- A committed graphify-out/graph.json is rewritten whole on every build, so a large diff to it in a pull request is expected. Do not flag it as churn or suggest skipping the graph rebuild or its hooks.
