---
description: Turn a sales problem or feature idea into a reviewed feature spec (no code)
argument-hint: [sales problem or feature idea]
---

Turn this into a feature spec: $ARGUMENTS

The main session writes the spec itself, so the user's decisions from this conversation go straight into it. Keep the domain-expert prompt short and ask for a reply of at most ~250 words (the file holds the detail).

1. Load the `sales-spec` skill and write the feature definition to `docs/features/<short-kebab-case-name>.md` in its format. If the input is vague (e.g. "find problems"), propose the top candidates first and pick the highest impact/lowest effort one. Ask the user only when an answer would change the data model or the business rules and no sensible default exists.
2. Use the `domain-expert` subagent to review that file for industry correctness: missing rules, wrong assumptions, whether sales reps would really use it. It returns findings only.
   If the feature adds or changes web screens, load the `sales-ux` skill and write the screen spec yourself (same file or a linked one), with an HTML prototype in `web/prototype/` when the layout is new.
3. Apply the domain expert's corrections to the spec file. Add confirmed new facts about the company to the "What is known" section of the `sales-spec` skill.
4. Commit the spec file on the current branch (create `docs/<short-kebab-name>` from `develop` if on `main` or `develop`) with a `docs:` Conventional Commit. Do not push or merge. No graphify step: the graph is code-only.
5. Show the user a short summary: problem, solution, key business rules, open assumptions, impact/effort, the file path, and the commit.
6. STOP. Do not write any code. Tell the user to run `/build <file>` once they approve.
