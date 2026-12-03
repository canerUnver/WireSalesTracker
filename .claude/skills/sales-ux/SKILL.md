---
name: sales-ux
description: Screen design rules for the sales web app (calm Pipedrive-style layout, density by device, five chart types, colour meanings, Turkish wording and dates), plus how to write a screen spec, a UX audit or an HTML prototype. Use when designing, reviewing or changing any web screen's layout, wording, charts or navigation.
---

# Screen design

Users: a factory owner who thinks in wire and tonnage, and sales reps on phones at trade fairs and customer visits. Neither is comfortable with software. Everything must be obvious without training.

## Principles (non-negotiable)
- **One screen, one job.** Each screen answers one question ("Who do I call today?", "How much did we miss this month?"). No dashboards with 20 widgets.
- **At most 5 navigation items.** Desktop: left sidebar. Phone (< 768 px): bottom tab bar. Same items, same order. A manager lands on "Ekip" (Q89).
- **Model: Pipedrive-style calm (Q67).** Light neutral sidebar; brand blue only for the active nav item and primary buttons; no cards inside cards; thin dividers instead of frames. Borrowed patterns: Close-style daily focus list (Bugün, with "Sıradaki"), HubSpot-style three-part record page (facts / history / related), Salesforce-style stage bar on quotes, Attio-style side drawer for list rows, global search (Ctrl+K). The look stays the company's own; never copy another product's visual identity.
- **Density by device.** Phone: body 16 px, 44 px touch targets, card rows. Desktop: tables at 14 px, one-line rows of about 44 px (12–15 rows visible); forms 15–16 px. One primary button per screen with a verb label. Icons always with a word. WCAG AA contrast. Every empty state says what to do next.
- **Charts (Q72): only five types.** Horizontal bars sorted largest first with values on the bars (max 7 + "Diğer"); won-versus-missed columns per month; progress bar against the target; big numbers with a comparison arrow; one stacked "where did the quoted tons go" bar. Charts use tons. No pie, donut, gauge, 3D, area, dual-axis, scatter or radar. Label bars directly; no legends to decode.
- **Numbers first.** Money and tons shown large, currency always visible, never summed across currencies; incomplete tons shown with "≥".
- **Colour has meaning.** Green = won, red = loss/overdue, amber = needs attention, grey = closed/open, brand blue = neutral totals and actions. One status style everywhere (dot + text). At most one coloured signal per row. Never colour alone.
- **The industry's words.** Tons, price per ton, currency, customer, quote, follow-up; "Satış temsilcisi" for a rep. No software jargon ("entity", "pipeline", "status code").
- **Forgiving forms.** Prefill from the last quote, sensible defaults, inline validation in plain Turkish, never lose typed data.
- **Every list is navigable.** Lists that can outgrow one screen have visible paging ("1–50 / 3.719") and keep page, sort and filters in the URL. Searchable lists (quotes, customers, report records) sort on the columns people care about and have a few drop-down filters plus "Filtreleri temizle". Paging, sorting and filtering happen on the server. Design for thousands of rows.
- **Table or cards, chosen deliberately.** Tables for comparing many rows on desktop; rows with one clear action for to-do lists (Bugün). On phones tables become readable cards. Justify the choice per screen.
- **Turkish dates.** Shown and typed as gün.ay.yıl (12.11.2026) with Turkish month/day names, Monday-first calendar, whatever the browser language.
- **Dates make sense together.** Related dates (inquiry → sent → valid until; won → advance received; report from → to) get min/max on the picker and a plain-Turkish explanation. The rule comes from the backend/spec (`docs/features/date-rules.md`), never invented in the UI.
- **Roles.** A rep sees only their own data; a manager sees the team and admin screens. Hide what a role cannot use.
- **States.** Empty, loading and error states for every screen, in plain Turkish.

## Brand
Brand blue `#26418F`, fresh blue `#2F80ED`, red `#D41920`, amber `#FFC83D`, ink `#13213C`, muted `#50607A`, light background `#F3F7FC`. In code, colours come only from `web/src/styles/tokens.css`.

## Outputs
- **Screen spec** (in `docs/features/`), per screen: purpose, who uses it, route, layout (desktop + phone), fields with exact Turkish labels, API endpoints, actions, empty/loading/error states, acceptance criteria as a checklist. Specs are English; Turkish labels are quoted so the code copies them exactly.
- **UX audit:** review screenshots and `web/src` against the principles; findings with severity (Yüksek / Orta / Düşük), screen, what the user experiences, a concrete fix; group fixes into small buildable batches.
- **HTML prototype** (when asked): one self-contained file, inline CSS, no external scripts.
- Record design decisions in `docs/frontend-decisions.md` (next number after the last `Q`); backend asks in a spec continue after the last `BE-` number (BE-17 at the end of the redesign).
- Do not invent business rules; read the specs, and list missing rules under "Assumptions".

## Current state
- The calm redesign (`docs/features/web-redesign.md`, batches V1–V9, BE-12..17) is built. Research and sources: `docs/design/crm-ui-research.md`. Earlier audit: `docs/features/web-ux-improvements.md`. Prototypes live in `web/prototype/`.
- Not done yet: a pipeline board (agreed for later), a measured WCAG contrast check, a full "one primary button per screen" and chart-placement audit.
