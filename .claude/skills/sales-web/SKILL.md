---
name: sales-web
description: Conventions and known pitfalls for the React + Vite web app in web/ (JavaScript, plain CSS tokens, TanStack Query, Vitest). Use before writing or changing web code or web tests, and when a web build, lint or test fails. Load sales-ux too when a screen's layout or wording changes.
user-invocable: false
---

# Web app (`web/`)

## Stack
- React 19 + Vite, **JavaScript only** (no TypeScript), JSDoc on important components.
- React Router; TanStack Query for server state; a small `fetch` wrapper for `/api`.
- Plain CSS with design tokens in `tokens.css` (no raw hex outside it; `--c-on-color` for text on filled colours). Shared parts in `src/components/` (basic controls in `ui.jsx`, `DataTable`, `ListToolbar`, `Pagination`, `Drawer`, `Sheet`, `DateField`, `StageBar`, `GlobalSearch`); reuse them before adding new ones. No UI framework, no CSS-in-JS.
- Charts: in-house SVG/CSS in `src/components/charts/` (BarList, MonthColumns, TargetProgress, BigNumber, OutcomeBar), each with an `sr-only` table.
- Forms: controlled components + zod for inputs and API responses.
- Tests: Vitest + React Testing Library.

## Rules
- Business rules live on the backend. The UI never calculates prices, totals, win rates or permissions. Money arrives as strings: `Intl.NumberFormat('tr-TR')` plus the currency code; never sum across currencies.
- All Turkish UI strings live in `src/i18n/tr.js`; backend error codes map to Turkish in `errors.js`. No hardcoded user-visible text.
- Dates are shown and typed as gün.ay.yıl via the Turkish DateField (Monday-first), whatever the browser locale.
- Paged lists: server-side sort and filter; page, sort, filters and the open drawer (`?open=`) live in the URL.
- Auth: access token in memory, refresh token in `localStorage` key `app.refresh` (rotates on refresh). On 401 refresh once, then go to login. `mustChangePassword` forces the change-password screen.
- Dev proxy: Vite proxies `/api` to `APP_API_URL` (default `http://localhost:8080`; on this machine the backend runs on 8081 because Apache owns 8080).
- Responsive: mobile-first; 768 px switches the bottom tab bar to the left sidebar. No horizontal page scroll at 360–390 px or at 1440 px; wide tables scroll inside `.tbl-wrap`.
- Accessibility: semantic HTML, a label on every input, visible focus, 44 px touch targets.
- If the backend lacks something a screen needs, do not change backend business logic; report it (or hand it to the backend work).

## Build, test, verify
- From `web/`, using an uppercase `C:/...` path (a lowercase `c:\` cwd makes every Vitest suite fail with "failed to find the current suite"): `npm test`, `npx eslint .`, `npm run build`. Use `timeout 110` so a stuck worker cannot hang the shell.
- Browser check of every changed screen at 1440×900 and 390×844, as a manager and as a rep (mock users `manager@example.test`, `rep1@example.test`, password `MockPass!2026`): no sideways scroll, no English words, no page errors. Playwright (playwright-core with the system Chrome) in the scratchpad works.
- After code changes: `graphify update .` from the repo root, then commit (`feat(web): ...` / `fix(web): ...`).

## Before you start
Read [pitfalls.md](pitfalls.md) before writing tests or scripted edits. Add one line there for every new non-obvious pitfall.
