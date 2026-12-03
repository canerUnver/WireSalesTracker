---
description: Implement an approved feature spec end to end and verify it
argument-hint: [path to docs/features/*.md]
---

Implement the approved feature spec: $ARGUMENTS

1. Read the spec. If it still has open assumptions that would change the data model or business rules, list them and ask the user before continuing.
2. Implement it, following "When to spawn a coding subagent" in CLAUDE.md:
   - Small or single-area work: do it in the main session with the `sales-backend` and/or `sales-web` + `sales-ux` skills.
   - Larger work: backend (and mobile, if the spec covers it) goes to the `developer` subagent, end to end (migration → entity/repository → service with unit tests → controller/DTO → mobile screen). Web screens in `web/` go to the `frontend-developer` subagent, started after the backend API exists, or in parallel when the spec fixes the API shape.
3. When they finish, verify independently with ONE full run of each part that changed:
   - Backend: `./mvnw verify` in `backend/` (unit + Testcontainers integration tests, about 2 minutes; needs JDK 25 as JAVA_HOME and Docker). A Redis `QueryTimeoutException` in `AbstractIntegrationTest.resetState` is a known flake; rerun once before treating it as a failure.
   - Web: `npm test` (from an uppercase `C:/...` path), `npx eslint .` and `npm run build` in `web/`, then open the changed screens in a browser at 1440×900 and 390×844 as a manager and as a rep: no sideways scroll, no English text, no page errors.
   - Mobile (only if changed): its tests/lint in `mobile/`.
   - Check each acceptance criterion in the spec against the code and the running app.
   If anything fails, fix it in the main session when the fix is small; otherwise send the failures back to the subagent that owns that part (at most 3 rounds, then report to the user).
4. Mark the completed acceptance criteria in the spec file (`- [x]`) and add an "Implementation notes" section listing assumptions the subagents made.
5. All work happens on a feature branch with one commit per development, `graphify update .` before each code commit (the subagents do this per their Workflow sections). Commit the spec-file updates from step 4 on the same branch. Do not push or merge unless the user asks.
6. Report to the user: what was built, test results, assumptions, branch and commits, and anything left to do.
