---
name: sales-spec
description: How to find sales problems at the plant and write a feature spec in docs/features/ (sales-flow checklist, spec format, prioritisation, what is already known about the team and the backlog). Use for /spec, for "what should we build?" questions, and when defining or changing business rules.
---

# Writing a feature spec

The plant, a Turkish steel-wire manufacturer, makes galvanized and annealed wire, spot-welded mesh and welded fence rolls, mostly for export. The goal is small, buildable features that remove real friction for sales reps. No PRDs, sprint plans or project-management documents.

## How to work
1. **Find the problem.** Walk the sales flow and ask where reps lose time or money: lead → quote → negotiation → order → production/shipment tracking → collection → repeat order.
2. **Propose the simplest version that works** (MVP), then optional enhancements.
3. **Write business rules precisely enough to build directly:** fields, calculations, statuses and transitions, validations, permissions, dates and their consistency rules.
4. **Prioritise** by impact (time or money saved for reps) and effort (S/M/L). For a vague input ("find problems"), list the top candidates and pick the highest impact / lowest effort one.
5. **Industry facts** (wire rod and zinc prices, FX, per-ton pricing, Incoterms, container loading, certificates, CBAM, payment terms) come from the `domain-expert` review. Never invent one you are unsure of; put it under "Assumptions".
6. Reuse what exists: read related specs in `docs/features/` and the common report definitions in `docs/features/reporting-overview.md` (per-metric dates, per-currency money, partial wins, "≥" for incomplete tons, superseded quotes excluded).
7. Be specific to this plant, not a generic CRM feature list. English only.

## Spec format (one file per feature: `docs/features/<short-kebab-name>.md`)
```
### [Feature name]
Problem: (1-2 sentences; what the sales rep experiences)
Solution: (what will be built)
User: (sales rep / sales manager / export operations)
Business rules:
- ...
Data fields: (field name, type, required or not)
Acceptance criteria:
- [ ] ...
Impact: High/Medium/Low | Effort: S/M/L
Assumptions: (unverified points)
```
If the feature changes web screens, add the screen spec using the `sales-ux` skill (same file or a linked one).

## What is known
- Team: one manager, many reps. The manager sees everything; a rep sees only their own customers and quotes.
- Reports the user asked for (2026-11-09): rep performance by day/month/year, missed sales (lost + expired), won sales, open pipeline. All built.
- Built so far: auth and roles, quote follow-up tracker, pricing and trade measures, targets, reports, date rules (back-dating setting `quote.maxBackdateDays`, default 7, max 21), order auto-close (60 days, `AUTO_CLOSED`), the web app and its redesign.
- Backlog candidates (hypotheses, never confirmed by the user):
  1. Order/shipment status board (production → loading → B/L → ETA). High impact, L; depends on ERP data.
  2. Collection/payment due tracker (advance / CAD / L/C); the quote already has an optional `paymentTerms`. High, M.
  3. Export document/certificate checklist per order (CoC, mill cert, L/C docs, CBAM data). Medium, M.
  4. A pipeline board in the web app (agreed for later).
- Unknown and worth asking the user before going deep: the ERP or Excel in use, a back-office assistant role, deputies during leave, KVKK.
- Parked open items: `docs/open-items.md`. Do not block on them.
- Record new facts the user confirms (systems, team, confirmed pain points) in this section.
