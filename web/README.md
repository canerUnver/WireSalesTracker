# web

Sales tracking web app (Phase 1): React 19 + Vite, JavaScript, plain CSS, Turkish UI. The screens and rules are
in `docs/features/web-frontend.md`; design decisions are in `docs/frontend-decisions.md`. The static visual prototype
is `prototype/index.html` (open it in a browser, no build needed).

## Run it

1. Start the backend (Spring Boot, port 8080) with its database and Redis. See the backend notes in the repo root.
2. In this folder:

```bash
npm install
npm run dev        # http://localhost:5173
```

Vite proxies `/api` to `http://localhost:8080`, so no CORS setup is needed.

## Log in

Start the backend with the `dev` profile (`--spring.profiles.active=dev`): it creates one MANAGER and two REP seed users and prints their e-mail addresses and random temporary passwords once in the console. Without the dev profile, set `APP_BOOTSTRAP_EMAIL`, `APP_BOOTSTRAP_NAME` and `APP_BOOTSTRAP_PASSWORD` to create the first manager. A new or reset user logs in with the temporary password and is sent to the "Yeni şifre belirleyin" screen first (minimum 10 characters). After login everyone starts on **Bugün**. A rep sees 4 menu items, a manager 5 (plus **Onaylar**).

The refresh token is kept in `localStorage` (`app.refresh`), the access token only in memory.

## Scripts

| Command | What it does |
|---|---|
| `npm run dev` | dev server with the `/api` proxy |
| `npm test` | Vitest + React Testing Library (fetch is mocked, no backend needed) |
| `npm run build` | production build into `dist/` |
| `npx eslint src` | lint (undefined and unused names) |

## Where things are

- `src/i18n/tr.js`: every Turkish text (enum labels, messages). `src/i18n/countries.js`: Turkish country names.
- `src/lib/errors.js`: backend error code to Turkish message. `src/lib/api.js`: fetch wrapper (single refresh on 401).
- `src/lib/format.js`: the only number, money, tons and date formatting. The UI never calculates business values.
- `src/styles/tokens.css`: design tokens; `src/styles/app.css`: component styles.
- `src/components/`: Button, Field, Card, Sheet, Toast and the other shared pieces. `src/pages/`: one file per screen.
